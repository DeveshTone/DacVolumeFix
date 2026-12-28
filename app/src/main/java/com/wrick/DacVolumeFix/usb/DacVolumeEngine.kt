package com.wrick.DacVolumeFix.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import com.wrick.DacVolumeFix.data.DeviceStatus
import com.wrick.DacVolumeFix.util.AppLogger
import com.wrick.DacVolumeFix.util.HiddenApiBypass
import kotlin.math.abs

data class UnlockResult(
    val success: Boolean,
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val appliedVolumeDb: Int,
    val readVolumeDb: Int?,
    val featureUnitId: Int?,
    val interfaceNumber: Int?,
    val channel: Int?,
    val status: DeviceStatus,
    val message: String
)

object DacVolumeEngine {
    private const val TAG = "DacVolumeEngine"

    // USB Audio Class (UAC) Request Types:
    private const val REQUEST_TYPE_SET_INTERFACE = 0x21
    private const val REQUEST_TYPE_SET_DEVICE = 0x20

    private const val REQUEST_TYPE_GET_INTERFACE = 0xA1
    private const val REQUEST_TYPE_GET_DEVICE = 0xA0

    private const val REQUEST_CUR = 0x01
    private const val REQUEST_RES = 0x04
    private const val FU_VOLUME_CONTROL = 0x02

    private const val TIMEOUT_MS = 1500
    private const val DEFAULT_TOLERANCE_FIXED_POINT = 256 // 1.0 dB = 256 in 8.8 fixed-point

    // _IO('U', 20) from linux/usbdevice_fs.h — re-enumerates the device so the
    // kernel audio driver re-binds after a force claim detached it.
    private const val USBDEVFS_RESET = 21780

    fun dbToUacVolumeBytes(volumeDb: Int): ByteArray {
        val clampedDb = volumeDb.coerceIn(-80, 0)
        val fixedPointValue = (clampedDb * 256).toShort()
        val lowByte = (fixedPointValue.toInt() and 0xFF).toByte()
        val highByte = ((fixedPointValue.toInt() shr 8) and 0xFF).toByte()
        return byteArrayOf(lowByte, highByte)
    }

    fun fixedPointToDbRounded(fixedPoint: Int): Int {
        return kotlin.math.round(fixedPoint / 256.0).toInt()
    }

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

    /**
     * Executes DAC unlock targeting Audio Feature Units.
     * F1:
     * - ApplyQuiet: Strategy 1 and 2 only (SET_CUR without claim; never claim, never reset).
     *   Returns Blocked/Failed when quiet is exhausted; does not escalate.
     * - ApplyLoud: Strategy 3 (non-force claim) then Strategy 4 (force claim + reset).
     */
    fun unlockDac(
        usbManager: UsbManager,
        device: UsbDevice,
        targetVolumeDb: Int = 0,
        mode: WriteMode = WriteMode.ApplyQuiet
    ): UnlockResult {
        val deviceName = device.productName ?: device.deviceName
        val vid = device.vendorId
        val pid = device.productId

        AppLogger.i(TAG, "Starting descriptor-driven DAC unlock ($mode) for $deviceName [VID: 0x${vid.toString(16)}, PID: 0x${pid.toString(16)}] to $targetVolumeDb dB")

        if (!usbManager.hasPermission(device)) {
            AppLogger.w(TAG, "USB permission not granted for $deviceName")
            AppLogger.logTransition("NoPermission", vid, pid, reason = "Permission check failed in unlockDac")
            return UnlockResult(
                success = false,
                deviceName = deviceName,
                vendorId = vid,
                productId = pid,
                appliedVolumeDb = targetVolumeDb,
                readVolumeDb = null,
                featureUnitId = null,
                interfaceNumber = null,
                channel = null,
                status = DeviceStatus.NoPermission,
                message = "USB permission not granted. Please approve USB access permission."
            )
        }

        val connection: UsbDeviceConnection? = try {
            usbManager.openDevice(device)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to open USB device: ${e.message}", e)
            null
        }

        if (connection == null) {
            AppLogger.logTransition("Blocked", vid, pid, reason = "openDevice returned null")
            return UnlockResult(
                success = false,
                deviceName = deviceName,
                vendorId = vid,
                productId = pid,
                appliedVolumeDb = targetVolumeDb,
                readVolumeDb = null,
                featureUnitId = null,
                interfaceNumber = null,
                channel = null,
                status = DeviceStatus.Blocked,
                message = "Could not open USB connection. Close other USB audio apps and retry."
            )
        }

        val volumeBytes = dbToUacVolumeBytes(targetVolumeDb)

        try {
            var controlIntf: UsbInterface? = null
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO &&
                    intf.interfaceSubclass == 0x01) { // AUDIO_CONTROL
                    controlIntf = intf
                    break
                }
            }

