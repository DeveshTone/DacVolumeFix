package com.wrick.DacVolumeFix.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.wrick.DacVolumeFix.R
import com.wrick.DacVolumeFix.data.DacRepository
import com.wrick.DacVolumeFix.data.DeviceStatus
import com.wrick.DacVolumeFix.ui.MainActivity
import com.wrick.DacVolumeFix.ui.UsbTrampolineActivity
import com.wrick.DacVolumeFix.usb.DacVolumeEngine
import com.wrick.DacVolumeFix.usb.UsbDescriptorParser
import com.wrick.DacVolumeFix.util.AppLogger

class DacTileService : TileService() {

    companion object {
        private const val TAG = "DacTileService"

        fun findAudioDevice(usbManager: UsbManager): UsbDevice? = DacVolumeEngine.findAudioDevice(usbManager)
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        val device = DacVolumeEngine.findAudioDevice(usbManager)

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
        val device = DacVolumeEngine.findAudioDevice(usbManager)

        if (device == null) {
            AppLogger.i(TAG, "Tile clicked but no USB DAC connected.")
            tile.state = Tile.STATE_INACTIVE
            tile.label = getString(R.string.tile_no_dac)
            tile.updateTile()
            return
        }

        val repository = DacRepository(this)
        if (!usbManager.hasPermission(device)) {
            AppLogger.i(TAG, "Tile: NeedPermission. Launching MainActivity.")
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(UsbTrampolineActivity.EXTRA_REQUEST_PERMISSION_DEVICE, device)
            }
            launchActivityAndCollapse(launchIntent)
            return
        }

        // B3: Do not derive hasVolumeFeatureUnit from a failed openDevice.
        val conn = try { usbManager.openDevice(device) } catch (_: Exception) { null }
        if (conn == null) {
            AppLogger.w(TAG, "Tile: openDevice returned null -> Blocked. Starting UsbUnlockService.")
            repository.setDeviceStatus(device.vendorId, device.productId, DeviceStatus.Blocked)
            try {
                UsbUnlockService.startForDevice(this, device)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Tile failed to start UsbUnlockService: ${e.message}", e)
            }
            return
        }

        val rawDesc = conn.rawDescriptors
        try { conn.close() } catch (_: Exception) {}
        val hasVolumeFu = UsbDescriptorParser.hasVolumeFeatureUnits(rawDesc)

        if (!hasVolumeFu) {
            AppLogger.i(TAG, "Tile: Device lacks volume Feature Unit -> Unsupported.")
            repository.setDeviceStatus(device.vendorId, device.productId, DeviceStatus.Unsupported)
            return
        }

        try {
            UsbUnlockService.startForDevice(this, device)
            tile.state = Tile.STATE_ACTIVE
            tile.label = getString(R.string.tile_applied)
            tile.updateTile()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Tile failed to start UsbUnlockService: ${e.message}", e)
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchActivityAndCollapse(launchIntent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(launchIntent)
        }
    }
}
