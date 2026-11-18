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
import com.wrick.DacVolumeFix.usb.UsbDescriptorParser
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

    // F3: Stored successful target values
    private var targetFeatureUnitId: Int? = null
    private var targetInterfaceNumber: Int? = null
    private var targetChannel: Int? = null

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

        // F6: device == null -> cleanupAndStop()
        if (device == null) {
            AppLogger.w(TAG, "No USB audio device available at service start. Cleaning up and stopping.")
            cleanupAndStop()
            return START_NOT_STICKY
        }

        activeDevice = device
        val deviceName = device.productName?.takeIf { it.isNotBlank() } ?: "USB-C Audio Adapter"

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
            cleanupAndStop()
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

        // F4: Parse descriptors to determine actual hasVolumeFeatureUnit (delete hardcoded true)
        val hasPermission = usbManager.hasPermission(device)
        val rawDescriptors = if (hasPermission) {
            try {
                val conn = usbManager.openDevice(device)
                val raw = conn?.rawDescriptors
                try { conn?.close() } catch (_: Exception) {}
                raw
            } catch (_: Exception) { null }
        } else {
            null
        }
        val hasVolumeFu = UsbDescriptorParser.hasVolumeFeatureUnits(rawDescriptors)

        // Evaluate decide() before proceeding
        val audioState = getAudioState()
        val decision = decide(
            hasPermission = hasPermission,
            hasVolumeFeatureUnit = hasVolumeFu,
            deviceStatus = repository.getDeviceStatus(device.vendorId, device.productId),
            quietWriteResult = null,
            audioState = audioState
        )

        repository.setLastDecision(
            device.vendorId,
            device.productId,
            decision.name,
            "Initial decide: perm=$hasPermission, volumeFU=$hasVolumeFu, audioState=$audioState"
        )
        AppLogger.i(TAG, "decide() returned $decision for ${device.productName}")

        // F6: Defer -> one retry when call/alarm ends and notification
        if (decision == WriteMode.Defer) {
            AppLogger.i(TAG, "Call or alarm active. Deferring volume write until idle.")
            handleDeferred(device, targetVolumeDb)
            return
        }

        if (decision == WriteMode.NeedPermission || decision == WriteMode.Unsupported || decision == WriteMode.Stop) {
            AppLogger.i(TAG, "decide() -> $decision. Stopping unlock execution.")
            return
        }

        var result: UnlockResult? = null

        // F1: ApplyQuiet = Strategy 1 and 2 only. Never claim, never reset.
        if (decision == WriteMode.ApplyQuiet) {
            result = try {
                withTimeout(3000L) {
                    DacVolumeEngine.unlockDac(usbManager, device, targetVolumeDb, mode = WriteMode.ApplyQuiet)
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Quiet unlock timed out or failed: ${e.message}", e)
                null
            }

            if (result != null && result.success) {
                targetFeatureUnitId = result.featureUnitId
                targetInterfaceNumber = result.interfaceNumber
                targetChannel = result.channel
                repository.setLastDecision(
                    device.vendorId,
                    device.productId,
                    WriteMode.ApplyQuiet.name,
                    "Quiet write succeeded: ${result.appliedVolumeDb} dB"
                )
            } else {
                // F2: Callers must pass quietWriteResult=false after a failed quiet attempt
                val secondAudioState = getAudioState()
                val secondDecision = decide(
                    hasPermission = hasPermission,
                    hasVolumeFeatureUnit = hasVolumeFu,
                    deviceStatus = repository.getDeviceStatus(device.vendorId, device.productId),
                    quietWriteResult = false,
                    audioState = secondAudioState
                )

                repository.setLastDecision(
                    device.vendorId,
                    device.productId,
                    secondDecision.name,
                    "Quiet write failed; second decide() -> $secondDecision (audioState=$secondAudioState)"
                )
                AppLogger.i(TAG, "Quiet write failed; second decide() -> $secondDecision")

                if (secondDecision == WriteMode.Defer) {
                    handleDeferred(device, targetVolumeDb)
                    return
                } else if (secondDecision == WriteMode.ApplyLoud) {
                    result = try {
                        withTimeout(3000L) {
                            DacVolumeEngine.unlockDac(usbManager, device, targetVolumeDb, mode = WriteMode.ApplyLoud)
                        }
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Loud unlock timed out or failed: ${e.message}", e)
                        null
                    }
                    if (result != null && result.success) {
                        targetFeatureUnitId = result.featureUnitId
                        targetInterfaceNumber = result.interfaceNumber
                        targetChannel = result.channel
                    }
                }
            }
        } else if (decision == WriteMode.ApplyLoud) {
            result = try {
                withTimeout(3000L) {
                    DacVolumeEngine.unlockDac(usbManager, device, targetVolumeDb, mode = WriteMode.ApplyLoud)
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Loud unlock timed out or failed: ${e.message}", e)
                null
            }
            if (result != null && result.success) {
                targetFeatureUnitId = result.featureUnitId
                targetInterfaceNumber = result.interfaceNumber
                targetChannel = result.channel
            }
        }

        val finalResult = result ?: UnlockResult(
            success = false,
            deviceName = device.productName ?: "USB Audio Device",
            vendorId = device.vendorId,
            productId = device.productId,
            appliedVolumeDb = targetVolumeDb,
            readVolumeDb = null,
            featureUnitId = null,
            interfaceNumber = null,
            channel = null,
            status = DeviceStatus.Failed,
            message = "Unlock operation failed or was rejected by DAC"
        )

        repository.setDeviceStatus(device.vendorId, device.productId, finalResult.status)

        val completedIntent = Intent(ACTION_UNLOCK_COMPLETED).apply {
            setPackage(packageName)
            putExtra(UsbManager.EXTRA_DEVICE, device)
            putExtra(EXTRA_TARGET_DB, targetVolumeDb)
        }
        sendBroadcast(completedIntent)

        val title = if (finalResult.success) {
            if (finalResult.appliedVolumeDb == 0) "Volume Unlocked — 0 dB Full Output" else "Volume Unlocked — ${finalResult.appliedVolumeDb} dB"
        } else {
            "DAC Volume Unlock Failed"
        }

        val text = if (finalResult.success) {
            "Set ${finalResult.appliedVolumeDb} dB · read back ${finalResult.readVolumeDb ?: finalResult.appliedVolumeDb} dB"
        } else {
            "${finalResult.deviceName}: ${finalResult.message}"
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

        if (!finalResult.success) {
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

        // F6: Cancel ongoing notification 1001 when posting 1002
        notificationManager.cancel(ONGOING_NOTIFICATION_ID)
        notificationManager.notify(COMPLETED_NOTIFICATION_ID, builder.build())
        AppLogger.i(TAG, "Unlock outcome: ${finalResult.message}")

        // Setup audio playback callback for Issue #1 drift monitoring (D-5, F3)
        setupPlaybackCallback(device, targetVolumeDb)
    }

    private fun handleDeferred(device: UsbDevice, targetVolumeDb: Int) {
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

        val deferredNotification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("DacVolumeFix")
            .setContentText(getString(R.string.notification_deferred_desc))
            .setSmallIcon(R.drawable.ic_notification_dac)
            .setContentIntent(contentIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(false)
            .setAutoCancel(true)
            .build()

        notificationManager.cancel(ONGOING_NOTIFICATION_ID)
        notificationManager.notify(COMPLETED_NOTIFICATION_ID, deferredNotification)

        // F6: One retry when call/alarm ends
        serviceScope.launch {
            while (true) {
                delay(2000L)
                if (activeDevice == null) return@launch
                val state = getAudioState()
                if (!state.isInCall && !state.isAlarmActive) {
                    AppLogger.i(TAG, "Call or alarm ended. Executing deferred unlock retry.")
                    val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
                    handleUnlock(usbManager, activeDevice, null)
                    break
                }
            }
        }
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
                        // F3: Use stored unitId/interfaceNumber/channel instead of (2, 0, 1)
                        val unitId = targetFeatureUnitId ?: 2
                        val intfNum = targetInterfaceNumber ?: 0
                        val ch = targetChannel ?: 1
                        val currentVal = DacVolumeEngine.readChannelVolume(conn, unitId, intfNum, ch)

                        // F3: Skip re-apply when the read is null
                        if (currentVal == null) {
                            AppLogger.d(TAG, "Playback callback: readChannelVolume returned null. Skipping re-apply.")
                            return@launch
                        }

                        val expected = (targetVolumeDb * 256).toShort().toInt()
                        if (abs(currentVal - expected) > 256) {
                            reApplyCount++
                            AppLogger.i(TAG, "Playback started and volume drifted (read: $currentVal, target: $expected). Automatic re-apply #$reApplyCount/3.")
                            // F3: Call unlockDac with ApplyQuiet from the playback callback; never ApplyLoud.
                            DacVolumeEngine.unlockDac(usbManager, dev, targetVolumeDb, mode = WriteMode.ApplyQuiet)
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
        var mediaActive = audioManager.isMusicActive

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val configs = audioManager.activePlaybackConfigurations
            alarmActive = configs.any {
                it.audioAttributes.usage == AudioAttributes.USAGE_ALARM ||
                it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE
            }
            if (!mediaActive) {
                mediaActive = configs.any {
                    val u = it.audioAttributes.usage
                    u == AudioAttributes.USAGE_MEDIA || u == AudioAttributes.USAGE_GAME || u == AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
                }
            }
        }
        return AudioState(isInCall = inCall, isAlarmActive = alarmActive, mediaActive = mediaActive)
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
