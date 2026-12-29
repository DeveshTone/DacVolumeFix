package com.wrick.DacVolumeFix.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.wrick.DacVolumeFix.R
import com.wrick.DacVolumeFix.data.DacRepository
import com.wrick.DacVolumeFix.data.DeviceStatus
import com.wrick.DacVolumeFix.ui.MainActivity
import com.wrick.DacVolumeFix.ui.UsbTrampolineActivity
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
    private var deferJob: Job? = null

    // B1: Store target volume in a field and update on every successful apply
    @Volatile
    private var activeTargetDb: Int? = null

    // F3: Stored successful target hardware address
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
                if (detachedDevice == null ||
                    detachedDevice.deviceId == activeDevice?.deviceId ||
                    (detachedDevice.vendorId == activeDevice?.vendorId &&
                        detachedDevice.productId == activeDevice?.productId)
                ) {
                    AppLogger.i(TAG, "Active USB DAC detached. Cleaning up service and callbacks.")
                    notificationManager.cancel(RESULT_NOTIFICATION_ID)
                    cleanupAndStop()
                }
            }
        }
    }

    companion object {
        private const val TAG = "UsbUnlockService"
        const val CHANNEL_ID = "dac_volume_unlock_channel"

        const val NOTIFICATION_ID = 1001
        const val ONGOING_NOTIFICATION_ID = NOTIFICATION_ID
        const val COMPLETED_NOTIFICATION_ID = 1002
        const val RESULT_NOTIFICATION_ID = 1002

        const val ACTION_UNLOCK = "com.wrick.DacVolumeFix.ACTION_UNLOCK"
        const val ACTION_STOP_MONITOR = "com.wrick.DacVolumeFix.ACTION_STOP_MONITOR"
        const val ACTION_UNLOCK_COMPLETED = "com.wrick.DacVolumeFix.ACTION_UNLOCK_COMPLETED"
        const val EXTRA_TARGET_DB = "extra_target_db"

        // Debounce tracking: minimum 1000ms gap between duplicate events for the same VID/PID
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
        AppLogger.i(TAG, "UsbUnlockService onStartCommand received: ${intent?.action}")

        if (intent?.action == ACTION_STOP_MONITOR) {
            AppLogger.i(TAG, "Stopping background drift monitor on user request.")
            cleanupAndStop()
            return START_NOT_STICKY
        }

        val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
        } ?: findConnectedAudioDevice(usbManager)

        if (device == null) {
            AppLogger.w(TAG, "No USB audio device available at service start. Cleaning up and stopping.")
            cleanupAndStop()
            return START_NOT_STICKY
        }

        activeDevice = device
        val deviceName = device.productName?.takeIf { it.isNotBlank() } ?: "USB-C Audio Adapter"

        val initialNotification = buildNotification(
            title = "DacVolumeFix",
            text = "Unlocking $deviceName...",
            contentIntent = makeMainPendingIntent(),
            ongoing = true
        )
        updateForegroundNotification(initialNotification)

        serviceScope.launch {
            try {
                handleUnlock(usbManager, device, intent)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Unlock operation failed: ${e.message}", e)
                val targetVolumeDb = activeTargetDb ?: 0
                finishWithStatus(
                    device = device,
                    targetVolumeDb = targetVolumeDb,
                    status = DeviceStatus.Failed,
                    decisionName = "Exception",
                    reason = e.message ?: "Unknown error",
                    title = "DAC Volume Unlock Failed",
                    text = "${device.productName ?: "USB Device"}: ${e.message}"
                )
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

        val specifiedDb = intent?.getIntExtra(EXTRA_TARGET_DB, Integer.MIN_VALUE)
        val targetVolumeDb = if (specifiedDb != null && specifiedDb != Integer.MIN_VALUE) {
            specifiedDb
        } else {
            repository.getTargetVolume(device.vendorId, device.productId)
        }

        val now = System.currentTimeMillis()
        if (device.vendorId == lastVid && device.productId == lastPid && (now - lastUnlockTimeMs) < 1000L) {
            if (repository.getDeviceStatus(device.vendorId, device.productId) == DeviceStatus.Applied) {
                AppLogger.i(TAG, "Debounce: Skipping duplicate unlock for VID: ${device.vendorId}, PID: ${device.productId}")
                val readDb = repository.getReadVolumeDb(device.vendorId, device.productId) ?: targetVolumeDb
                finishWithStatus(
                    device = device,
                    targetVolumeDb = targetVolumeDb,
                    status = DeviceStatus.Applied,
                    decisionName = WriteMode.DoneAlready.name,
                    reason = "Debounced duplicate unlock",
                    title = if (targetVolumeDb == 0) "Volume Unlocked — 0 dB Full Output" else "Volume Unlocked — $targetVolumeDb dB",
                    text = "Set $targetVolumeDb dB · read back $readDb dB",
                    contentIntent = makeMainPendingIntent(),
                    detailsIntent = makeDiagnosticsPendingIntent()
                )
                return
            }
        }
        lastVid = device.vendorId
        lastPid = device.productId
        lastUnlockTimeMs = now

        // Settling guard: 200ms delay to allow snd-usb-audio handshake to settle
        delay(200L)

        // B2: Check USB permission first
        if (!usbManager.hasPermission(device)) {
            AppLogger.w(TAG, "No USB permission for ${device.productName}")
            val permIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(UsbTrampolineActivity.EXTRA_REQUEST_PERMISSION_DEVICE, device)
            }
            val permPendingIntent = PendingIntent.getActivity(
                this,
                0,
                permIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            finishWithStatus(
                device = device,
                targetVolumeDb = targetVolumeDb,
                status = DeviceStatus.NoPermission,
                decisionName = WriteMode.NeedPermission.name,
                reason = "No USB permission granted",
                title = "USB Permission Required",
                text = getString(R.string.notification_tap_allow_usb),
                contentIntent = permPendingIntent
            )
            return
        }

        // B3: Open device to read descriptors. If openDevice returns null, treat as Blocked, NOT Unsupported!
        val conn = try {
            usbManager.openDevice(device)
        } catch (e: Exception) {
            AppLogger.e(TAG, "openDevice exception: ${e.message}", e)
            null
        }

        if (conn == null) {
            AppLogger.w(TAG, "openDevice returned null for ${device.productName} -> treating as Blocked")
            finishWithStatus(
                device = device,
                targetVolumeDb = targetVolumeDb,
                status = DeviceStatus.Blocked,
                decisionName = "Blocked",
                reason = "openDevice returned null (exclusive lock by other app/audio server)",
                title = "DAC Connection Blocked",
                text = getString(R.string.notification_connection_blocked),
                contentIntent = makeMainPendingIntent(),
                detailsIntent = makeDiagnosticsPendingIntent(),
                retryIntent = makeRetryPendingIntent(device, targetVolumeDb)
            )
            return
        }

        val rawDescriptors = conn.rawDescriptors
        try {
            conn.close()
        } catch (_: Exception) {}

        // Parse Feature Units
        val parsedFeatureUnits = UsbDescriptorParser.findAudioFeatureUnits(rawDescriptors)
        if (parsedFeatureUnits.isEmpty()) {
            AppLogger.w(TAG, "No Feature Unit found in descriptors for ${device.productName} -> Unsupported")
            finishWithStatus(
                device = device,
                targetVolumeDb = targetVolumeDb,
                status = DeviceStatus.Unsupported,
                decisionName = WriteMode.Unsupported.name,
                reason = "No Feature Unit found in descriptors",
                title = "DAC Unsupported",
                text = getString(R.string.notification_no_hardware_volume),
                contentIntent = makeMainPendingIntent(),
                detailsIntent = makeDiagnosticsPendingIntent()
            )
            return
        }

        val unitsWithVolume = parsedFeatureUnits.filter { it.volumeChannels.isNotEmpty() }
        if (unitsWithVolume.isEmpty()) {
            AppLogger.w(TAG, "Feature Units present but lack volume controls -> Unsupported")
            finishWithStatus(
                device = device,
                targetVolumeDb = targetVolumeDb,
                status = DeviceStatus.Unsupported,
                decisionName = WriteMode.Unsupported.name,
                reason = "Feature Unit found but lacks volume control bits",
                title = "DAC Unsupported",
                text = getString(R.string.notification_fu_no_volume),
                contentIntent = makeMainPendingIntent(),
                detailsIntent = makeDiagnosticsPendingIntent()
            )
            return
        }

        // Feature unit with volume confirmed
        val audioState = getAudioState()
        val decision = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            deviceStatus = repository.getDeviceStatus(device.vendorId, device.productId),
            quietWriteResult = null,
            audioState = audioState
        )

        repository.setLastDecision(
            device.vendorId,
            device.productId,
            decision.name,
            "Initial decide: volumeFU=true, audioState=$audioState"
        )
        AppLogger.i(TAG, "decide() returned $decision for ${device.productName}")

        // B2: Defer -> status stays Unknown/Blocked, notification "call/alarm active, will apply after", send broadcast
        if (decision == WriteMode.Defer) {
            AppLogger.i(TAG, "Call or alarm active. Deferring volume write until idle.")
            handleDeferred(device, targetVolumeDb)
            return
        }

        if (decision == WriteMode.Stop) {
            AppLogger.i(TAG, "decide() -> Stop. Exiting unlock.")
            finishWithStatus(
                device = device,
                targetVolumeDb = targetVolumeDb,
                status = DeviceStatus.Failed,
                decisionName = WriteMode.Stop.name,
                reason = "Fatal error condition in decide()",
                title = "DAC Volume Unlock Stopped",
                text = "DAC Volume unlock was stopped due to fatal state"
            )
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
                activeTargetDb = result.appliedVolumeDb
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
                    hasPermission = true,
                    hasVolumeFeatureUnit = true,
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
                        activeTargetDb = result.appliedVolumeDb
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
                activeTargetDb = result.appliedVolumeDb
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

        val keepAlive = finalResult.success && repository.isDriftGuardEnabled
        if (finalResult.success) {
            repository.setReadVolumeDb(device.vendorId, device.productId, finalResult.readVolumeDb ?: finalResult.appliedVolumeDb)
            if (keepAlive) {
                setupPlaybackCallback(device)
            }
        } else {
            repository.setReadVolumeDb(device.vendorId, device.productId, null)
        }

        finishWithStatus(
            device = device,
            targetVolumeDb = targetVolumeDb,
            status = finalResult.status,
            decisionName = if (finalResult.success) "Applied" else "Failed",
            reason = finalResult.message,
            title = title,
            text = text,
            contentIntent = makeMainPendingIntent(),
            detailsIntent = makeDiagnosticsPendingIntent(),
            retryIntent = if (!finalResult.success) makeRetryPendingIntent(device, targetVolumeDb) else null,
            keepAliveForMonitor = keepAlive,
            autoDismissMs = if (finalResult.success) 5000L else 15000L
        )
    }

    /**
     * Updates repository status, sends ACTION_UNLOCK_COMPLETED broadcast,
     * posts a dismissible/auto-expiring result notification (RESULT_NOTIFICATION_ID),
     * and stops the foreground service immediately unless keepAliveForMonitor or keepAliveDeferred is true.
     */
    private fun finishWithStatus(
        device: UsbDevice,
        targetVolumeDb: Int,
        status: DeviceStatus,
        decisionName: String,
        reason: String,
        title: String,
        text: String,
        contentIntent: PendingIntent = makeMainPendingIntent(),
        detailsIntent: PendingIntent? = null,
        retryIntent: PendingIntent? = null,
        keepAliveForMonitor: Boolean = false,
        keepAliveDeferred: Boolean = false,
        autoDismissMs: Long? = 5000L
    ) {
        repository.setDeviceStatus(device.vendorId, device.productId, status)
        repository.setLastDecision(device.vendorId, device.productId, decisionName, reason)
        sendCompletedBroadcast(device, targetVolumeDb)

        if (keepAliveDeferred) {
            val notif = buildNotification(
                title = title,
                text = text,
                contentIntent = contentIntent,
                detailsIntent = detailsIntent,
                retryIntent = retryIntent,
                ongoing = false
            )
            updateForegroundNotification(notif)
            AppLogger.i(TAG, "finishWithStatus (deferred): [$status] $title — $text")
            return
        }

        // Always post result as a normal swipeable/auto-expiring notification so it never persists for hours
        val resultNotif = buildNotification(
            title = title,
            text = text,
            contentIntent = contentIntent,
            detailsIntent = detailsIntent,
            retryIntent = retryIntent,
            ongoing = false,
            timeoutMs = autoDismissMs
        )
        notificationManager.notify(RESULT_NOTIFICATION_ID, resultNotif)
        AppLogger.i(TAG, "finishWithStatus: [$status] $title — $text (keepAlive=$keepAliveForMonitor)")

        if (keepAliveForMonitor) {
            val monitorNotif = buildNotification(
                title = "DacVolumeFix",
                text = "Playback Drift Guard active for ${device.productName ?: "USB DAC"}",
                contentIntent = makeMainPendingIntent(),
                ongoing = true
            )
            updateForegroundNotification(monitorNotif)
        } else {
            cleanupAndStop()
        }
    }

    private fun sendCompletedBroadcast(device: UsbDevice, targetVolumeDb: Int) {
        val completedIntent = Intent(ACTION_UNLOCK_COMPLETED).apply {
            setPackage(packageName)
            putExtra(UsbManager.EXTRA_DEVICE, device)
            putExtra(EXTRA_TARGET_DB, targetVolumeDb)
        }
        sendBroadcast(completedIntent)
    }

    private fun handleDeferred(device: UsbDevice, targetVolumeDb: Int) {
        val currentStatus = repository.getDeviceStatus(device.vendorId, device.productId)
        val deferStatus = if (currentStatus == DeviceStatus.Unknown) DeviceStatus.Blocked else currentStatus

        finishWithStatus(
            device = device,
            targetVolumeDb = targetVolumeDb,
            status = deferStatus,
            decisionName = WriteMode.Defer.name,
            reason = "Call or alarm active — deferring volume write",
            title = "DacVolumeFix",
            text = getString(R.string.notification_deferred_desc),
            contentIntent = makeMainPendingIntent(),
            keepAliveDeferred = true
        )

        // Launch a single tracked retry when call/alarm/media becomes idle (max 5 minutes)
        deferJob?.cancel()
        deferJob = serviceScope.launch {
            val maxAttempts = 150
            for (attempt in 1..maxAttempts) {
                delay(2000L)
                val dev = activeDevice ?: return@launch
                val state = getAudioState()
                if (!state.isInCall && !state.isAlarmActive && !state.mediaActive) {
                    AppLogger.i(TAG, "Audio idle after $attempt check(s). Executing deferred unlock retry.")
                    val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
                    val retryIntent = Intent(ACTION_UNLOCK).apply {
                        putExtra(EXTRA_TARGET_DB, targetVolumeDb)
                    }
                    handleUnlock(usbManager, dev, retryIntent)
                    return@launch
                }
            }
            AppLogger.w(TAG, "Deferred unlock timed out after 5 minutes while audio remained busy.")
            cleanupAndStop()
        }
    }

    /**
     * B1: setupPlaybackCallback does NOT capture targetVolumeDb by value!
     * It reads activeTargetDb dynamically on every invocation.
     */
    private fun setupPlaybackCallback(device: UsbDevice) {
        if (!repository.isDriftGuardEnabled) {
            AppLogger.i(TAG, "Playback drift guard disabled by user preference.")
            return
        }
        if (playbackCallback != null) return

        reApplyCount = 0
        val cb = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
                if (reApplyCount >= 5) {
                    AppLogger.i(TAG, "Playback callback: Re-apply cap reached (5/5). Skipping.")
                    return
                }

                reApplyJob?.cancel()
                reApplyJob = serviceScope.launch {
                    delay(1000L) // 1s debounce (D-5)
                    val dev = activeDevice ?: return@launch
                    val currentTargetDb = activeTargetDb ?: return@launch

                    val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
                    if (!usbManager.hasPermission(dev)) return@launch

                    val conn = try { usbManager.openDevice(dev) } catch (e: Exception) { null } ?: return@launch
                    var currentVal: Int? = null
                    var tolerance = 256
                    try {
                        val unitId = targetFeatureUnitId ?: 2
                        val intfNum = targetInterfaceNumber ?: 0
                        val ch = targetChannel ?: 0
                        currentVal = DacVolumeEngine.readChannelVolume(conn, unitId, intfNum, ch)
                        val resStep = DacVolumeEngine.readChannelResolution(conn, unitId, intfNum, ch)
                        tolerance = maxOf(resStep ?: 256, 256)
                    } finally {
                        try { conn.close() } catch (_: Exception) {}
                    }

                    if (currentVal == null) {
                        AppLogger.d(TAG, "Playback callback: readChannelVolume returned null (unclaimed read blocked by kernel). Skipping re-apply.")
                        return@launch
                    }

                    val expected = (currentTargetDb * 256).toShort().toInt()
                    if (abs(currentVal - expected) > tolerance) {
                        reApplyCount++
                        AppLogger.i(TAG, "Playback started and volume drifted (read: $currentVal, target: $expected). Automatic re-apply #$reApplyCount/5 to $currentTargetDb dB.")
                        val applyRes = DacVolumeEngine.unlockDac(usbManager, dev, currentTargetDb, mode = WriteMode.ApplyQuiet)
                        if (applyRes.success) {
                            activeTargetDb = applyRes.appliedVolumeDb
                            repository.setReadVolumeDb(dev.vendorId, dev.productId, applyRes.readVolumeDb ?: applyRes.appliedVolumeDb)
                        }
                    }
                }
            }
        }

        playbackCallback = cb
        audioManager.registerAudioPlaybackCallback(cb, Handler(Looper.getMainLooper()))
        AppLogger.i(TAG, "Registered AudioPlaybackCallback for volume drift monitoring.")
    }

    private fun getAudioState(): AudioState {
        val inCall = audioManager.mode == AudioManager.MODE_IN_CALL || audioManager.mode == AudioManager.MODE_IN_COMMUNICATION
        val configs = audioManager.activePlaybackConfigurations
        val alarmActive = configs.any {
            it.audioAttributes.usage == AudioAttributes.USAGE_ALARM ||
            it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE
        }
        val hasUsbOutput = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_DEVICE
        }
        val mediaPlaybackActive = configs.any {
            val u = it.audioAttributes.usage
            u == AudioAttributes.USAGE_MEDIA || u == AudioAttributes.USAGE_GAME || u == AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
        }
        // Only treat media as active when a USB audio output is connected and media/game/nav playback is active
        val mediaActive = hasUsbOutput && mediaPlaybackActive
        return AudioState(isInCall = inCall, isAlarmActive = alarmActive, mediaActive = mediaActive)
    }

    private fun findConnectedAudioDevice(usbManager: UsbManager): UsbDevice? {
        val device = DacVolumeEngine.findAudioDevice(usbManager)
        if (device == null) {
            AppLogger.w(TAG, "No USB audio device found among ${usbManager.deviceList.size} connected device(s)")
        }
        return device
    }

    private fun createNotificationChannel() {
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

    private fun buildNotification(
        title: String,
        text: String,
        contentIntent: PendingIntent,
        detailsIntent: PendingIntent? = null,
        retryIntent: PendingIntent? = null,
        ongoing: Boolean = false,
        timeoutMs: Long? = null
    ): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification_dac)
            .setContentIntent(contentIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)

        timeoutMs?.let {
            builder.setTimeoutAfter(it)
        }

        detailsIntent?.let {
            builder.addAction(0, "Details", it)
        }
        retryIntent?.let {
            builder.addAction(0, "Retry", it)
        }
        return builder.build()
    }

    private fun updateForegroundNotification(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun makeMainPendingIntent(): PendingIntent {
        return PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun makeDiagnosticsPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("extra_navigate_to", "diagnostics")
        }
        return PendingIntent.getActivity(
            this,
            1,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun makeRetryPendingIntent(device: UsbDevice, targetVolumeDb: Int): PendingIntent {
        val retryIntent = Intent(this, UsbUnlockService::class.java).apply {
            action = ACTION_UNLOCK
            putExtra(UsbManager.EXTRA_DEVICE, device)
            putExtra(EXTRA_TARGET_DB, targetVolumeDb)
        }
        return PendingIntent.getForegroundService(
            this,
            2,
            retryIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun cleanupAndStop() {
        deferJob?.cancel()
        reApplyJob?.cancel()
        playbackCallback?.let {
            audioManager.unregisterAudioPlaybackCallback(it)
        }
        playbackCallback = null
        activeDevice = null

        stopForeground(STOP_FOREGROUND_REMOVE)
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
