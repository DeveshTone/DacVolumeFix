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
import android.os.SystemClock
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
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

class UsbUnlockService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var repository: DacRepository
    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeDevice: UsbDevice? = null
    @Volatile
    private var playbackCallback: AudioManager.AudioPlaybackCallback? = null
    private val reApplyCount = AtomicInteger(0)
    private var unlockJob: Job? = null
    private var reApplyJob: Job? = null
    private var deferJob: Job? = null

    @Volatile
    private var activeTargetDb: Int? = null
    @Volatile
    private var targetFeatureUnitId: Int? = null
    @Volatile
    private var targetInterfaceNumber: Int? = null
    @Volatile
    private var targetChannel: Int? = null
    @Volatile
    private var targetIsUac2: Boolean = false

    private val detachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                val detachedDevice: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                }
                val current = activeDevice
                val matchesActive = detachedDevice == null ||
                    current == null ||
                    detachedDevice.deviceId == current.deviceId ||
                    (detachedDevice.vendorId == current.vendorId && detachedDevice.productId == current.productId)

                if (matchesActive) {
                    val dev = detachedDevice ?: current
                    if (dev != null && isWithinSelfResetCooldown(dev.vendorId, dev.productId)) {
                        AppLogger.i(TAG, "Ignoring transient USB detach during self-reset window for ${dev.productName}")
                        return
                    }
                    AppLogger.i(TAG, "Active USB DAC detached. Resetting status and stopping service.")
                    if (dev != null) {
                        repository.resetDeviceStatus(dev.vendorId, dev.productId)
                    }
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
        const val ACTION_UNLOCK_COMPLETED = "com.wrick.DacVolumeFix.ACTION_UNLOCK_COMPLETED"
        const val EXTRA_TARGET_DB = "extra_target_db"

        private const val REQ_CODE_MAIN = 100
        private const val REQ_CODE_PERM = 101
        private const val REQ_CODE_DIAG = 102
        private const val REQ_CODE_RETRY = 103

        private const val RESET_COOLDOWN_MS = 6000L

        @Volatile
        private var lastVid = -1
        @Volatile
        private var lastPid = -1
        @Volatile
        private var lastUnlockTimeMs = 0L

        @Volatile
        private var lastResetVid = -1
        @Volatile
        private var lastResetPid = -1
        @Volatile
        private var lastResetElapsedMs = 0L

        fun isWithinSelfResetCooldown(vendorId: Int, productId: Int): Boolean {
            val elapsed = SystemClock.elapsedRealtime() - lastResetElapsedMs
            return vendorId == lastResetVid && productId == lastResetPid && elapsed in 0L until RESET_COOLDOWN_MS
        }

        private fun markSelfReset(vendorId: Int, productId: Int) {
            lastResetVid = vendorId
            lastResetPid = productId
            lastResetElapsedMs = SystemClock.elapsedRealtime()
        }

        fun startForDevice(context: Context, device: UsbDevice?, targetDb: Int? = null) {
            val intent = Intent(context, UsbUnlockService::class.java).apply {
                action = ACTION_UNLOCK
                device?.let { putExtra(UsbManager.EXTRA_DEVICE, it) }
                targetDb?.let { putExtra(EXTRA_TARGET_DB, it) }
            }
            context.startForegroundService(intent)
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

        val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        val intentDevice: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
        }

        val initialName = intentDevice?.productName?.takeIf { it.isNotBlank() } ?: "USB-C Audio Adapter"
        val initialNotification = buildNotification(
            title = "DacVolumeFix",
            text = "Unlocking $initialName...",
            contentIntent = makeMainPendingIntent(),
            ongoing = true
        )
        // Always satisfy startForegroundService() contract immediately before any stopSelf()
        updateForegroundNotification(initialNotification)

        val device = intentDevice ?: findConnectedAudioDevice(usbManager)
        if (device == null) {
            AppLogger.w(TAG, "No USB audio device available at service start. Cleaning up and stopping.")
            cleanupAndStop()
            return START_NOT_STICKY
        }

        if (activeDevice?.deviceId != device.deviceId) {
            reApplyCount.set(0)
        }
        activeDevice = device

        unlockJob?.cancel()
        unlockJob = serviceScope.launch {
            try {
                handleUnlock(usbManager, device, intent)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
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
        val hasExplicitTarget = specifiedDb != null && specifiedDb != Integer.MIN_VALUE
        val targetVolumeDb = if (hasExplicitTarget) {
            specifiedDb.coerceIn(-80, 0)
        } else {
            repository.getTargetVolume(device.vendorId, device.productId)
        }

        // Prevent USBDEVFS_RESET re-enumeration loop when triggered by OS attach right after loud reset
        if (!hasExplicitTarget &&
            isWithinSelfResetCooldown(device.vendorId, device.productId) &&
            repository.getDeviceStatus(device.vendorId, device.productId) == DeviceStatus.Applied
        ) {
            AppLogger.i(TAG, "Self-reset cooldown active for VID: ${device.vendorId}, PID: ${device.productId}. Keeping Applied status.")
            val readDb = repository.getReadVolumeDb(device.vendorId, device.productId) ?: targetVolumeDb
            val keepAlive = repository.isDriftGuardEnabled
            if (keepAlive) setupPlaybackCallback(device)
            finishWithStatus(
                device = device,
                targetVolumeDb = targetVolumeDb,
                status = DeviceStatus.Applied,
                decisionName = WriteMode.DoneAlready.name,
                reason = "Self-reset re-enumeration skipped",
                title = if (targetVolumeDb == 0) "Volume Unlocked — 0 dB Full Output" else "Volume Unlocked — $targetVolumeDb dB",
                text = "Set $targetVolumeDb dB · read back $readDb dB",
                contentIntent = makeMainPendingIntent(),
                detailsIntent = makeDiagnosticsPendingIntent(),
                keepAliveForMonitor = keepAlive,
                autoDismissMs = 5000L
            )
            return
        }

        val now = System.currentTimeMillis()
        if (!hasExplicitTarget && device.vendorId == lastVid && device.productId == lastPid && (now - lastUnlockTimeMs) < 1000L) {
            if (repository.getDeviceStatus(device.vendorId, device.productId) == DeviceStatus.Applied) {
                AppLogger.i(TAG, "Debounce: Skipping duplicate unlock for VID: ${device.vendorId}, PID: ${device.productId}")
                val readDb = repository.getReadVolumeDb(device.vendorId, device.productId) ?: targetVolumeDb
                val keepAlive = repository.isDriftGuardEnabled
                if (keepAlive) setupPlaybackCallback(device)
                finishWithStatus(
                    device = device,
                    targetVolumeDb = targetVolumeDb,
                    status = DeviceStatus.Applied,
                    decisionName = WriteMode.DoneAlready.name,
                    reason = "Debounced duplicate unlock",
                    title = if (targetVolumeDb == 0) "Volume Unlocked — 0 dB Full Output" else "Volume Unlocked — $targetVolumeDb dB",
                    text = "Set $targetVolumeDb dB · read back $readDb dB",
                    contentIntent = makeMainPendingIntent(),
                    detailsIntent = makeDiagnosticsPendingIntent(),
                    keepAliveForMonitor = keepAlive,
                    autoDismissMs = 5000L
                )
                return
            }
        }
        lastVid = device.vendorId
        lastPid = device.productId
        lastUnlockTimeMs = now

        delay(200L)

        if (!usbManager.hasPermission(device)) {
            AppLogger.w(TAG, "No USB permission for ${device.productName}")
            val permIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(UsbTrampolineActivity.EXTRA_REQUEST_PERMISSION_DEVICE, device)
            }
            val permPendingIntent = PendingIntent.getActivity(
                this,
                REQ_CODE_PERM,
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
                contentIntent = permPendingIntent,
                autoDismissMs = 15000L
            )
            return
        }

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
                retryIntent = makeRetryPendingIntent(device, targetVolumeDb),
                autoDismissMs = 15000L
            )
            return
        }

        val rawDescriptors = conn.rawDescriptors
        try {
            conn.close()
        } catch (_: Exception) {}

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
                detailsIntent = makeDiagnosticsPendingIntent(),
                autoDismissMs = 15000L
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
                reason = "Feature Unit found but lacks writable volume controls",
                title = "DAC Unsupported",
                text = getString(R.string.notification_fu_no_volume),
                contentIntent = makeMainPendingIntent(),
                detailsIntent = makeDiagnosticsPendingIntent(),
                autoDismissMs = 15000L
            )
            return
        }

        targetIsUac2 = unitsWithVolume.first().isUac2

        val audioState = getAudioState()
        val decision = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            deviceStatus = DeviceStatus.Unknown, // Explicit/new attach run should still apply quiet first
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
                text = "DAC Volume unlock was stopped due to fatal state",
                autoDismissMs = 15000L
            )
            return
        }

        var result: UnlockResult? = null

        if (decision == WriteMode.ApplyQuiet) {
            result = DacVolumeEngine.unlockDac(usbManager, device, targetVolumeDb, mode = WriteMode.ApplyQuiet)

            if (result.success) {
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
                val secondAudioState = getAudioState()
                val secondDecision = decide(
                    hasPermission = true,
                    hasVolumeFeatureUnit = true,
                    deviceStatus = DeviceStatus.Unknown,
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
                    markSelfReset(device.vendorId, device.productId)
                    result = DacVolumeEngine.unlockDac(usbManager, device, targetVolumeDb, mode = WriteMode.ApplyLoud)
                    if (result.success) {
                        activeTargetDb = result.appliedVolumeDb
                        targetFeatureUnitId = result.featureUnitId
                        targetInterfaceNumber = result.interfaceNumber
                        targetChannel = result.channel
                    }
                }
            }
        } else if (decision == WriteMode.ApplyLoud) {
            markSelfReset(device.vendorId, device.productId)
            result = DacVolumeEngine.unlockDac(usbManager, device, targetVolumeDb, mode = WriteMode.ApplyLoud)
            if (result.success) {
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

    private fun setupPlaybackCallback(device: UsbDevice) {
        if (!repository.isDriftGuardEnabled) {
            AppLogger.i(TAG, "Playback drift guard disabled by user preference.")
            return
        }
        if (playbackCallback != null) return

        reApplyCount.set(0)
        val cb = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
                if (reApplyCount.get() >= 5) {
                    AppLogger.i(TAG, "Playback callback: Re-apply cap reached (5/5). Skipping.")
                    return
                }

                reApplyJob?.cancel()
                reApplyJob = serviceScope.launch {
                    delay(1000L)
                    val dev = activeDevice ?: return@launch
                    val currentTargetDb = activeTargetDb ?: return@launch

                    val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
                    if (!usbManager.hasPermission(dev)) return@launch

                    val probe = withTimeoutOrNull(2000L) {
                        val conn = try { usbManager.openDevice(dev) } catch (_: Exception) { null } ?: return@withTimeoutOrNull null
                        try {
                            val unitId = targetFeatureUnitId ?: 2
                            val intfNum = targetInterfaceNumber ?: 0
                            val ch = targetChannel ?: 0
                            val v = DacVolumeEngine.readChannelVolume(conn, unitId, intfNum, ch)
                            val resStep = DacVolumeEngine.readChannelResolution(conn, unitId, intfNum, ch, isUac2 = targetIsUac2)
                            Pair(v, maxOf(resStep ?: 256, 256))
                        } finally {
                            try { conn.close() } catch (_: Exception) {}
                        }
                    }

                    val currentVal = probe?.first
                    val tolerance = probe?.second ?: 256

                    if (currentVal == null) {
                        AppLogger.d(TAG, "Playback callback: readChannelVolume returned null (unclaimed read blocked by kernel). Skipping re-apply.")
                        return@launch
                    }

                    val expected = (currentTargetDb * 256).toShort().toInt()
                    if (abs(currentVal - expected) > tolerance) {
                        val attempt = reApplyCount.incrementAndGet()
                        AppLogger.i(TAG, "Playback started and volume drifted (read: $currentVal, target: $expected). Automatic re-apply #$attempt/5 to $currentTargetDb dB.")
                        val applyRes = withTimeoutOrNull(3000L) {
                            DacVolumeEngine.unlockDac(usbManager, dev, currentTargetDb, mode = WriteMode.ApplyQuiet)
                        }
                        if (applyRes != null && applyRes.success) {
                            activeTargetDb = applyRes.appliedVolumeDb
                            repository.setReadVolumeDb(dev.vendorId, dev.productId, applyRes.readVolumeDb ?: applyRes.appliedVolumeDb)
                        }
                    }
                }
            }
        }

        playbackCallback = cb
        audioManager.registerAudioPlaybackCallback(cb, mainHandler)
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun makeMainPendingIntent(): PendingIntent {
        return PendingIntent.getActivity(
            this,
            REQ_CODE_MAIN,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun makeDiagnosticsPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("extra_navigate_to", "diagnostics")
        }
        return PendingIntent.getActivity(
            this,
            REQ_CODE_DIAG,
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
            REQ_CODE_RETRY,
            retryIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun cleanupResources() {
        deferJob?.cancel()
        reApplyJob?.cancel()
        playbackCallback?.let {
            audioManager.unregisterAudioPlaybackCallback(it)
        }
        playbackCallback = null
        activeDevice = null
    }

    private fun cleanupAndStop() {
        cleanupResources()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(detachReceiver)
        } catch (_: Exception) {}
        unlockJob?.cancel()
        cleanupResources()
        serviceScope.cancel()
        AppLogger.i(TAG, "UsbUnlockService destroyed")
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