            if (controlIntf == null) {
                AppLogger.w(TAG, "No USB AudioControl interface (Class 1, Subclass 1) found on ${device.productName}")
                AppLogger.logTransition("Unsupported", vid, pid, reason = "No AudioControl interface found")
                return UnlockResult(
                    success = false,
                    deviceName = deviceName,
                    vendorId = vid,
                    productId = pid,
                    appliedVolumeDb = targetVolumeDb,
                    readVolumeDb = null,
                    featureUnitId = null,
                    interfaceNumber = null,
                    channel = null,
                    status = DeviceStatus.Unsupported,
                    message = "This DAC has no hardware volume control"
                )
            }

            val controlIntfId = controlIntf.id
            AppLogger.i(TAG, "Targeting AudioControl Interface #$controlIntfId")

            val rawDescriptors = connection.rawDescriptors
            val parsedFeatureUnits = UsbDescriptorParser.findAudioFeatureUnits(rawDescriptors)
            AppLogger.i(TAG, "Parsed ${parsedFeatureUnits.size} Audio Feature Unit(s) from descriptors")

            if (parsedFeatureUnits.isEmpty()) {
                AppLogger.w(TAG, "No Feature Unit found in descriptors")
                AppLogger.logTransition("Unsupported", vid, pid, reason = "No Feature Unit found")
                return UnlockResult(
                    success = false,
                    deviceName = deviceName,
                    vendorId = vid,
                    productId = pid,
                    appliedVolumeDb = targetVolumeDb,
                    readVolumeDb = null,
                    featureUnitId = null,
                    interfaceNumber = null,
                    channel = null,
                    status = DeviceStatus.Unsupported,
                    message = "This DAC has no hardware volume control"
                )
            }

            val unitsWithVolume = parsedFeatureUnits.filter { it.volumeChannels.isNotEmpty() }
            if (unitsWithVolume.isEmpty()) {
                AppLogger.w(TAG, "Feature Unit found but lacks hardware volume controls")
                AppLogger.logTransition("Unsupported", vid, pid, reason = "Feature Unit lacks volume bit")
                return UnlockResult(
                    success = false,
                    deviceName = deviceName,
                    vendorId = vid,
                    productId = pid,
                    appliedVolumeDb = targetVolumeDb,
                    readVolumeDb = null,
                    featureUnitId = parsedFeatureUnits.first().unitId,
                    interfaceNumber = controlIntfId,
                    channel = null,
                    status = DeviceStatus.Unsupported,
                    message = "This DAC has a feature unit, but lacks hardware volume controls"
                )
            }

