package com.wrick.DacVolumeFix.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.wrick.DacVolumeFix.R
import com.wrick.DacVolumeFix.data.DacRepository
import com.wrick.DacVolumeFix.data.DeviceStatus
import com.wrick.DacVolumeFix.usb.AudioState
import com.wrick.DacVolumeFix.usb.DacVolumeEngine
import com.wrick.DacVolumeFix.usb.UnlockResult
import com.wrick.DacVolumeFix.usb.WriteMode
import com.wrick.DacVolumeFix.usb.decide
import com.wrick.DacVolumeFix.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.math.abs

class UsbUnlockService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var repository: DacRepository
    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager

    private var activeDevice: UsbDevice? = null
    private var playbackCallback: AudioManager.AudioPlaybackCallback? = null
    private var reApplyCount = 0
    private var reApplyJob: Job? = null

    private val detachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                val detachedDevice: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                }
                if (detachedDevice == null || detachedDevice.vendorId == activeDevice?.vendorId) {
                    AppLogger.i(TAG, "Active USB DAC detached. Cleaning up service and callbacks.")
                    cleanupAndStop()
                }
            }
        }
    }

    companion object {
        private const val TAG = "UsbUnlockService"
        const val CHANNEL_ID = "dac_volume_unlock_channel"
        const val ONGOING_NOTIFICATION_ID = 1001
        const val COMPLETED_NOTIFICATION_ID = 1002

        const val ACTION_UNLOCK = "com.wrick.DacVolumeFix.ACTION_UNLOCK"
        const val ACTION_UNLOCK_COMPLETED = "com.wrick.DacVolumeFix.ACTION_UNLOCK_COMPLETED"
        const val EXTRA_TARGET_DB = "extra_target_db"

        // Debounce tracking: minimum 1000ms gap between events for the same VID/PID
        @Volatile
        private var lastVid = -1
        @Volatile
        private var lastPid = -1
        @Volatile
        private var lastUnlockTimeMs = 0L

        fun startForDevice(context: Context, device: UsbDevice?, targetDb: Int? = null) {
            val intent = Intent(context, UsbUnlockService::class.java).apply {
                action = ACTION_UNLOCK
                device?.let { putExtra(UsbManager.EXTRA_DEVICE, it) }
                targetDb?.let { putExtra(EXTRA_TARGET_DB, it) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        repository = DacRepository(applicationContext)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createNotificationChannel()

        val filter = IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED)
        ContextCompat.registerReceiver(this, detachReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        AppLogger.i(TAG, "UsbUnlockService created and detach receiver registered")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppLogger.i(TAG, "UsbUnlockService onStartCommand received")

        val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
        } ?: findConnectedAudioDevice(usbManager)

        activeDevice = device
        val deviceName = device?.productName?.takeIf { it.isNotBlank() } ?: "Apple USB-C Adapter"

        val initialNotification = buildOngoingNotification("Unlocking $deviceName...")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    ONGOING_NOTIFICATION_ID,
                    initialNotification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(ONGOING_NOTIFICATION_ID, initialNotification)
            }
        } else {
            startForeground(ONGOING_NOTIFICATION_ID, initialNotification)
        }

        serviceScope.launch {
            try {
                handleUnlock(usbManager, device, intent)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Unlock operation failed: ${e.message}", e)
            }
        }

        return START_NOT_STICKY
    }

    private suspend fun handleUnlock(usbManager: UsbManager, device: UsbDevice?, intent: Intent?) {
        if (device == null) {
            AppLogger.w(TAG, "No target USB audio device available for unlock.")
            return
        }

        val now = System.currentTimeMillis()
        if (device.vendorId == lastVid && device.productId == lastPid && (now - lastUnlockTimeMs) < 1000L) {
            AppLogger.i(TAG, "Debounce: Skipping duplicate unlock for VID: ${device.vendorId}, PID: ${device.productId}")
            return
        }
        lastVid = device.vendorId
        lastPid = device.productId
        lastUnlockTimeMs = now

        val specifiedDb = intent?.getIntExtra(EXTRA_TARGET_DB, Integer.MIN_VALUE)
        val targetVolumeDb = if (specifiedDb != null && specifiedDb != Integer.MIN_VALUE) {
            specifiedDb
        } else {
            repository.getTargetVolume(device.vendorId, device.productId)
        }

        // Settling guard: 200ms delay to allow snd-usb-audio handshake to settle
        delay(200L)

        // Evaluate decide() before proceeding
        val audioState = getAudioState()
        val decision = decide(
            hasPermission = usbManager.hasPermission(device),
            hasVolumeFeatureUnit = true,
            deviceStatus = repository.getDeviceStatus(device.vendorId, device.productId),
            audioState = audioState
        )

        AppLogger.i(TAG, "decide() returned $decision for ${device.productName}")

        if (decision == WriteMode.Defer) {
            AppLogger.i(TAG, "Call or alarm active. Deferring volume write until idle.")
            return
        }

        val result = try {
            withTimeout(3000L) {
                DacVolumeEngine.unlockDac(usbManager, device, targetVolumeDb)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Unlock operation timed out or failed: ${e.message}", e)
            UnlockResult(
                success = false,
                deviceName = device.productName ?: "USB Audio Device",
                vendorId = device.vendorId,
                productId = device.productId,
                appliedVolumeDb = targetVolumeDb,
                readVolumeDb = null,
                featureUnitId = null,
                status = DeviceStatus.Failed,
                message = "Timed out after 3000ms: ${e.message}"
            )
        }

        repository.setDeviceStatus(device.vendorId, device.productId, result.status)

        val completedIntent = Intent(ACTION_UNLOCK_COMPLETED).apply {
            setPackage(packageName)
            putExtra(UsbManager.EXTRA_DEVICE, device)
            putExtra(EXTRA_TARGET_DB, targetVolumeDb)
        }
        sendBroadcast(completedIntent)

        val title = if (result.success) {
            if (result.appliedVolumeDb == 0) "Volume Unlocked — 0 dB Full Output" else "Volume Unlocked — ${result.appliedVolumeDb} dB"
        } else {
            "DAC Volume Unlock Failed"
        }

        val text = if (result.success) {
            "Set ${result.appliedVolumeDb} dB · read back ${result.readVolumeDb ?: result.appliedVolumeDb} dB"
        } else {
            "${result.deviceName}: ${result.message}"
        }

        val contentIntent = android.app.PendingIntent.getActivity(
            this,
            0,
            Intent(this, com.wrick.DacVolumeFix.ui.MainActivity::class.java),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
            }
        )

        val detailsIntent = Intent(this, com.wrick.DacVolumeFix.ui.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("extra_navigate_to", "diagnostics")
        }
        val detailsPendingIntent = android.app.PendingIntent.getActivity(
            this,
            1,
            detailsIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
            }
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification_dac)
            .setContentIntent(contentIntent)
            .addAction(0, "Details", detailsPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(false)
            .setAutoCancel(true)

        if (!result.success) {
            val retryIntent = Intent(this, UsbUnlockService::class.java).apply {
                action = ACTION_UNLOCK
                putExtra(UsbManager.EXTRA_DEVICE, device)
                putExtra(EXTRA_TARGET_DB, targetVolumeDb)
            }
            val retryPendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                android.app.PendingIntent.getForegroundService(
                    this,
                    2,
                    retryIntent,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
                    } else {
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT
                    }
                )
            } else {
                android.app.PendingIntent.getService(
                    this,
                    2,
                    retryIntent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT
                )
            }
            builder.addAction(0, "Retry", retryPendingIntent)
        }

        notificationManager.notify(COMPLETED_NOTIFICATION_ID, builder.build())
        AppLogger.i(TAG, "Unlock outcome: ${result.message}")

        // Setup audio playback callback for Issue #1 drift monitoring (D-5)
        setupPlaybackCallback(device, targetVolumeDb)
    }

    private fun setupPlaybackCallback(device: UsbDevice, targetVolumeDb: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (playbackCallback != null) return

        reApplyCount = 0
        val cb = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
                if (reApplyCount >= 3) {
                    AppLogger.i(TAG, "Playback callback: Re-apply cap reached (3/3). Skipping.")
                    return
                }

                reApplyJob?.cancel()
                reApplyJob = serviceScope.launch {
                    delay(1000L) // 1s debounce (D-5)
                    val dev = activeDevice ?: return@launch
                    val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
                    if (!usbManager.hasPermission(dev)) return@launch

                    val conn = try { usbManager.openDevice(dev) } catch (e: Exception) { null } ?: return@launch
                    try {
                        val currentVal = DacVolumeEngine.readChannelVolume(conn, 2, 0, 1)
                        val expected = (targetVolumeDb * 256).toShort().toInt()
                        if (currentVal != null && abs(currentVal - expected) > 256) {
                            reApplyCount++
                            AppLogger.i(TAG, "Playback started and volume drifted (read: $currentVal, target: $expected). Automatic re-apply #$reApplyCount/3.")
                            DacVolumeEngine.unlockDac(usbManager, dev, targetVolumeDb)
                        }
                    } finally {
                        try { conn.close() } catch (_: Exception) {}
                    }
                }
            }
        }

        playbackCallback = cb
        audioManager.registerAudioPlaybackCallback(cb, null)
        AppLogger.i(TAG, "Registered AudioPlaybackCallback for volume drift monitoring.")
    }

    private fun getAudioState(): AudioState {
        val inCall = audioManager.mode == AudioManager.MODE_IN_CALL || audioManager.mode == AudioManager.MODE_IN_COMMUNICATION
        var alarmActive = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            alarmActive = audioManager.activePlaybackConfigurations.any {
                it.audioAttributes.usage == AudioAttributes.USAGE_ALARM ||
                it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE
            }
        }
        return AudioState(isInCall = inCall, isAlarmActive = alarmActive)
    }

    private fun findConnectedAudioDevice(usbManager: UsbManager): UsbDevice? {
        val devices = usbManager.deviceList.values
        for (device in devices) {
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                    return device
                }
            }
        }
        AppLogger.w(TAG, "No USB audio device found among ${devices.size} connected device(s)")
        return null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setSound(null, null)
                enableVibration(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildOngoingNotification(contentText: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("DacVolumeFix")
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_notification_dac)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
    }

    private fun cleanupAndStop() {
        reApplyJob?.cancel()
        playbackCallback?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioManager.unregisterAudioPlaybackCallback(it)
            }
        }
        playbackCallback = null
        activeDevice = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(detachReceiver)
        } catch (_: Exception) {}
        cleanupAndStop()
        serviceScope.cancel()
        AppLogger.i(TAG, "UsbUnlockService destroyed")
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
