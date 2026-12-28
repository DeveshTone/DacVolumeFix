package com.wrick.DacVolumeFix.usb

import com.wrick.DacVolumeFix.util.AppLogger

data class ParsedFeatureUnit(
    val unitId: Int,
    val interfaceNumber: Int,
    val isUac2: Boolean,
    val volumeChannels: List<Int>
)

object UsbDescriptorParser {
    private const val TAG = "UsbDescriptorParser"

    private const val DESC_TYPE_INTERFACE = 0x04
    private const val DESC_TYPE_CS_INTERFACE = 0x24

    private const val USB_CLASS_AUDIO = 0x01
    private const val USB_SUBCLASS_AUDIOCONTROL = 0x01

    private const val UAC_SUBTYPE_FEATURE_UNIT = 0x06

    fun hasVolumeFeatureUnits(rawDescriptors: ByteArray?): Boolean {
        return findAudioFeatureUnits(rawDescriptors).any { it.volumeChannels.isNotEmpty() }
    }

    /**
     * Parses the raw USB configuration descriptors to find Audio Control Feature Units
     * and extracts declared volume channels via bmaControls (D-1, F5).
     */
    fun findAudioFeatureUnits(rawDescriptors: ByteArray?): List<ParsedFeatureUnit> {
        val results = mutableListOf<ParsedFeatureUnit>()
        if (rawDescriptors == null || rawDescriptors.isEmpty()) {
            AppLogger.w(TAG, "rawDescriptors is null or empty")
            return results
        }

        var offset = 0
        var currentInterfaceNumber = 0
        var isAudioControlInterface = false
        var isUac2 = false

        while (offset < rawDescriptors.size) {
            val length = rawDescriptors[offset].toInt() and 0xFF
            if (length < 2 || offset + length > rawDescriptors.size) {
                break
            }

            val descType = rawDescriptors[offset + 1].toInt() and 0xFF

            if (descType == DESC_TYPE_INTERFACE && length >= 9) {
                currentInterfaceNumber = rawDescriptors[offset + 2].toInt() and 0xFF
                val intfClass = rawDescriptors[offset + 5].toInt() and 0xFF
                val intfSubClass = rawDescriptors[offset + 6].toInt() and 0xFF
                val intfProtocol = rawDescriptors[offset + 7].toInt() and 0xFF

                isAudioControlInterface = (intfClass == USB_CLASS_AUDIO && intfSubClass == USB_SUBCLASS_AUDIOCONTROL)
                isUac2 = (intfProtocol == 0x20)

                AppLogger.d(TAG, "Found Interface #$currentInterfaceNumber: class=$intfClass, subClass=$intfSubClass, protocol=$intfProtocol (AudioControl=$isAudioControlInterface, UAC2=$isUac2)")
            } else if (descType == DESC_TYPE_CS_INTERFACE && isAudioControlInterface && length >= 7) {
                val subtype = rawDescriptors[offset + 2].toInt() and 0xFF
                if (subtype == UAC_SUBTYPE_FEATURE_UNIT) {
                    val unitId = rawDescriptors[offset + 3].toInt() and 0xFF
                    val volumeChannels = mutableListOf<Int>()

                    if (isUac2) {
                        // F5: UAC2 has no bControlSize in descriptor header.
                        // Controls start at descriptor offset + 5, size 4 bytes each.
                        // numControls = (length - 6) / 4 (5 header bytes + 1 iFeature byte at end)
                        val numControls = (length - 6) / 4
                        for (ch in 0 until numControls) {
                            val controlOffset = offset + 5 + (ch * 4)
                            if (controlOffset + 4 <= offset + length) {
                                val controlByte = rawDescriptors[controlOffset].toInt() and 0xFF
                                // UAC 2.0 spec §4.7.2.8: Bits 3..2 define Volume Control
                                // (0b01 = read-only, 0b11 = read/write -> mask 0x0C).
                                // Bits 1..0 (0x03) are Mute Control, not Volume.
                                if ((controlByte and 0x0C) != 0) {
                                    volumeChannels.add(ch)
                                }
                            }
                        }
                    } else {
                        // F5: UAC1 controls start at descriptor offset + 6.
                        // bControlSize is at offset + 5.
                        // numControls = (length - 7) / maxOf(bControlSize, 1) (6 header bytes + 1 iFeature byte at end)
                        val bControlSize = rawDescriptors[offset + 5].toInt() and 0xFF
                        val effectiveControlSize = maxOf(bControlSize, 1)
                        val numControls = (length - 7) / effectiveControlSize

                        for (ch in 0 until numControls) {
                            val controlOffset = offset + 6 + (ch * effectiveControlSize)
                            if (controlOffset + effectiveControlSize <= offset + length) {
                                val controlByte = rawDescriptors[controlOffset].toInt() and 0xFF
                                // Volume bit = 0x02 (F5)
                                if ((controlByte and 0x02) != 0) {
                                    volumeChannels.add(ch)
                                }
                            }
                        }
                    }

                    val alreadyParsed = results.any { it.unitId == unitId && it.interfaceNumber == currentInterfaceNumber }
                    if (!alreadyParsed) {
                        AppLogger.i(TAG, "Found Feature Unit ID: $unitId on Interface #$currentInterfaceNumber (UAC2=$isUac2, volumeChannels=$volumeChannels)")
                        results.add(
                            ParsedFeatureUnit(
                                unitId = unitId,
                                interfaceNumber = currentInterfaceNumber,
                                isUac2 = isUac2,
                                volumeChannels = volumeChannels
                            )
                        )
                    }
                }
            }

            offset += length
        }

        return results
    }
}