            if (mode == WriteMode.ApplyQuiet) {
                // -------------------------------------------------------------
                // STRATEGY 1: Direct SET_CUR (0x21) WITHOUT claiming interface.
                // -------------------------------------------------------------
                AppLogger.i(TAG, "--- Strategy 1: Attempting 0x21 without claiming interface ---")
                for (fu in unitsWithVolume) {
                    val (success, readDb, writtenChannel) = dispatchWrite(
                        connection, fu, controlIntfId, volumeBytes, targetVolumeDb,
                        REQUEST_TYPE_SET_INTERFACE, REQUEST_TYPE_GET_INTERFACE
                    )
                    if (success) {
                        AppLogger.i(TAG, "[STRATEGY 1 SUCCESS] Verified on Unit ${fu.unitId} ch$writtenChannel (Read-back: ${readDb}dB)")
                        AppLogger.logTransition("Applied", vid, pid, unit = fu.unitId, wrote = "${targetVolumeDb}dB", read = "${readDb}dB", strategy = "Strategy1", reason = "Read-back verified")
                        return UnlockResult(
                            success = true,
                            deviceName = deviceName,
                            vendorId = vid,
                            productId = pid,
                            appliedVolumeDb = targetVolumeDb,
                            readVolumeDb = readDb,
                            featureUnitId = fu.unitId,
                            interfaceNumber = controlIntfId,
                            channel = writtenChannel,
                            status = DeviceStatus.Applied,
                            message = "Set $targetVolumeDb dB · read back ${readDb ?: targetVolumeDb} dB"
                        )
                    }
                }

                // -------------------------------------------------------------
                // STRATEGY 2: SET_CUR with Device Recipient (0x20).
                // -------------------------------------------------------------
                AppLogger.i(TAG, "--- Strategy 2: Attempting 0x20 without claim ---")
                for (fu in unitsWithVolume) {
                    val (success, readDb, writtenChannel) = dispatchWrite(
                        connection, fu, controlIntfId, volumeBytes, targetVolumeDb,
                        REQUEST_TYPE_SET_DEVICE, REQUEST_TYPE_GET_DEVICE
                    )
                    if (success) {
                        AppLogger.i(TAG, "[STRATEGY 2 SUCCESS] Verified on Unit ${fu.unitId} ch$writtenChannel (Read-back: ${readDb}dB)")
                        AppLogger.logTransition("Applied", vid, pid, unit = fu.unitId, wrote = "${targetVolumeDb}dB", read = "${readDb}dB", strategy = "Strategy2", reason = "Read-back verified")
                        return UnlockResult(
                            success = true,
                            deviceName = deviceName,
                            vendorId = vid,
                            productId = pid,
                            appliedVolumeDb = targetVolumeDb,
                            readVolumeDb = readDb,
                            featureUnitId = fu.unitId,
                            interfaceNumber = controlIntfId,
                            channel = writtenChannel,
                            status = DeviceStatus.Applied,
                            message = "Set $targetVolumeDb dB · read back ${readDb ?: targetVolumeDb} dB"
                        )
                    }
                }

                // F1: Return Blocked when quiet strategies are exhausted; do NOT escalate!
                AppLogger.logTransition("Blocked", vid, pid, reason = "Quiet write strategies exhausted without claim")
                return UnlockResult(
                    success = false,
                    deviceName = deviceName,
                    vendorId = vid,
                    productId = pid,
                    appliedVolumeDb = targetVolumeDb,
                    readVolumeDb = null,
                    featureUnitId = unitsWithVolume.first().unitId,
                    interfaceNumber = controlIntfId,
                    channel = null,
                    status = DeviceStatus.Blocked,
                    message = "Quiet volume write not supported without interface claim"
                )
            } else if (mode == WriteMode.ApplyLoud) {
                // -------------------------------------------------------------
                // STRATEGY 3: Non-destructive Claim (force = false).
                // -------------------------------------------------------------
                AppLogger.i(TAG, "--- Strategy 3: Attempting non-force claimInterface(force=false) ---")
                var nonForceClaimed = false
                try {
                    nonForceClaimed = connection.claimInterface(controlIntf, false)
                } catch (e: Exception) {
                    AppLogger.w(TAG, "claimInterface(force=false) exception: ${e.message}")
                }

                if (nonForceClaimed) {
                    try {
                        for (fu in unitsWithVolume) {
                            val (success, readDb, writtenChannel) = dispatchWrite(
                                connection, fu, controlIntfId, volumeBytes, targetVolumeDb,
                                REQUEST_TYPE_SET_INTERFACE, REQUEST_TYPE_GET_INTERFACE
                            )
                            if (success) {
                                AppLogger.i(TAG, "[STRATEGY 3 SUCCESS] Verified on Unit ${fu.unitId} ch$writtenChannel with non-force claim")
                                AppLogger.logTransition("Applied", vid, pid, unit = fu.unitId, wrote = "${targetVolumeDb}dB", read = "${readDb}dB", strategy = "Strategy3", reason = "Read-back verified")
                                return UnlockResult(
                                    success = true,
                                    deviceName = deviceName,
                                    vendorId = vid,
                                    productId = pid,
                                    appliedVolumeDb = targetVolumeDb,
                                    readVolumeDb = readDb,
                                    featureUnitId = fu.unitId,
                                    interfaceNumber = controlIntfId,
                                    channel = writtenChannel,
                                    status = DeviceStatus.Applied,
                                    message = "Set $targetVolumeDb dB · read back ${readDb ?: targetVolumeDb} dB"
                                )
                            }
                        }
                    } finally {
                        try {
                            connection.releaseInterface(controlIntf)
                        } catch (e: Exception) {
                            AppLogger.w(TAG, "releaseInterface error: ${e.message}")
                        }
                    }
                }

                // -------------------------------------------------------------
                // STRATEGY 4: Claim (force = true) + SET_CUR + USBDEVFS_RESET.
                // -------------------------------------------------------------
                AppLogger.i(TAG, "--- Strategy 4: Claim + SET_CUR + Driver Re-bind ---")
                var forceClaimed = false
                try {
                    forceClaimed = connection.claimInterface(controlIntf, true)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "claimInterface(force=true) exception: ${e.message}")
                }

