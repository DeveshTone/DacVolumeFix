package com.wrick.DacVolumeFix.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.SystemClock
import com.wrick.DacVolumeFix.service.DacTileService
import com.wrick.DacVolumeFix.service.UsbUnlockService
import com.wrick.DacVolumeFix.util.AppLogger

class ApplyReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ApplyReceiver"
        const val ACTION_APPLY = "com.wrick.DacVolumeFix.ACTION_APPLY"
        private const val RATE_LIMIT_MS = 2000L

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
        lastApplyTimestampMs = now

        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val device = DacTileService.findAudioDevice(usbManager)

        if (device == null) {
            AppLogger.w(TAG, "ACTION_APPLY received but no USB Audio device connected")
            return
        }

        val repository = com.wrick.DacVolumeFix.data.DacRepository(context)
        val hasPerm = usbManager.hasPermission(device)
        if (!hasPerm) {
            AppLogger.w(TAG, "ACTION_APPLY: No permission for ${device.productName}")
            repository.setDeviceStatus(device.vendorId, device.productId, com.wrick.DacVolumeFix.data.DeviceStatus.NoPermission)
            return
        }

        // B3: Do not derive hasVolumeFeatureUnit from a failed openDevice.
        val conn = try { usbManager.openDevice(device) } catch (_: Exception) { null }
        if (conn == null) {
            AppLogger.w(TAG, "ACTION_APPLY: openDevice returned null -> Blocked. Starting UsbUnlockService.")
            repository.setDeviceStatus(device.vendorId, device.productId, com.wrick.DacVolumeFix.data.DeviceStatus.Blocked)
            try {
                UsbUnlockService.startForDevice(context, device)
            } catch (e: Exception) {
                AppLogger.e(TAG, "ACTION_APPLY failed to start service: ${e.message}", e)
            }
            return
        }

        val rawDesc = conn.rawDescriptors
        try { conn.close() } catch (_: Exception) {}
        val hasVolumeFu = com.wrick.DacVolumeFix.usb.UsbDescriptorParser.hasVolumeFeatureUnits(rawDesc)

        if (!hasVolumeFu) {
            AppLogger.w(TAG, "ACTION_APPLY: Device lacks volume FU -> Unsupported.")
            repository.setDeviceStatus(device.vendorId, device.productId, com.wrick.DacVolumeFix.data.DeviceStatus.Unsupported)
            return
        }

        try {
            UsbUnlockService.startForDevice(context, device)
        } catch (e: Exception) {
            AppLogger.e(TAG, "ACTION_APPLY failed to start service: ${e.message}", e)
        }
    }
}
