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
    private const val REQUEST_TYPE_SET = 0x21
    private const val REQUEST_TYPE_GET = 0xA1
    private const val REQUEST_CUR = 0x01
    private const val FU_VOLUME_CONTROL = 0x02

    suspend fun runSelfTest(usbManager: UsbManager, device: UsbDevice): SelfTestReport = withContext(Dispatchers.IO) {
        val steps = mutableListOf<SelfTestStepResult>()
        val devName = device.productName ?: "USB Audio DAC"
        val vidHex = String.format("0x%04X", device.vendorId)
        val pidHex = String.format("0x%04X", device.productId)

        AppLogger.i(TAG, "=== STARTING HARDWARE DAC SELF-TEST on $devName ($vidHex:$pidHex) ===")

        if (!usbManager.hasPermission(device)) {
            val step = SelfTestStepResult("Check USB Permission", false, "Permission not granted")
            steps.add(step)
            return@withContext SelfTestReport(devName, vidHex, pidHex, steps, false, false)
        }
        steps.add(SelfTestStepResult("Check USB Permission", true, "Permission verified"))

        val connection: UsbDeviceConnection? = try {
            usbManager.openDevice(device)
        } catch (e: Exception) {
            null
        }

        if (connection == null) {
            steps.add(SelfTestStepResult("Open UsbDeviceConnection", false, "Connection returned null"))
            return@withContext SelfTestReport(devName, vidHex, pidHex, steps, false, false)
        }
        steps.add(SelfTestStepResult("Open UsbDeviceConnection", true, "Connection established"))

        var restoredCleanly = false

        try {
            var controlIntf: UsbInterface? = null
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO && intf.interfaceSubclass == 0x01) {
                    controlIntf = intf
                    break
                }
            }

            if (controlIntf == null) {
                steps.add(SelfTestStepResult("Locate AudioControl Interface", false, "No AudioControl (Class 1, Subclass 1) interface"))
                return@withContext SelfTestReport(devName, vidHex, pidHex, steps, false, false)
            }
            steps.add(SelfTestStepResult("Locate AudioControl Interface", true, "Found AudioControl Intf #${controlIntf.id}"))

            val featureUnits = UsbDescriptorParser.findAudioFeatureUnits(connection.rawDescriptors)
            val fu = featureUnits.firstOrNull { it.volumeChannels.isNotEmpty() } ?: featureUnits.firstOrNull()

            if (fu == null) {
                steps.add(SelfTestStepResult("Parse Audio Feature Unit", false, "No Feature Unit found in descriptors"))
                return@withContext SelfTestReport(devName, vidHex, pidHex, steps, false, false)
            }
            steps.add(SelfTestStepResult("Parse Audio Feature Unit", true, "Found Feature Unit ID ${fu.unitId} (channels: ${fu.volumeChannels})"))

            val index = (fu.unitId shl 8) or (controlIntf.id and 0xFF)
            val candidateChannels = if (0 in fu.volumeChannels) {
                // If master ch 0 is declared, test ch 0 first, but fall back to ch 1 & 2 if ch 0 fails
                listOf(0, 1, 2)
            } else if (fu.volumeChannels.isNotEmpty()) {
                fu.volumeChannels
            } else {
                listOf(1, 2)
            }

            // STEP 2: Read pre-test initial values (try quiet first, then force-claim if kernel blocks unclaimed reads)
            val preTestValues = mutableMapOf<Int, ByteArray>()
            var claimedForTest = false
            fun readPreTestChannels() {
                for (ch in candidateChannels) {
                    val buf = ByteArray(2)
                    val value = (FU_VOLUME_CONTROL shl 8) or (ch and 0xFF)
                    val res = connection.controlTransfer(REQUEST_TYPE_GET, REQUEST_CUR, value, index, buf, buf.size, TIMEOUT_MS)
                    AppLogger.d(TAG, "Self-test GET_CUR ch$ch index=0x%04X res=$res".format(index))
                    if (res >= 2) {
                        preTestValues[ch] = buf.copyOf()
                        val raw = (buf[0].toInt() and 0xFF) or (buf[1].toInt() shl 8)
                        AppLogger.i(TAG, "Pre-test read on ch$ch: raw=$raw (${DacVolumeEngine.fixedPointToDbRounded(raw.toShort().toInt())} dB)")
                    } else {
                        AppLogger.w(TAG, "Pre-test read failed on ch$ch (res=$res)")
                    }
                }
            }

            readPreTestChannels()
            if (preTestValues.isEmpty()) {
                claimedForTest = try {
                    connection.claimInterface(controlIntf, true)
                } catch (_: Exception) {
                    false
                }
                if (claimedForTest) {
                    AppLogger.i(TAG, "Self-test claimed AudioControl interface for hardware verification")
                    readPreTestChannels()
                }
            }

            if (preTestValues.isEmpty()) {
                if (claimedForTest) {
                    try { connection.releaseInterface(controlIntf) } catch (_: Exception) {}
                    if (NativeBridge.isAvailable) NativeBridge.resetDevice(connection.fileDescriptor)
                }
                steps.add(SelfTestStepResult("Read Pre-Test Volume (GET_CUR)", false, "Failed to read initial volume on any channel"))
                return@withContext SelfTestReport(devName, vidHex, pidHex, steps, false, false)
            }
            steps.add(SelfTestStepResult("Read Pre-Test Volume (GET_CUR)", true, "Read initial values for ${preTestValues.size} channel(s) (${preTestValues.keys})"))

            // Select verified active channels
            val activeChannels = preTestValues.keys.toList()

            // Try-finally block ensures RESTORE always runs on both success and failure paths!
            try {
                // STEP 3: Write test volume (-10 dB = 0xF600 LE -> [0x00, 0xF6])
                val testTargetDb = -10
                val testBytes = DacVolumeEngine.dbToUacVolumeBytes(testTargetDb)
                var writeSuccess = true
                for (ch in activeChannels) {
                    val value = (FU_VOLUME_CONTROL shl 8) or (ch and 0xFF)
                    val res = connection.controlTransfer(REQUEST_TYPE_SET, REQUEST_CUR, value, index, testBytes, testBytes.size, TIMEOUT_MS)
                    AppLogger.i(TAG, "Self-test write test value ($testTargetDb dB) to ch$ch result=$res")
                    if (res < 0) writeSuccess = false
                }
                steps.add(SelfTestStepResult("Write Test Target (-10 dB SET_CUR)", writeSuccess, if (writeSuccess) "Accepted by DAC" else "Rejected (res < 0)"))

                // STEP 4: Read-back compare
                val expectedFixed = (testTargetDb * 256).toShort().toInt()
                var comparePassed = writeSuccess
                for (ch in activeChannels) {
                    val resStep = DacVolumeEngine.readChannelResolution(connection, fu.unitId, controlIntf.id, ch, REQUEST_TYPE_GET)
                    val tolerance = maxOf(resStep ?: 256, 256)
                    val readRaw = DacVolumeEngine.readChannelVolume(connection, fu.unitId, controlIntf.id, ch, REQUEST_TYPE_GET)
                    AppLogger.i(TAG, "Self-test verify read-back ch$ch: readRaw=$readRaw, expected=$expectedFixed, tol=$tolerance")
                    if (readRaw == null || abs(readRaw - expectedFixed) > tolerance) {
                        comparePassed = false
                    }
                }
                steps.add(SelfTestStepResult("Compare Read-Back (GET_CUR)", comparePassed, if (comparePassed) "Verified within resolution tolerance" else "Read-back mismatch"))

            } finally {
                // STEP 5: RESTORE original values - GUARANTEED to execute on both success and failure
                AppLogger.i(TAG, "--- Restoring original pre-test volume values ---")
                var allRestored = true
                for ((ch, origBytes) in preTestValues) {
                    val value = (FU_VOLUME_CONTROL shl 8) or (ch and 0xFF)
                    val res = connection.controlTransfer(REQUEST_TYPE_SET, REQUEST_CUR, value, index, origBytes, origBytes.size, TIMEOUT_MS)
                    AppLogger.i(TAG, "Restore write on ch$ch result=$res")
                    if (res < 0) allRestored = false
                }

                // Confirm restoration
                for ((ch, origBytes) in preTestValues) {
                    val origFixed = ((origBytes[0].toInt() and 0xFF) or (origBytes[1].toInt() shl 8)).toShort().toInt()
                    val resStep = DacVolumeEngine.readChannelResolution(connection, fu.unitId, controlIntf.id, ch, REQUEST_TYPE_GET)
                    val tolerance = maxOf(resStep ?: 256, 256)
                    val verifyRaw = DacVolumeEngine.readChannelVolume(connection, fu.unitId, controlIntf.id, ch, REQUEST_TYPE_GET)
                    AppLogger.i(TAG, "Restore verification on ch$ch: verifyRaw=$verifyRaw, expected=$origFixed")
                    if (verifyRaw == null || abs(verifyRaw - origFixed) > tolerance) {
                        allRestored = false
                    }
                }

                if (claimedForTest) {
                    try { connection.releaseInterface(controlIntf) } catch (_: Exception) {}
                    if (NativeBridge.isAvailable) {
                        val resetRes = NativeBridge.resetDevice(connection.fileDescriptor)
                        AppLogger.i(TAG, "Self-test kernel driver re-bind reset returned: $resetRes")
                    }
                }

                restoredCleanly = allRestored
                steps.add(SelfTestStepResult("Restore Pre-Test Volume", restoredCleanly, if (restoredCleanly) "Original DAC volume successfully restored" else "Warning: Restore verify failed"))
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
