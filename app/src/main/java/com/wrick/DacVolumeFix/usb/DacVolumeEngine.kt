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

    private const val REQUEST_TYPE_SET_INTERFACE = 0x21
    private const val REQUEST_TYPE_SET_DEVICE = 0x20

    private const val REQUEST_TYPE_GET_INTERFACE = 0xA1
    private const val REQUEST_TYPE_GET_DEVICE = 0xA0

    private const val REQUEST_CUR = 0x01
    private const val REQUEST_UAC2_RANGE = 0x02
    private const val REQUEST_UAC1_RES = 0x04
    private const val FU_VOLUME_CONTROL = 0x02

    private const val TIMEOUT_MS = 1500
    private const val DEFAULT_TOLERANCE_FIXED_POINT = 256 // 1.0 dB = 256 in 8.8 fixed-point

    private const val USBDEVFS_RESET = 21780

    fun dbToUacVolumeBytes(volumeDb: Int): ByteArray {
        val clampedDb = volumeDb.coerceIn(-80, 0)
        val fixedPointValue = (clampedDb * 256).toShort()
        val lowByte = (fixedPointValue.toInt() and 0xFF).toByte()
        val highByte = ((fixedPointValue.toInt() shr 8) and 0xFF).toByte()
        return byteArrayOf(lowByte, highByte)
    }

    /** Symmetric rounding to nearest dB (-128 -> -1 dB, -255 -> -1 dB, 0 -> 0 dB). */
    fun fixedPointToDbRounded(fixedPoint: Int): Int {
        if (fixedPoint == 0) return 0
        val sign = if (fixedPoint > 0) 1 else -1
        return sign * ((abs(fixedPoint) + 128) / 256)
    }

    /** Finds a connected USB device exposing an AudioControl interface (Class 1, Subclass 1). */
    fun findAudioDevice(usbManager: UsbManager): UsbDevice? {
        for (device in usbManager.deviceList.values) {
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO &&
                    intf.interfaceSubclass == 0x01
                ) {
                    return device
                }
            }
        }
        return null
    }

    private fun findInterfaceById(device: UsbDevice, interfaceId: Int): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.id == interfaceId && intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                return intf
            }
        }
        return null
    }

    fun unlockDac(
        usbManager: UsbManager,
        device: UsbDevice,
        targetVolumeDb: Int = 0,
        mode: WriteMode = WriteMode.ApplyQuiet
    ): UnlockResult {
        val clampedTargetDb = targetVolumeDb.coerceIn(-80, 0)
        val deviceName = device.productName?.takeIf { it.isNotBlank() } ?: device.deviceName
        val vid = device.vendorId
        val pid = device.productId

        AppLogger.i(TAG, "Starting descriptor-driven DAC unlock ($mode) for $deviceName [VID: 0x${vid.toString(16)}, PID: 0x${pid.toString(16)}] to $clampedTargetDb dB")

        if (!usbManager.hasPermission(device)) {
            AppLogger.w(TAG, "USB permission not granted for $deviceName")
            AppLogger.logTransition("NoPermission", vid, pid, reason = "Permission check failed in unlockDac")
            return UnlockResult(
                success = false,
                deviceName = deviceName,
                vendorId = vid,
                productId = pid,
                appliedVolumeDb = clampedTargetDb,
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
                appliedVolumeDb = clampedTargetDb,
                readVolumeDb = null,
                featureUnitId = null,
                interfaceNumber = null,
                channel = null,
                status = DeviceStatus.Blocked,
                message = "Could not open USB connection. Close other USB audio apps and retry."
            )
        }

        val volumeBytes = dbToUacVolumeBytes(clampedTargetDb)

        try {
            var defaultControlIntf: UsbInterface? = null
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO &&
                    intf.interfaceSubclass == 0x01
                ) {
                    defaultControlIntf = intf
                    break
                }
            }

            if (defaultControlIntf == null) {
                AppLogger.w(TAG, "No USB AudioControl interface (Class 1, Subclass 1) found on $deviceName")
                AppLogger.logTransition("Unsupported", vid, pid, reason = "No AudioControl interface found")
                return UnlockResult(
                    success = false,
                    deviceName = deviceName,
                    vendorId = vid,
                    productId = pid,
                    appliedVolumeDb = clampedTargetDb,
                    readVolumeDb = null,
                    featureUnitId = null,
                    interfaceNumber = null,
                    channel = null,
                    status = DeviceStatus.Unsupported,
                    message = "This DAC has no hardware volume control"
                )
            }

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
                    appliedVolumeDb = clampedTargetDb,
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
                AppLogger.w(TAG, "Feature Unit found but lacks writable hardware volume controls")
                AppLogger.logTransition("Unsupported", vid, pid, reason = "Feature Unit lacks writable volume bit")
                return UnlockResult(
                    success = false,
                    deviceName = deviceName,
                    vendorId = vid,
                    productId = pid,
                    appliedVolumeDb = clampedTargetDb,
                    readVolumeDb = null,
                    featureUnitId = parsedFeatureUnits.first().unitId,
                    interfaceNumber = parsedFeatureUnits.first().interfaceNumber,
                    channel = null,
                    status = DeviceStatus.Unsupported,
                    message = "This DAC has a feature unit, but lacks hardware volume controls"
                )
            }

            if (mode == WriteMode.ApplyQuiet) {
                AppLogger.i(TAG, "--- Strategy 1: Attempting 0x21 without claiming interface ---")
                for (fu in unitsWithVolume) {
                    val (success, readDb, writtenChannel) = dispatchWrite(
                        connection, fu, fu.interfaceNumber, volumeBytes, clampedTargetDb,
                        REQUEST_TYPE_SET_INTERFACE, REQUEST_TYPE_GET_INTERFACE
                    )
                    if (success) {
                        AppLogger.i(TAG, "[STRATEGY 1 SUCCESS] Verified on Unit ${fu.unitId} ch$writtenChannel (Read-back: ${readDb}dB)")
                        AppLogger.logTransition("Applied", vid, pid, unit = fu.unitId, ch = writtenChannel, wrote = "${clampedTargetDb}dB", read = "${readDb}dB", strategy = "Strategy1", reason = "Read-back verified")
                        return UnlockResult(
                            success = true,
                            deviceName = deviceName,
                            vendorId = vid,
                            productId = pid,
                            appliedVolumeDb = clampedTargetDb,
                            readVolumeDb = readDb,
                            featureUnitId = fu.unitId,
                            interfaceNumber = fu.interfaceNumber,
                            channel = writtenChannel,
                            status = DeviceStatus.Applied,
                            message = "Set $clampedTargetDb dB · read back ${readDb ?: clampedTargetDb} dB"
                        )
                    }
                }

                AppLogger.i(TAG, "--- Strategy 2: Attempting 0x20 without claim ---")
                for (fu in unitsWithVolume) {
                    val (success, readDb, writtenChannel) = dispatchWrite(
                        connection, fu, fu.interfaceNumber, volumeBytes, clampedTargetDb,
                        REQUEST_TYPE_SET_DEVICE, REQUEST_TYPE_GET_DEVICE
                    )
                    if (success) {
                        AppLogger.i(TAG, "[STRATEGY 2 SUCCESS] Verified on Unit ${fu.unitId} ch$writtenChannel (Read-back: ${readDb}dB)")
                        AppLogger.logTransition("Applied", vid, pid, unit = fu.unitId, ch = writtenChannel, wrote = "${clampedTargetDb}dB", read = "${readDb}dB", strategy = "Strategy2", reason = "Read-back verified")
                        return UnlockResult(
                            success = true,
                            deviceName = deviceName,
                            vendorId = vid,
                            productId = pid,
                            appliedVolumeDb = clampedTargetDb,
                            readVolumeDb = readDb,
                            featureUnitId = fu.unitId,
                            interfaceNumber = fu.interfaceNumber,
                            channel = writtenChannel,
                            status = DeviceStatus.Applied,
                            message = "Set $clampedTargetDb dB · read back ${readDb ?: clampedTargetDb} dB"
                        )
                    }
                }

                AppLogger.logTransition("Blocked", vid, pid, reason = "Quiet write strategies exhausted without claim")
                return UnlockResult(
                    success = false,
                    deviceName = deviceName,
                    vendorId = vid,
                    productId = pid,
                    appliedVolumeDb = clampedTargetDb,
                    readVolumeDb = null,
                    featureUnitId = unitsWithVolume.first().unitId,
                    interfaceNumber = unitsWithVolume.first().interfaceNumber,
                    channel = null,
                    status = DeviceStatus.Blocked,
                    message = "Quiet volume write not supported without interface claim"
                )
            } else if (mode == WriteMode.ApplyLoud) {
                // Strategy 3: Non-destructive claim per target interface
                AppLogger.i(TAG, "--- Strategy 3: Attempting non-force claimInterface(force=false) ---")
                for (fu in unitsWithVolume) {
                    val targetIntf = findInterfaceById(device, fu.interfaceNumber) ?: defaultControlIntf
                    var nonForceClaimed = false
                    try {
                        nonForceClaimed = connection.claimInterface(targetIntf, false)
                    } catch (e: Exception) {
                        AppLogger.w(TAG, "claimInterface(force=false) exception: ${e.message}")
                    }
                    if (nonForceClaimed) {
                        try {
                            val (success, readDb, writtenChannel) = dispatchWrite(
                                connection, fu, fu.interfaceNumber, volumeBytes, clampedTargetDb,
                                REQUEST_TYPE_SET_INTERFACE, REQUEST_TYPE_GET_INTERFACE
                            )
                            if (success) {
                                AppLogger.i(TAG, "[STRATEGY 3 SUCCESS] Verified on Unit ${fu.unitId} ch$writtenChannel with non-force claim")
                                AppLogger.logTransition("Applied", vid, pid, unit = fu.unitId, ch = writtenChannel, wrote = "${clampedTargetDb}dB", read = "${readDb}dB", strategy = "Strategy3", reason = "Read-back verified")
                                return UnlockResult(
                                    success = true,
                                    deviceName = deviceName,
                                    vendorId = vid,
                                    productId = pid,
                                    appliedVolumeDb = clampedTargetDb,
                                    readVolumeDb = readDb,
                                    featureUnitId = fu.unitId,
                                    interfaceNumber = fu.interfaceNumber,
                                    channel = writtenChannel,
                                    status = DeviceStatus.Applied,
                                    message = "Set $clampedTargetDb dB · read back ${readDb ?: clampedTargetDb} dB"
                                )
                            }
                        } finally {
                            try {
                                connection.releaseInterface(targetIntf)
                            } catch (e: Exception) {
                                AppLogger.w(TAG, "releaseInterface error: ${e.message}")
                            }
                        }
                    }
                }

                // Strategy 4: Force claim + SET_CUR + Driver Re-bind
                AppLogger.i(TAG, "--- Strategy 4: Claim + SET_CUR + Driver Re-bind ---")
                val primaryTargetIntf = findInterfaceById(device, unitsWithVolume.first().interfaceNumber) ?: defaultControlIntf
                var forceClaimed = false
                try {
                    forceClaimed = connection.claimInterface(primaryTargetIntf, true)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "claimInterface(force=true) exception: ${e.message}")
                }

                if (forceClaimed) {
                    var anySuccess = false
                    var successfulUnitId = unitsWithVolume.first().unitId
                    var successfulIntfId = unitsWithVolume.first().interfaceNumber
                    var successfulChannel = 0
                    var verifiedReadDb: Int? = null
                    var resetOk = false

                    try {
                        for (fu in unitsWithVolume) {
                            val (success, readDb, writtenChannel) = dispatchWrite(
                                connection, fu, fu.interfaceNumber, volumeBytes, clampedTargetDb,
                                REQUEST_TYPE_SET_INTERFACE, REQUEST_TYPE_GET_INTERFACE
                            )
                            if (success) {
                                anySuccess = true
                                successfulUnitId = fu.unitId
                                successfulIntfId = fu.interfaceNumber
                                successfulChannel = writtenChannel
                                verifiedReadDb = readDb
                                break
                            }
                        }
                    } finally {
                        try {
                            connection.releaseInterface(primaryTargetIntf)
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
                                appliedVolumeDb = clampedTargetDb,
                                readVolumeDb = verifiedReadDb,
                                featureUnitId = successfulUnitId,
                                interfaceNumber = successfulIntfId,
                                channel = successfulChannel,
                                status = DeviceStatus.Blocked,
                                message = "Volume written, but the audio driver did not come back — unplug and replug the DAC"
                            )
                        }
                        AppLogger.logTransition("Applied", vid, pid, unit = successfulUnitId, ch = successfulChannel, wrote = "${clampedTargetDb}dB", read = "${verifiedReadDb}dB", strategy = "Strategy4", reason = "Read-back verified with driver re-bound")
                        return UnlockResult(
                            success = true,
                            deviceName = deviceName,
                            vendorId = vid,
                            productId = pid,
                            appliedVolumeDb = clampedTargetDb,
                            readVolumeDb = verifiedReadDb,
                            featureUnitId = successfulUnitId,
                            interfaceNumber = successfulIntfId,
                            channel = successfulChannel,
                            status = DeviceStatus.Applied,
                            message = "Set $clampedTargetDb dB · read back ${verifiedReadDb ?: clampedTargetDb} dB"
                        )
                    }
                }

                AppLogger.logTransition("Failed", vid, pid, reason = "Loud unlock strategies failed or read-back mismatch")
                return UnlockResult(
                    success = false,
                    deviceName = deviceName,
                    vendorId = vid,
                    productId = pid,
                    appliedVolumeDb = clampedTargetDb,
                    readVolumeDb = null,
                    featureUnitId = unitsWithVolume.first().unitId,
                    interfaceNumber = unitsWithVolume.first().interfaceNumber,
                    channel = null,
                    status = DeviceStatus.Failed,
                    message = "This DAC rejected loud claim volume command or read-back failed"
                )
            } else {
                return UnlockResult(
                    success = false,
                    deviceName = deviceName,
                    vendorId = vid,
                    productId = pid,
                    appliedVolumeDb = clampedTargetDb,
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

    fun rebindKernelDriver(connection: UsbDeviceConnection, device: UsbDevice): Boolean {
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

    fun resetUsbDevice(fdInt: Int): Boolean {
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
            val ioctlMethod = osClass.getMethod(
                "ioctlInt",
                java.io.FileDescriptor::class.java,
                Int::class.javaPrimitiveType
            )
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
                AppLogger.d(TAG, "GET_CUR unit=$featureUnitId ch=$channel read: raw=$raw (${fixedPointToDbRounded(readShort)} dB)")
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
     * Queries volume step resolution:
     * - UAC1: GET_RES (0x04), 2-byte unsigned LE
     * - UAC2: RANGE (0x02), header wNumSubRanges (2B) + wMIN (2B) + wMAX (2B) + wRES (2B)
     */
    fun readChannelResolution(
        connection: UsbDeviceConnection,
        featureUnitId: Int,
        interfaceNumber: Int,
        channel: Int,
        requestType: Int = REQUEST_TYPE_GET_INTERFACE,
        isUac2: Boolean = false
    ): Int? {
        return try {
            val index = (featureUnitId shl 8) or (interfaceNumber and 0xFF)
            val value = (FU_VOLUME_CONTROL shl 8) or (channel and 0xFF)
            if (isUac2) {
                val rangeBuf = ByteArray(8)
                val res = connection.controlTransfer(
                    requestType,
                    REQUEST_UAC2_RANGE,
                    value,
                    index,
                    rangeBuf,
                    rangeBuf.size,
                    500
                )
                if (res >= 8) {
                    val step = (rangeBuf[6].toInt() and 0xFF) or ((rangeBuf[7].toInt() and 0xFF) shl 8)
                    if (step > 0) step else null
                } else {
                    null
                }
            } else {
                val resBuffer = ByteArray(2)
                val res = connection.controlTransfer(
                    requestType,
                    REQUEST_UAC1_RES,
                    value,
                    index,
                    resBuffer,
                    resBuffer.size,
                    500
                )
                if (res >= 2) {
                    val step = (resBuffer[0].toInt() and 0xFF) or ((resBuffer[1].toInt() and 0xFF) shl 8)
                    if (step > 0) step else null
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Writes and verifies volume on declared Feature Unit channels:
     * 1. If master ch 0 is declared: write + verify ch 0. If it passes, also sync ch 1 & 2 best-effort
     *    (ignoring -1 on mono/master-only DACs, but failing if an accepted stereo channel mismatches).
     *    If ch 0 is rejected or fails read-back, fall back to stereo channels 1 & 2.
     * 2. Otherwise: write + verify all declared individual channels (or 1 & 2 if empty).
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

        if (0 in fu.volumeChannels) {
            val ch0Val = (FU_VOLUME_CONTROL shl 8) or 0x00
            val res0 = connection.controlTransfer(setRequestType, REQUEST_CUR, ch0Val, index, volumeBytes, volumeBytes.size, TIMEOUT_MS)
            AppLogger.d(TAG, "SET_CUR 0x%02X unit=%d ch=0 index=0x%04X res=%d".format(setRequestType, fu.unitId, index, res0))

            if (res0 >= 0) {
                val tol0 = maxOf(readChannelResolution(connection, fu.unitId, interfaceNumber, 0, getRequestType, fu.isUac2) ?: DEFAULT_TOLERANCE_FIXED_POINT, DEFAULT_TOLERANCE_FIXED_POINT)
                val read0 = readChannelVolume(connection, fu.unitId, interfaceNumber, 0, getRequestType)
                if (read0 != null && abs(read0 - expectedFixedPoint) <= tol0) {
                    AppLogger.i(TAG, "Channel 0 verified on unit=${fu.unitId} (readRaw=$read0)")

                    // Sync stereo L/R channels (ch 1 & 2) so left/right stay balanced when DAC supports both
                    val extraChannels = fu.volumeChannels.filter { it != 0 }.ifEmpty { listOf(1, 2) }
                    for (ch in extraChannels) {
                        val chVal = (FU_VOLUME_CONTROL shl 8) or (ch and 0xFF)
                        val res = connection.controlTransfer(setRequestType, REQUEST_CUR, chVal, index, volumeBytes, volumeBytes.size, TIMEOUT_MS)
                        AppLogger.d(TAG, "SET_CUR 0x%02X unit=%d ch=%d index=0x%04X res=%d".format(setRequestType, fu.unitId, ch, index, res))
                        if (res >= 0) {
                            val tol = maxOf(readChannelResolution(connection, fu.unitId, interfaceNumber, ch, getRequestType, fu.isUac2) ?: DEFAULT_TOLERANCE_FIXED_POINT, DEFAULT_TOLERANCE_FIXED_POINT)
                            val readCh = readChannelVolume(connection, fu.unitId, interfaceNumber, ch, getRequestType)
                            if (readCh != null && abs(readCh - expectedFixedPoint) > tol) {
                                AppLogger.w(TAG, "Channel $ch read-back mismatch on unit=${fu.unitId}: readRaw=$readCh, expected=$expectedFixedPoint")
                                return Triple(false, null, ch)
                            }
                        } else if (ch in fu.volumeChannels) {
                            AppLogger.w(TAG, "Declared channel $ch rejected on unit=${fu.unitId} (res=$res)")
                            return Triple(false, null, ch)
                        }
                    }
                    return Triple(true, fixedPointToDbRounded(read0), 0)
                }
                AppLogger.d(TAG, "Master ch=0 read-back failed (readRaw=$read0, expected=$expectedFixedPoint); falling back to stereo channels")
            } else {
                AppLogger.d(TAG, "Master ch=0 write rejected (res=$res0); falling back to stereo channels")
            }
        }

        val channelsToWrite = fu.volumeChannels.filter { it != 0 }.ifEmpty { listOf(1, 2) }
        for (ch in channelsToWrite) {
            val chVal = (FU_VOLUME_CONTROL shl 8) or (ch and 0xFF)
            val res = connection.controlTransfer(setRequestType, REQUEST_CUR, chVal, index, volumeBytes, volumeBytes.size, TIMEOUT_MS)
            AppLogger.d(TAG, "SET_CUR 0x%02X unit=%d ch=%d index=0x%04X res=%d".format(setRequestType, fu.unitId, ch, index, res))
            if (res < 0) {
                return Triple(false, null, ch)
            }
        }

        var sampleReadDb: Int? = null
        for (ch in channelsToWrite) {
            val tol = maxOf(readChannelResolution(connection, fu.unitId, interfaceNumber, ch, getRequestType, fu.isUac2) ?: DEFAULT_TOLERANCE_FIXED_POINT, DEFAULT_TOLERANCE_FIXED_POINT)
            val readRaw = readChannelVolume(connection, fu.unitId, interfaceNumber, ch, getRequestType)
            if (readRaw == null || abs(readRaw - expectedFixedPoint) > tol) {
                return Triple(false, null, ch)
            }
            if (sampleReadDb == null) {
                sampleReadDb = fixedPointToDbRounded(readRaw)
            }
        }
        return Triple(true, sampleReadDb, channelsToWrite.first())
    }
}
