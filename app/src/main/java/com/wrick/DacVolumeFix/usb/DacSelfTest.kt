package com.wrick.DacVolumeFix.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import com.wrick.DacVolumeFix.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class SelfTestStepResult(
    val stepName: String,
    val passed: Boolean,
    val details: String
)

data class SelfTestReport(
    val deviceName: String,
    val vidHex: String,
    val pidHex: String,
    val steps: List<SelfTestStepResult>,
    val passed: Boolean,
    val restoredCleanly: Boolean
)

object DacSelfTest {
    private const val TAG = "DacSelfTest"
    private const val TIMEOUT_MS = 1500
    private const val REQUEST_TYPE_SET_INTF = 0x21
    private const val REQUEST_TYPE_GET_INTF = 0xA1
    private const val REQUEST_TYPE_SET_DEV = 0x20
    private const val REQUEST_TYPE_GET_DEV = 0xA0
    private const val REQUEST_CUR = 0x01
    private const val FU_VOLUME_CONTROL = 0x02

    suspend fun runSelfTest(usbManager: UsbManager, device: UsbDevice): SelfTestReport = withContext(Dispatchers.IO) {
        val steps = mutableListOf<SelfTestStepResult>()
        val devName = device.productName?.takeIf { it.isNotBlank() } ?: "USB Audio DAC"
        val vidHex = String.format("0x%04X", device.vendorId)
        val pidHex = String.format("0x%04X", device.productId)

        AppLogger.i(TAG, "=== STARTING HARDWARE DAC SELF-TEST on $devName ($vidHex:$pidHex) ===")

        if (!usbManager.hasPermission(device)) {
            steps.add(SelfTestStepResult("Check USB Permission", false, "Permission not granted"))
            return@withContext SelfTestReport(devName, vidHex, pidHex, steps, false, false)
        }
        steps.add(SelfTestStepResult("Check USB Permission", true, "Permission verified"))

        val connection: UsbDeviceConnection? = try {
            usbManager.openDevice(device)
        } catch (_: Exception) {
            null
        }

        if (connection == null) {
            steps.add(SelfTestStepResult("Open UsbDeviceConnection", false, "Connection returned null"))
            return@withContext SelfTestReport(devName, vidHex, pidHex, steps, false, false)
        }
        steps.add(SelfTestStepResult("Open UsbDeviceConnection", true, "Connection established"))

        var restoredCleanly = false
        var driverRebound = true

        try {
            val featureUnits = UsbDescriptorParser.findAudioFeatureUnits(connection.rawDescriptors)
            val fu = featureUnits.firstOrNull { it.volumeChannels.isNotEmpty() } ?: featureUnits.firstOrNull()

            if (fu == null) {
                steps.add(SelfTestStepResult("Parse Audio Feature Unit", false, "No Feature Unit found in descriptors"))
                return@withContext SelfTestReport(devName, vidHex, pidHex, steps, false, false)
            }

            var controlIntf: UsbInterface? = null
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO && intf.id == fu.interfaceNumber) {
                    controlIntf = intf
                    break
                }
            }
            if (controlIntf == null) {
                for (i in 0 until device.interfaceCount) {
                    val intf = device.getInterface(i)
                    if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO && intf.interfaceSubclass == 0x01) {
                        controlIntf = intf
                        break
                    }
                }
            }

            if (controlIntf == null) {
                steps.add(SelfTestStepResult("Locate AudioControl Interface", false, "No AudioControl interface found"))
                return@withContext SelfTestReport(devName, vidHex, pidHex, steps, false, false)
            }
            steps.add(SelfTestStepResult("Parse Audio Feature Unit", true, "FU #${fu.unitId} on Intf #${fu.interfaceNumber} (ch=${fu.volumeChannels})"))

            val index = (fu.unitId shl 8) or (fu.interfaceNumber and 0xFF)
            val candidateChannels = if (0 in fu.volumeChannels) {
                listOf(0, 1, 2).distinct()
            } else if (fu.volumeChannels.isNotEmpty()) {
                fu.volumeChannels
            } else {
                listOf(1, 2)
            }

            val preTestValues = mutableMapOf<Int, ByteArray>()
            var activeSetReq = REQUEST_TYPE_SET_INTF
            var activeGetReq = REQUEST_TYPE_GET_INTF
            var claimedForTest = false

            fun readPreTest(getReq: Int) {
                for (ch in candidateChannels) {
                    val buf = ByteArray(2)
                    val value = (FU_VOLUME_CONTROL shl 8) or (ch and 0xFF)
                    val res = connection.controlTransfer(getReq, REQUEST_CUR, value, index, buf, buf.size, TIMEOUT_MS)
                    AppLogger.d(TAG, "Self-test GET_CUR 0x%02X ch$ch index=0x%04X res=$res".format(getReq, index))
                    if (res >= 2) {
                        preTestValues[ch] = buf.copyOf()
                    }
                }
            }

            // Try quiet interface recipient, then quiet device recipient, then force-claim
            readPreTest(REQUEST_TYPE_GET_INTF)
            if (preTestValues.isEmpty()) {
                readPreTest(REQUEST_TYPE_GET_DEV)
                if (preTestValues.isNotEmpty()) {
                    activeSetReq = REQUEST_TYPE_SET_DEV
                    activeGetReq = REQUEST_TYPE_GET_DEV
                }
            }
            if (preTestValues.isEmpty()) {
                claimedForTest = try {
                    connection.claimInterface(controlIntf, true)
                } catch (_: Exception) {
                    false
                }
                if (claimedForTest) {
                    AppLogger.i(TAG, "Self-test claimed AudioControl interface #${controlIntf.id}")
                    readPreTest(REQUEST_TYPE_GET_INTF)
                }
            }

            if (preTestValues.isEmpty()) {
                if (claimedForTest) {
                    try { connection.releaseInterface(controlIntf) } catch (_: Exception) {}
                    DacVolumeEngine.rebindKernelDriver(connection, device) ||
                        DacVolumeEngine.resetUsbDevice(connection.fileDescriptor)
                }
                steps.add(SelfTestStepResult("Read Pre-Test Volume (GET_CUR)", false, "Failed to read initial volume on any channel"))
                return@withContext SelfTestReport(devName, vidHex, pidHex, steps, false, false)
            }
            steps.add(SelfTestStepResult("Read Pre-Test Volume (GET_CUR)", true, "Read ${preTestValues.size} channel(s): ${preTestValues.keys}"))

            val activeChannels = preTestValues.keys.toList()

            try {
                val testTargetDb = -10
                val testBytes = DacVolumeEngine.dbToUacVolumeBytes(testTargetDb)
                var writeSuccess = true
                for (ch in activeChannels) {
                    val value = (FU_VOLUME_CONTROL shl 8) or (ch and 0xFF)
                    val res = connection.controlTransfer(activeSetReq, REQUEST_CUR, value, index, testBytes, testBytes.size, TIMEOUT_MS)
                    AppLogger.i(TAG, "Self-test write ($testTargetDb dB) ch$ch result=$res")
                    if (res < 0) writeSuccess = false
                }
                steps.add(SelfTestStepResult("Write Test Target (-10 dB)", writeSuccess, if (writeSuccess) "Accepted by DAC" else "Rejected"))

                val expectedFixed = (testTargetDb * 256).toShort().toInt()
                var comparePassed = writeSuccess
                for (ch in activeChannels) {
                    val resStep = DacVolumeEngine.readChannelResolution(connection, fu.unitId, fu.interfaceNumber, ch, activeGetReq, fu.isUac2)
                    val tolerance = maxOf(resStep ?: 256, 256)
                    val readRaw = DacVolumeEngine.readChannelVolume(connection, fu.unitId, fu.interfaceNumber, ch, activeGetReq)
                    if (readRaw == null || abs(readRaw - expectedFixed) > tolerance) {
                        comparePassed = false
                    }
                }
                steps.add(SelfTestStepResult("Compare Read-Back (GET_CUR)", comparePassed, if (comparePassed) "Verified within tolerance" else "Read-back mismatch"))
            } finally {
                AppLogger.i(TAG, "--- Restoring original pre-test volume values ---")
                var allRestored = true
                for ((ch, origBytes) in preTestValues) {
                    val value = (FU_VOLUME_CONTROL shl 8) or (ch and 0xFF)
                    val res = connection.controlTransfer(activeSetReq, REQUEST_CUR, value, index, origBytes, origBytes.size, TIMEOUT_MS)
                    if (res < 0) allRestored = false
                }

                for ((ch, origBytes) in preTestValues) {
                    val origFixed = ((origBytes[0].toInt() and 0xFF) or (origBytes[1].toInt() shl 8)).toShort().toInt()
                    val resStep = DacVolumeEngine.readChannelResolution(connection, fu.unitId, fu.interfaceNumber, ch, activeGetReq, fu.isUac2)
                    val tolerance = maxOf(resStep ?: 256, 256)
                    val verifyRaw = DacVolumeEngine.readChannelVolume(connection, fu.unitId, fu.interfaceNumber, ch, activeGetReq)
                    if (verifyRaw == null || abs(verifyRaw - origFixed) > tolerance) {
                        allRestored = false
                    }
                }

                if (claimedForTest) {
                    try { connection.releaseInterface(controlIntf) } catch (_: Exception) {}
                    driverRebound = DacVolumeEngine.rebindKernelDriver(connection, device) ||
                        DacVolumeEngine.resetUsbDevice(connection.fileDescriptor)
                }

                restoredCleanly = allRestored && driverRebound
                steps.add(
                    SelfTestStepResult(
                        "Restore Pre-Test Volume",
                        restoredCleanly,
                        when {
                            !allRestored -> "Warning: Restore verify failed"
                            !driverRebound -> "Volume restored, but driver re-bind failed"
                            else -> "Original volume & driver restored"
                        }
                    )
                )
            }

            val overallPassed = steps.all { it.passed } && restoredCleanly
            AppLogger.i(TAG, "=== DAC SELF-TEST COMPLETED: passed=$overallPassed, restoredCleanly=$restoredCleanly ===")
            SelfTestReport(devName, vidHex, pidHex, steps, overallPassed, restoredCleanly)
        } finally {
            try {
                connection.close()
            } catch (_: Exception) {}
        }
    }
}
