package com.wrick.DacVolumeFix.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.wrick.DacVolumeFix.R
import com.wrick.DacVolumeFix.data.DacRepository
import com.wrick.DacVolumeFix.ui.MainActivity
import com.wrick.DacVolumeFix.ui.UsbTrampolineActivity
import com.wrick.DacVolumeFix.util.AppLogger

class DacTileService : TileService() {

    companion object {
        private const val TAG = "DacTileService"

        fun findAudioDevice(usbManager: UsbManager): UsbDevice? {
            for (device in usbManager.deviceList.values) {
                for (i in 0 until device.interfaceCount) {
                    if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                        return device
                    }
                }
            }
            return null
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        val device = findAudioDevice(usbManager)

        if (device == null) {
            tile.state = Tile.STATE_INACTIVE
            tile.label = getString(R.string.tile_no_dac)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = getString(R.string.tile_disconnected)
            }
        } else if (!usbManager.hasPermission(device)) {
            tile.state = Tile.STATE_INACTIVE
            tile.label = getString(R.string.tile_permission_needed)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = device.productName ?: "USB DAC"
            }
        } else {
            tile.state = Tile.STATE_ACTIVE
            tile.label = getString(R.string.tile_apply_label)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = device.productName ?: "USB DAC"
            }
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        val device = findAudioDevice(usbManager)

        if (device == null) {
            AppLogger.i(TAG, "Tile clicked but no USB DAC connected.")
            tile.state = Tile.STATE_INACTIVE
            tile.label = getString(R.string.tile_no_dac)
            tile.updateTile()
            return
        }

        val repository = DacRepository(this)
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
            com.wrick.DacVolumeFix.usb.WriteMode.DoneAlready,
            com.wrick.DacVolumeFix.usb.WriteMode.ApplyQuiet,
            com.wrick.DacVolumeFix.usb.WriteMode.ApplyLoud -> {
                AppLogger.i(TAG, "Tile decide() -> $decision for ${device.productName}")
                try {
                    UsbUnlockService.startForDevice(this, device)
                    tile.state = Tile.STATE_ACTIVE
                    tile.label = getString(R.string.tile_applied)
                    tile.updateTile()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Tile failed to start UsbUnlockService: ${e.message}", e)
                }
            }
            com.wrick.DacVolumeFix.usb.WriteMode.NeedPermission -> {
                AppLogger.i(TAG, "Tile decide() -> NeedPermission. Launching MainActivity.")
                val launchIntent = Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(UsbTrampolineActivity.EXTRA_REQUEST_PERMISSION_DEVICE, device)
                }
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    0,
                    launchIntent,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    } else {
                        PendingIntent.FLAG_UPDATE_CURRENT
                    }
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startActivityAndCollapse(pendingIntent)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(launchIntent)
                }
            }
            com.wrick.DacVolumeFix.usb.WriteMode.Unsupported,
            com.wrick.DacVolumeFix.usb.WriteMode.Defer,
            com.wrick.DacVolumeFix.usb.WriteMode.Stop -> {
                AppLogger.i(TAG, "Tile decide() -> $decision for ${device.productName}")
            }
        }
    }
}