                if (forceClaimed) {
                    var anySuccess = false
                    var successfulUnitId = unitsWithVolume.first().unitId
                    var successfulChannel: Int = 0
                    var verifiedReadDb: Int? = null
                    var resetOk = false

                    try {
                        for (fu in unitsWithVolume) {
                            val (success, readDb, writtenChannel) = dispatchWrite(
                                connection, fu, controlIntfId, volumeBytes, targetVolumeDb,
                                REQUEST_TYPE_SET_INTERFACE, REQUEST_TYPE_GET_INTERFACE
                            )
                            if (success) {
                                anySuccess = true
                                successfulUnitId = fu.unitId
                                successfulChannel = writtenChannel
                                verifiedReadDb = readDb
                                break
                            }
                        }
                    } finally {
                        try {
                            connection.releaseInterface(controlIntf)
                        } catch (e: Exception) {
                            AppLogger.w(TAG, "releaseInterface error: ${e.message}")
                        }
                        resetOk = rebindKernelDriver(connection, device) ||
                            resetUsbDevice(connection.fileDescriptor)
                        AppLogger.i(TAG, "Kernel driver re-bind: ok=$resetOk")
                    }

                    if (anySuccess) {
                        if (!resetOk) {
                            AppLogger.e(TAG, "Strategy 4 write accepted but the audio driver could not be re-bound.")
                            AppLogger.logTransition("Blocked", vid, pid, unit = successfulUnitId, strategy = "Strategy4", reason = "Driver re-bind failed")
                            return UnlockResult(
                                success = false,
                                deviceName = deviceName,
                                vendorId = vid,
                                productId = pid,
                                appliedVolumeDb = targetVolumeDb,
                                readVolumeDb = verifiedReadDb,
                                featureUnitId = successfulUnitId,
                                interfaceNumber = controlIntfId,
                                channel = successfulChannel,
                                status = DeviceStatus.Blocked,
                                message = "Volume written, but the audio driver did not come back — unplug and replug the DAC"
                            )
                        }
                        AppLogger.logTransition("Applied", vid, pid, unit = successfulUnitId, wrote = "${targetVolumeDb}dB", read = "${verifiedReadDb}dB", strategy = "Strategy4", reason = "Read-back verified with driver re-bound")
                        return UnlockResult(
                            success = true,
                            deviceName = deviceName,
                            vendorId = vid,
                            productId = pid,
                            appliedVolumeDb = targetVolumeDb,
                            readVolumeDb = verifiedReadDb,
                            featureUnitId = successfulUnitId,
                            interfaceNumber = controlIntfId,
                            channel = successfulChannel,
                            status = DeviceStatus.Applied,
                            message = "Set $targetVolumeDb dB · read back ${verifiedReadDb ?: targetVolumeDb} dB"
                        )
                    }
                }

