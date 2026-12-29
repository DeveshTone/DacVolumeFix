package com.wrick.DacVolumeFix.receiver

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.wrick.DacVolumeFix.R
import com.wrick.DacVolumeFix.data.DacRepository
import com.wrick.DacVolumeFix.data.DeviceStatus
import com.wrick.DacVolumeFix.service.UsbUnlockService
import com.wrick.DacVolumeFix.ui.MainActivity
import com.wrick.DacVolumeFix.ui.UsbTrampolineActivity
import com.wrick.DacVolumeFix.usb.DacVolumeEngine
import com.wrick.DacVolumeFix.usb.UsbDescriptorParser
import com.wrick.DacVolumeFix.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ApplyReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ApplyReceiver"
        const val ACTION_APPLY = "com.wrick.DacVolumeFix.ACTION_APPLY"
        private const val RATE_LIMIT_MS = 2000L
        private const val FALLBACK_NOTIFICATION_ID = 1005

        @Volatile
        private var lastApplyTimestampMs = 0L
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_APPLY) {
            AppLogger.w(TAG, "Ignored unexpected action: ${intent?.action}")
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastApplyTimestampMs < RATE_LIMIT_MS) {
            AppLogger.w(TAG, "Rate-limited ACTION_APPLY request (<2000ms since last invocation)")
            return
        }

        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val device = DacVolumeEngine.findAudioDevice(usbManager)
        if (device == null) {
            AppLogger.w(TAG, "ACTION_APPLY received but no USB Audio device connected")
            return
        }
        lastApplyTimestampMs = now

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repository = DacRepository(appContext)
                if (!usbManager.hasPermission(device)) {
                    AppLogger.w(TAG, "ACTION_APPLY: No permission for ${device.productName}")
                    repository.setDeviceStatus(device.vendorId, device.productId, DeviceStatus.NoPermission)
                    postFallbackNotification(appContext, device, needsPermission = true)
                    return@launch
                }

                val conn = try { usbManager.openDevice(device) } catch (_: Exception) { null }
                if (conn == null) {
                    AppLogger.w(TAG, "ACTION_APPLY: openDevice returned null -> Blocked. Starting UsbUnlockService.")
                    repository.setDeviceStatus(device.vendorId, device.productId, DeviceStatus.Blocked)
                    startServiceOrNotify(appContext, device)
                    return@launch
                }

                val rawDesc = conn.rawDescriptors
                try { conn.close() } catch (_: Exception) {}
                val hasVolumeFu = UsbDescriptorParser.hasVolumeFeatureUnits(rawDesc)

                if (!hasVolumeFu) {
                    AppLogger.w(TAG, "ACTION_APPLY: Device lacks volume FU -> Unsupported.")
                    repository.setDeviceStatus(device.vendorId, device.productId, DeviceStatus.Unsupported)
                    return@launch
                }

                startServiceOrNotify(appContext, device)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun startServiceOrNotify(context: Context, device: UsbDevice) {
        try {
            UsbUnlockService.startForDevice(context, device)
        } catch (e: Exception) {
            AppLogger.e(TAG, "ACTION_APPLY failed to start foreground service: ${e.message}", e)
            postFallbackNotification(context, device, needsPermission = false)
        }
    }

    private fun postFallbackNotification(context: Context, device: UsbDevice, needsPermission: Boolean) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            UsbUnlockService.CHANNEL_ID,
            context.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (needsPermission) {
                putExtra(UsbTrampolineActivity.EXTRA_REQUEST_PERMISSION_DEVICE, device)
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            FALLBACK_NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, UsbUnlockService.CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notification_dac_detected_title))
            .setContentText(
                if (needsPermission) context.getString(R.string.notification_tap_allow_usb)
                else context.getString(R.string.notification_dac_detected_desc)
            )
            .setSmallIcon(R.drawable.ic_notification_dac)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setTimeoutAfter(15000L)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        nm.notify(FALLBACK_NOTIFICATION_ID, notification)
    }
}
