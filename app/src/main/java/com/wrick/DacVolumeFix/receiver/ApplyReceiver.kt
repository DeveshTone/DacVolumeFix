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
        val rawDesc = if (hasPerm) {
            try {
                val conn = usbManager.openDevice(device)
                val raw = conn?.rawDescriptors
                try { conn?.close() } catch (_: Exception) {}
                raw
            } catch (_: Exception) { null }
        } else {
            null
        }
        val hasVolumeFu = com.wrick.DacVolumeFix.usb.UsbDescriptorParser.hasVolumeFeatureUnits(rawDesc)

        val decision = com.wrick.DacVolumeFix.usb.decide(
            hasPermission = hasPerm,
            hasVolumeFeatureUnit = hasVolumeFu,
            deviceStatus = repository.getDeviceStatus(device.vendorId, device.productId)
        )

        when (decision) {
            com.wrick.DacVolumeFix.usb.WriteMode.ApplyQuiet,
            com.wrick.DacVolumeFix.usb.WriteMode.ApplyLoud,
            com.wrick.DacVolumeFix.usb.WriteMode.DoneAlready -> {
                AppLogger.i(TAG, "ACTION_APPLY decide() -> $decision for ${device.productName}")
                try {
                    UsbUnlockService.startForDevice(context, device)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "ACTION_APPLY failed to start service: ${e.message}", e)
                }
            }
            com.wrick.DacVolumeFix.usb.WriteMode.NeedPermission,
            com.wrick.DacVolumeFix.usb.WriteMode.Unsupported,
            com.wrick.DacVolumeFix.usb.WriteMode.Defer,
            com.wrick.DacVolumeFix.usb.WriteMode.Stop -> {
                AppLogger.w(TAG, "ACTION_APPLY decide() -> $decision for ${device.productName}")
            }
        }
    }
}