                AppLogger.logTransition("Failed", vid, pid, reason = "Loud unlock strategies failed or read-back mismatch")
                return UnlockResult(
                    success = false,
                    deviceName = deviceName,
                    vendorId = vid,
                    productId = pid,
                    appliedVolumeDb = targetVolumeDb,
                    readVolumeDb = null,
                    featureUnitId = unitsWithVolume.first().unitId,
                    interfaceNumber = controlIntfId,
                    channel = null,
                    status = DeviceStatus.Failed,
                    message = "This DAC rejected loud claim volume command or read-back failed"
                )
            } else {
                // Unsupported / Stopped / Defer mode requested directly
                return UnlockResult(
                    success = false,
                    deviceName = deviceName,
                    vendorId = vid,
                    productId = pid,
                    appliedVolumeDb = targetVolumeDb,
                    readVolumeDb = null,
                    featureUnitId = null,
                    interfaceNumber = null,
                    channel = null,
                    status = DeviceStatus.Failed,
                    message = "Invalid or deferred write mode requested: $mode"
                )
            }
        } finally {
            try {
                connection.close()
            } catch (e: Exception) {
                AppLogger.w(TAG, "Error closing UsbDeviceConnection: ${e.message}")
            }
        }
    }

    /**
     * A force claim detaches the kernel audio driver from every interface of the
     * DAC. Re-setting the current configuration makes the kernel unbind and re-add
     * those interfaces, which re-runs driver probe — the same effect as
     * USBDEVFS_RESET, but through public API that is not on ART's blocklist.
     */
    private fun rebindKernelDriver(connection: UsbDeviceConnection, device: UsbDevice): Boolean {
        if (device.configurationCount <= 0) return false
        val config = device.getConfiguration(0)
        return try {
            val ok = connection.setConfiguration(config)
            AppLogger.i(TAG, "setConfiguration(id=${config.id}) for driver re-bind: ok=$ok")
            ok
        } catch (e: Exception) {
            AppLogger.e(TAG, "setConfiguration for driver re-bind failed: ${e.message}", e)
            false
        }
    }

    private fun resetUsbDevice(fdInt: Int): Boolean {
        if (NativeBridge.isAvailable) {
            val res = NativeBridge.resetDevice(fdInt)
            AppLogger.i(TAG, "Native ioctl(USBDEVFS_RESET) returned: $res")
            if (res == 0) return true
        }

        if (!HiddenApiBypass.ensure()) {
            AppLogger.e(TAG, "USBDEVFS_RESET skipped: hidden API exemption unavailable (${HiddenApiBypass.lastError})")
            return false
        }
        return try {
            val fdObj = java.io.FileDescriptor()
            val descField = java.io.FileDescriptor::class.java.getDeclaredField("descriptor")
            descField.isAccessible = true
            descField.setInt(fdObj, fdInt)

            val osClass = Class.forName("android.system.Os")
            val ioctlMethod = try {
                osClass.getMethod(
                    "ioctlInt",
                    java.io.FileDescriptor::class.java,
                    Int::class.javaPrimitiveType
                )
            } catch (e: NoSuchMethodException) {
                val available = osClass.declaredMethods
                    .filter { it.name == "ioctlInt" }
                    .joinToString { it.parameterTypes.joinToString(",", "(", ")") }
                AppLogger.e(TAG, "ioctlInt(FileDescriptor,int) unavailable; Os has: $available")
                throw e
            }
            val res = ioctlMethod.invoke(null, fdObj, USBDEVFS_RESET) as Int
            AppLogger.i(TAG, "USBDEVFS_RESET ($USBDEVFS_RESET) returned: $res")
            res == 0
        } catch (e: Exception) {
            AppLogger.e(TAG, "USBDEVFS_RESET failed: ${e.message}", e)
            false
        }
    }

    fun readChannelVolume(
        connection: UsbDeviceConnection,
        featureUnitId: Int,
        interfaceNumber: Int,
        channel: Int,
        requestType: Int = REQUEST_TYPE_GET_INTERFACE
    ): Int? {
        return try {
            val curBuffer = ByteArray(2)
            val index = (featureUnitId shl 8) or (interfaceNumber and 0xFF)
            val value = (FU_VOLUME_CONTROL shl 8) or (channel and 0xFF)
            val res = connection.controlTransfer(
                requestType,
                REQUEST_CUR,
                value,
                index,
                curBuffer,
                curBuffer.size,
                500
            )
            AppLogger.d(TAG, "GET_CUR 0x%02X unit=%d ch=%d index=0x%04X res=%d".format(requestType, featureUnitId, channel, index, res))
            if (res >= 2) {
                val raw = (curBuffer[0].toInt() and 0xFF) or (curBuffer[1].toInt() shl 8)
                val readShort = raw.toShort().toInt()
                AppLogger.d(TAG, "GET_CUR unit=$featureUnitId ch=$channel read: raw=$raw (${readShort / 256} dB)")
                readShort
            } else {
                null
            }
        } catch (e: Exception) {
            AppLogger.d(TAG, "readChannelVolume ch$channel error: ${e.message}")
            null
        }
    }

    /**
     * F7: Queries volume resolution (GET_RES) for tolerance calculation.
     */
    fun readChannelResolution(
        connection: UsbDeviceConnection,
        featureUnitId: Int,
        interfaceNumber: Int,
        channel: Int,
        requestType: Int = REQUEST_TYPE_GET_INTERFACE
    ): Int? {
        return try {
            val resBuffer = ByteArray(2)
            val index = (featureUnitId shl 8) or (interfaceNumber and 0xFF)
            val value = (FU_VOLUME_CONTROL shl 8) or (channel and 0xFF)
            val res = connection.controlTransfer(
                requestType,
                REQUEST_RES,
                value,
                index,
                resBuffer,
                resBuffer.size,
                500
            )
            if (res >= 2) {
                val raw = (resBuffer[0].toInt() and 0xFF) or (resBuffer[1].toInt() shl 8)
                val step = raw.toShort().toInt()
                if (step > 0) step else null
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Attempts volume write and verification on declared Feature Unit channels.
     * Strategy:
     * 1. Try master channel 0 first if declared.
     * 2. If channel 0 is rejected (res < 0) or read-back fails, fall back to stereo channels 1 & 2.
     * 3. Tolerance = one bResolution step, minimum 256.
     * Returns Triple(success: Boolean, readDb: Int?, writtenChannel: Int).
     */
    private fun dispatchWrite(
        connection: UsbDeviceConnection,
        fu: ParsedFeatureUnit,
        interfaceNumber: Int,
        volumeBytes: ByteArray,
        targetVolumeDb: Int,
        setRequestType: Int,
        getRequestType: Int
    ): Triple<Boolean, Int?, Int> {
        val expectedFixedPoint = (targetVolumeDb * 256).toShort().toInt()
        val index = (fu.unitId shl 8) or (interfaceNumber and 0xFF)

        // Target channels to write:
        // Include master channel 0 if declared.
        // Include individual channels (channels 1 & 2 at minimum for stereo) so that
        // both left and right attenuation registers are explicitly synchronized to the target level.
        val targetChannels = mutableListOf<Int>()
        if (0 in fu.volumeChannels) {
            targetChannels.add(0)
        }
        val individual = fu.volumeChannels.filter { it != 0 }
        if (individual.isNotEmpty()) {
            targetChannels.addAll(individual)
        } else {
            targetChannels.add(1)
            targetChannels.add(2)
        }

        var anyWriteAccepted = false
        var anyReadMismatch = false
        var verifiedCount = 0
        var sampleReadDb: Int? = null
        var primaryChannel: Int? = null

        for (ch in targetChannels.distinct()) {
            val value = (FU_VOLUME_CONTROL shl 8) or (ch and 0xFF)
            val res = connection.controlTransfer(setRequestType, REQUEST_CUR, value, index, volumeBytes, volumeBytes.size, TIMEOUT_MS)
            AppLogger.d(TAG, "SET_CUR 0x%02X unit=%d ch=%d index=0x%04X res=%d".format(setRequestType, fu.unitId, ch, index, res))

            if (res >= 0) {
                anyWriteAccepted = true
                if (primaryChannel == null) primaryChannel = ch

                val resolution = readChannelResolution(connection, fu.unitId, interfaceNumber, ch, getRequestType)
                val tolerance = maxOf(resolution ?: DEFAULT_TOLERANCE_FIXED_POINT, DEFAULT_TOLERANCE_FIXED_POINT)

                val readRaw = readChannelVolume(connection, fu.unitId, interfaceNumber, ch, getRequestType)
                if (readRaw != null) {
                    if (abs(readRaw - expectedFixedPoint) <= tolerance) {
                        AppLogger.i(TAG, "Channel $ch verified on unit=${fu.unitId} (readRaw=$readRaw)")
                        verifiedCount++
                        if (sampleReadDb == null) sampleReadDb = fixedPointToDbRounded(readRaw)
                    } else {
                        AppLogger.w(TAG, "Channel $ch read-back mismatch on unit=${fu.unitId}: readRaw=$readRaw, expected=$expectedFixedPoint")
                        anyReadMismatch = true
                    }
                } else if (ch in fu.volumeChannels) {
                    AppLogger.w(TAG, "Declared channel $ch read-back returned null on unit=${fu.unitId}")
                    anyReadMismatch = true
                }
            } else {
                AppLogger.d(TAG, "Channel $ch SET_CUR rejected (res=$res) on unit=${fu.unitId}")
                if (ch in fu.volumeChannels) {
                    anyReadMismatch = true
                }
            }
        }

        val success = anyWriteAccepted && verifiedCount > 0 && !anyReadMismatch
        return Triple(success, sampleReadDb, primaryChannel ?: (targetChannels.firstOrNull() ?: 1))
    }
}
