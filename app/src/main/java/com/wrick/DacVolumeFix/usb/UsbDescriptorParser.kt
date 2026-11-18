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

    /**
     * Parses the raw USB configuration descriptors to find Audio Control Feature Units
     * and extracts declared volume channels via bmaControls (D-1).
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
                    val bControlSize = if (isUac2) 4 else (rawDescriptors[offset + 5].toInt() and 0xFF)
                    val effectiveControlSize = maxOf(bControlSize, 1)

                    // D-1: bmaControls starts at descriptor offset + 6
                    // numControls = (length - 6) / maxOf(bControlSize, 1)
                    val numControls = (length - 6) / effectiveControlSize
                    val volumeChannels = mutableListOf<Int>()

                    for (ch in 0 until numControls) {
                        val controlOffset = offset + 6 + (ch * effectiveControlSize)
                        // D-1: Bounds-check every entry: controlOffset + bControlSize <= offset + length
                        if (controlOffset + effectiveControlSize <= offset + length) {
                            val controlByte = rawDescriptors[controlOffset].toInt() and 0xFF
                            // UAC1: bit 1 (0x02) = volume control
                            // UAC2: bits 2..3 (0x0C) or bit 1 (0x02) = volume control
                            val hasVolume = if (isUac2) {
                                (controlByte and 0x0E) != 0
                            } else {
                                (controlByte and 0x02) != 0
                            }
                            if (hasVolume) {
                                volumeChannels.add(ch)
                            }
                        }
                    }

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

            offset += length
        }

        return results
    }
}
