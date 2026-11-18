package com.wrick.DacVolumeFix.receiver

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.wrick.DacVolumeFix.R
import com.wrick.DacVolumeFix.service.DacTileService
import com.wrick.DacVolumeFix.service.UsbUnlockService
import com.wrick.DacVolumeFix.ui.MainActivity
import com.wrick.DacVolumeFix.ui.UsbTrampolineActivity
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

        // Note: deviceList may not be populated immediately at BOOT_COMPLETED on all devices/OEMs;
        // this is a best-effort attach handler for DACs plugged in during device boot.
        AppLogger.i(TAG, "BOOT_COMPLETED received. Checking for connected USB audio devices (best-effort).")

        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val device = DacTileService.findAudioDevice(usbManager)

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
                postBootFallbackNotification(context, device)
            }
        } else {
            AppLogger.i(TAG, "No USB permission at boot for ${device.productName}. Posting fallback notification.")
            postBootFallbackNotification(context, device)
        }
    }

    private fun postBootFallbackNotification(context: Context, device: UsbDevice) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                UsbUnlockService.CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            nm.createNotificationChannel(channel)
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(UsbTrampolineActivity.EXTRA_REQUEST_PERMISSION_DEVICE, device)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(context, 0, launchIntent, flags)

        val notification = NotificationCompat.Builder(context, UsbUnlockService.CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notification_dac_detected_title))
            .setContentText(context.getString(R.string.notification_dac_detected_desc))
            .setSmallIcon(R.drawable.ic_notification_dac)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        nm.notify(BOOT_NOTIFICATION_ID, notification)
    }
}
