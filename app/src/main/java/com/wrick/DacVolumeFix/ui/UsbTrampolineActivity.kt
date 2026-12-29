package com.wrick.DacVolumeFix.ui

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import com.wrick.DacVolumeFix.R
import com.wrick.DacVolumeFix.data.DacRepository
import com.wrick.DacVolumeFix.data.DeviceStatus
import com.wrick.DacVolumeFix.service.UsbUnlockService
import com.wrick.DacVolumeFix.util.AppLogger

/**
 * Lightweight invisible trampoline activity for USB_DEVICE_ATTACHED.
 * Performs zero blocking USB I/O on the main thread; validates audio interface class
 * and permissions in-memory, then dispatches to UsbUnlockService or MainActivity.
 */
class UsbTrampolineActivity : Activity() {

    companion object {
        private const val TAG = "UsbTrampoline"
        const val FALLBACK_NOTIFICATION_ID = 1003
        const val EXTRA_REQUEST_PERMISSION_DEVICE = "extra_request_permission_device"

        fun isAudioDevice(device: UsbDevice): Boolean {
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO && intf.interfaceSubclass == 0x01) {
                    return true
                }
            }
            return false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            AppLogger.i(TAG, "UsbTrampolineActivity triggered: ${intent?.action}")

            if (UsbManager.ACTION_USB_DEVICE_ATTACHED == intent?.action) {
                val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                }

                if (device == null) {
                    AppLogger.w(TAG, "EXTRA_DEVICE is null in USB_DEVICE_ATTACHED intent")
                } else if (!isAudioDevice(device)) {
                    AppLogger.i(TAG, "Ignored non-audio USB device: ${device.productName} [VID: 0x${device.vendorId.toString(16)}, PID: 0x${device.productId.toString(16)}]")
                } else {
                    val repository = DacRepository(applicationContext)
                    if (!repository.isAutoApplyEnabled) {
                        AppLogger.i(TAG, "Auto-apply disabled in preferences. Trampoline exiting.")
                    } else if (
                        UsbUnlockService.isWithinSelfResetCooldown(device.vendorId, device.productId) &&
                        repository.getDeviceStatus(device.vendorId, device.productId) == DeviceStatus.Applied
                    ) {
                        AppLogger.i(TAG, "Skipping trampoline attach during self-reset window for ${device.productName}")
                    } else {
                        val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
                        if (!usbManager.hasPermission(device)) {
                            AppLogger.i(TAG, "NeedPermission for ${device.productName}. Dispatching to MainActivity.")
                            launchMainActivityForPermission(device)
                        } else {
                            try {
                                AppLogger.i(TAG, "Starting UsbUnlockService for ${device.productName}")
                                UsbUnlockService.startForDevice(applicationContext, device)
                            } catch (e: Exception) {
                                AppLogger.e(TAG, "Foreground service start failed: ${e.message}", e)
                                postFallbackNotification(device, needsPermission = false)
                            }
                        }
                    }
                }
            }
        } finally {
            finishAndRemoveTask()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }
        }
    }

    private fun launchMainActivityForPermission(device: UsbDevice) {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_REQUEST_PERMISSION_DEVICE, device)
        }
        try {
            startActivity(launchIntent)
        } catch (e: Exception) {
            AppLogger.e(TAG, "launchMainActivityForPermission blocked: ${e.message}", e)
            postFallbackNotification(device, needsPermission = true)
        }
    }

    private fun postFallbackNotification(device: UsbDevice, needsPermission: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            UsbUnlockService.CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (needsPermission) {
                putExtra(EXTRA_REQUEST_PERMISSION_DEVICE, device)
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            FALLBACK_NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, UsbUnlockService.CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_dac_detected_title))
            .setContentText(
                if (needsPermission) getString(R.string.notification_tap_allow_usb)
                else getString(R.string.notification_dac_detected_desc)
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
