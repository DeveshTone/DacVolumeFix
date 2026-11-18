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
import com.wrick.DacVolumeFix.service.UsbUnlockService
import com.wrick.DacVolumeFix.util.AppLogger

/**
 * Invisible trampoline activity that receives Android OS auto-launch
 * for USB_DEVICE_ATTACHED via device_filter.xml pre-grant, validates that
 * the device has an audio interface, checks permission, and either starts
 * UsbUnlockService or launches MainActivity to request user permission.
 */
class UsbTrampolineActivity : Activity() {

    companion object {
        private const val TAG = "UsbTrampoline"
        const val FALLBACK_NOTIFICATION_ID = 1003
        const val EXTRA_REQUEST_PERMISSION_DEVICE = "extra_request_permission_device"

        fun isAudioDevice(device: UsbDevice): Boolean {
            for (i in 0 until device.interfaceCount) {
                if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                    return true
                }
            }
            return false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLogger.i(TAG, "UsbTrampolineActivity triggered: $intent")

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
                val repository = DacRepository(this)
                if (repository.isAutoApplyEnabled) {
                    val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
                    val hasPerm = usbManager.hasPermission(device)
                    if (!hasPerm) {
                        AppLogger.i(TAG, "NeedPermission for ${device.productName}. Dispatching to MainActivity.")
                        launchMainActivityForPermission(device)
                    } else {
                        val conn = try { usbManager.openDevice(device) } catch (_: Exception) { null }
                        if (conn == null) {
                            AppLogger.w(TAG, "openDevice returned null for ${device.productName} -> Blocked")
                            repository.setDeviceStatus(device.vendorId, device.productId, com.wrick.DacVolumeFix.data.DeviceStatus.Blocked)
                            try {
                                UsbUnlockService.startForDevice(this, device)
                            } catch (e: Exception) {
                                AppLogger.e(TAG, "Foreground service start failed: ${e.message}", e)
                                postFallbackNotification(device)
                            }
                        } else {
                            val rawDesc = conn.rawDescriptors
                            try { conn.close() } catch (_: Exception) {}
                            val hasVolumeFu = com.wrick.DacVolumeFix.usb.UsbDescriptorParser.hasVolumeFeatureUnits(rawDesc)

                            val decision = com.wrick.DacVolumeFix.usb.decide(
                                hasPermission = true,
                                hasVolumeFeatureUnit = hasVolumeFu,
                                deviceStatus = repository.getDeviceStatus(device.vendorId, device.productId)
                            )

                            when (decision) {
                                com.wrick.DacVolumeFix.usb.WriteMode.NeedPermission -> {
                                    AppLogger.i(TAG, "decide() -> NeedPermission for ${device.productName}. Dispatching to MainActivity.")
                                    launchMainActivityForPermission(device)
                                }
                                com.wrick.DacVolumeFix.usb.WriteMode.Unsupported -> {
                                    AppLogger.i(TAG, "decide() -> Unsupported for ${device.productName}")
                                    repository.setDeviceStatus(device.vendorId, device.productId, com.wrick.DacVolumeFix.data.DeviceStatus.Unsupported)
                                }
                                com.wrick.DacVolumeFix.usb.WriteMode.DoneAlready -> {
                                    AppLogger.i(TAG, "decide() -> DoneAlready for ${device.productName}")
                                }
                                com.wrick.DacVolumeFix.usb.WriteMode.ApplyQuiet,
                                com.wrick.DacVolumeFix.usb.WriteMode.ApplyLoud,
                                com.wrick.DacVolumeFix.usb.WriteMode.Defer,
                                com.wrick.DacVolumeFix.usb.WriteMode.Stop -> {
                                    try {
                                        AppLogger.i(TAG, "decide() -> $decision. Starting UsbUnlockService for ${device.productName}")
                                        UsbUnlockService.startForDevice(this, device)
                                    } catch (e: Exception) {
                                        AppLogger.e(TAG, "Foreground service start failed: ${e.message}", e)
                                        postFallbackNotification(device)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    AppLogger.i(TAG, "Auto-apply disabled in preferences. Trampoline exiting without service trigger.")
                }
            }
        }

        finishAndRemoveTask()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    private fun launchMainActivityForPermission(device: UsbDevice) {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_REQUEST_PERMISSION_DEVICE, device)
        }
        startActivity(launchIntent)
    }

    private fun postFallbackNotification(device: UsbDevice) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                UsbUnlockService.CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            nm.createNotificationChannel(channel)
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_REQUEST_PERMISSION_DEVICE, device)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(this, 0, launchIntent, flags)

        val notification = NotificationCompat.Builder(this, UsbUnlockService.CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_dac_detected_title))
            .setContentText(getString(R.string.notification_dac_detected_desc))
            .setSmallIcon(R.drawable.ic_notification_dac)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        nm.notify(FALLBACK_NOTIFICATION_ID, notification)
    }
}
