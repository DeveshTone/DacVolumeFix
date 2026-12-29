package com.wrick.DacVolumeFix.receiver

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.core.app.NotificationCompat
import com.wrick.DacVolumeFix.R
import com.wrick.DacVolumeFix.data.DacRepository
import com.wrick.DacVolumeFix.service.UsbUnlockService
import com.wrick.DacVolumeFix.ui.MainActivity
import com.wrick.DacVolumeFix.ui.UsbTrampolineActivity
import com.wrick.DacVolumeFix.usb.DacVolumeEngine
import com.wrick.DacVolumeFix.util.AppLogger

class BootReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "BootReceiver"
        private const val BOOT_NOTIFICATION_ID = 1004
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) {
            return
        }

        val repository = DacRepository(context)
        if (!repository.isAutoApplyEnabled) {
            AppLogger.i(TAG, "BOOT_COMPLETED ignored: Auto-apply is disabled.")
            return
        }

        AppLogger.i(TAG, "BOOT_COMPLETED received. Checking for connected USB audio devices (best-effort).")

        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val device = DacVolumeEngine.findAudioDevice(usbManager)

        if (device == null) {
            AppLogger.i(TAG, "No USB audio device enumerated at boot.")
            return
        }

        AppLogger.i(TAG, "Found USB audio device at boot: ${device.productName} [VID: 0x${device.vendorId.toString(16)}, PID: 0x${device.productId.toString(16)}]")

        if (usbManager.hasPermission(device)) {
            try {
                AppLogger.i(TAG, "Permission granted. Starting UsbUnlockService for ${device.productName}")
                UsbUnlockService.startForDevice(context, device)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to start UsbUnlockService at boot: ${e.message}", e)
                postBootFallbackNotification(context, device, needsPermission = false)
            }
        } else {
            AppLogger.i(TAG, "No USB permission at boot for ${device.productName}. Posting fallback notification.")
            postBootFallbackNotification(context, device, needsPermission = true)
        }
    }

    private fun postBootFallbackNotification(context: Context, device: UsbDevice, needsPermission: Boolean) {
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
            BOOT_NOTIFICATION_ID,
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
            .setTimeoutAfter(20000L)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        nm.notify(BOOT_NOTIFICATION_ID, notification)
    }
}
