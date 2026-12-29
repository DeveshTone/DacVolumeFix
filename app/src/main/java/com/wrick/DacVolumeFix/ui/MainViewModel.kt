package com.wrick.DacVolumeFix.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.lifecycle.AndroidViewModel
import com.wrick.DacVolumeFix.data.DacRepository
import com.wrick.DacVolumeFix.data.DeviceStatus
import com.wrick.DacVolumeFix.service.UsbUnlockService
import com.wrick.DacVolumeFix.usb.DacVolumeEngine
import com.wrick.DacVolumeFix.util.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class MainViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "MainViewModel"
    }

    private val repository = DacRepository(application)
    private val usbManager = application.getSystemService(Context.USB_SERVICE) as UsbManager

    private val _uiState = MutableStateFlow<DacUiState>(DacUiState.Idle)
    val uiState: StateFlow<DacUiState> = _uiState.asStateFlow()

    private val _isAutoApplyEnabled = MutableStateFlow(repository.isAutoApplyEnabled)
    val isAutoApplyEnabled: StateFlow<Boolean> = _isAutoApplyEnabled.asStateFlow()

    private val _isDriftGuardEnabled = MutableStateFlow(repository.isDriftGuardEnabled)
    val isDriftGuardEnabled: StateFlow<Boolean> = _isDriftGuardEnabled.asStateFlow()

    private val _liveVolumeDb = MutableStateFlow(0)
    val liveVolumeDb: StateFlow<Int> = _liveVolumeDb.asStateFlow()

    var currentDevice: UsbDevice? = null
        private set

    init {
        refreshDeviceState()
    }

    fun setAutoApply(enabled: Boolean) {
        repository.isAutoApplyEnabled = enabled
        _isAutoApplyEnabled.value = enabled
    }

    fun setDriftGuard(enabled: Boolean) {
        repository.isDriftGuardEnabled = enabled
        _isDriftGuardEnabled.value = enabled
        if (!enabled) {
            val app = getApplication<Application>()
            try {
                app.stopService(Intent(app, UsbUnlockService::class.java))
            } catch (_: Exception) {}
        }
    }

    fun refreshDeviceState() {
        val foundDevice = DacVolumeEngine.findAudioDevice(usbManager)
        currentDevice = foundDevice

        if (foundDevice != null) {
            val name = foundDevice.productName?.takeIf { it.isNotBlank() } ?: "USB Audio DAC"
            val vidHex = String.format("0x%04X", foundDevice.vendorId)
            val pidHex = String.format("0x%04X", foundDevice.productId)
            val targetDb = repository.getTargetVolume(foundDevice.vendorId, foundDevice.productId)
            _liveVolumeDb.value = targetDb

            val volFormatted = "$targetDb dB"
            val idsFormatted = "VID $vidHex · PID $pidHex"

            val status = repository.getDeviceStatus(foundDevice.vendorId, foundDevice.productId)
            val lastDecision = repository.getLastDecision(foundDevice.vendorId, foundDevice.productId)

            when (status) {
                DeviceStatus.Applied -> {
                    val readDb = repository.getReadVolumeDb(foundDevice.vendorId, foundDevice.productId) ?: targetDb
                    _uiState.value = DacUiState.UnlockSuccess(
                        deviceName = name,
                        volumeDb = targetDb,
                        volumeFormatted = volFormatted,
                        statusMessage = "Set $volFormatted · Verified $readDb dB",
                        idsFormatted = idsFormatted
                    )
                }
                DeviceStatus.Unsupported -> {
                    val detail = lastDecision?.second?.takeIf { it.isNotBlank() }
                        ?: "This DAC has no hardware volume Feature Unit."
                    _uiState.value = DacUiState.UnlockFailed(
                        deviceName = name,
                        reason = detail,
                        isUnsupported = true,
                        idsFormatted = idsFormatted
                    )
                }
                DeviceStatus.NoPermission -> {
                    _uiState.value = DacUiState.UnlockFailed(
                        deviceName = name,
                        reason = "USB permission required to read and program hardware volume.",
                        needsPermission = true,
                        idsFormatted = idsFormatted
                    )
                }
                DeviceStatus.Failed,
                DeviceStatus.Blocked -> {
                    val detail = lastDecision?.second?.takeIf { it.isNotBlank() }
                        ?: "Status: ${status.name}"
                    _uiState.value = DacUiState.UnlockFailed(
                        deviceName = name,
                        reason = detail,
                        idsFormatted = idsFormatted
                    )
                }
                else -> {
                    _uiState.value = DacUiState.DacConnected(
                        deviceName = name,
                        vendorIdHex = vidHex,
                        productIdHex = pidHex,
                        targetVolumeDb = targetDb,
                        targetVolumeFormatted = volFormatted,
                        idsFormatted = idsFormatted
                    )
                }
            }
        } else {
            currentDevice = null
            _liveVolumeDb.value = 0
            _uiState.value = DacUiState.Idle
        }
    }

    fun setLiveVolume(volumeDb: Int) {
        val clamped = volumeDb.coerceIn(-80, 0)
        _liveVolumeDb.value = clamped
    }

    fun commitLiveVolume(volumeDb: Int) {
        val clamped = volumeDb.coerceIn(-80, 0)
        _liveVolumeDb.value = clamped
        currentDevice?.let { dev ->
            repository.setTargetVolume(dev.vendorId, dev.productId, clamped)
            val volFormatted = "$clamped dB"
            val state = _uiState.value
            if (state is DacUiState.DacConnected) {
                _uiState.value = state.copy(
                    targetVolumeDb = clamped,
                    targetVolumeFormatted = volFormatted
                )
            }
        }
    }

    fun triggerManualApply(onNeedPermission: (UsbDevice) -> Unit) {
        applyLiveVolume(_liveVolumeDb.value, onNeedPermission)
    }

    fun applyLiveVolume(volumeDb: Int = _liveVolumeDb.value, onNeedPermission: (UsbDevice) -> Unit) {
        val dev = currentDevice ?: return
        val clampedDb = volumeDb.coerceIn(-80, 0)
        commitLiveVolume(clampedDb)

        val devName = dev.productName?.takeIf { it.isNotBlank() } ?: "USB Audio DAC"
        if (usbManager.hasPermission(dev)) {
            val volFormatted = "$clampedDb dB"
            AppLogger.i(TAG, "Starting UsbUnlockService manually for $devName with target ${clampedDb}dB")
            _uiState.value = DacUiState.Applying(
                deviceName = devName,
                targetVolumeFormatted = volFormatted
            )
            try {
                UsbUnlockService.startForDevice(getApplication(), dev, clampedDb)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to start UsbUnlockService: ${e.message}", e)
                _uiState.value = DacUiState.UnlockFailed(
                    deviceName = devName,
                    reason = "Could not start unlock service: ${e.message ?: "Background restriction"}"
                )
            }
        } else {
            AppLogger.i(TAG, "Requesting USB permission for $devName")
            onNeedPermission(dev)
        }
    }

    fun onPermissionGranted(device: UsbDevice) {
        val devName = device.productName?.takeIf { it.isNotBlank() } ?: "USB Audio DAC"
        val targetDb = repository.getTargetVolume(device.vendorId, device.productId)
        _uiState.value = DacUiState.Applying(
            deviceName = devName,
            targetVolumeFormatted = "$targetDb dB"
        )
        try {
            UsbUnlockService.startForDevice(getApplication(), device, targetDb)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to start UsbUnlockService after permission grant: ${e.message}", e)
            refreshDeviceState()
        }
    }

    fun onPermissionDenied(device: UsbDevice?) {
        device?.let {
            repository.setDeviceStatus(it.vendorId, it.productId, DeviceStatus.NoPermission)
        }
        refreshDeviceState()
    }

    fun onDeviceDetached(detachedDevice: UsbDevice? = null) {
        val dev = detachedDevice ?: currentDevice
        val matchesCurrent = dev == null ||
            currentDevice == null ||
            dev.deviceId == currentDevice?.deviceId ||
            (dev.vendorId == currentDevice?.vendorId && dev.productId == currentDevice?.productId)

        if (!matchesCurrent) return
        if (dev != null && UsbUnlockService.isWithinSelfResetCooldown(dev.vendorId, dev.productId)) {
            return
        }
        dev?.let {
            repository.resetDeviceStatus(it.vendorId, it.productId)
        }
        refreshDeviceState()
    }
}
