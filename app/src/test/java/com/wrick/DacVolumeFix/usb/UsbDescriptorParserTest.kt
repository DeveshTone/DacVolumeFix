package com.wrick.DacVolumeFix.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbDescriptorParserTest {

    @Test
    fun testAppleLikeFeatureUnit_parsesMasterAndTwoChannels() {
        // Synthetic Apple-like AudioControl descriptor:
        // 1. Interface descriptor (9 bytes): Audio Control (Class 1, Subclass 1)
        // 2. CS_INTERFACE Feature Unit descriptor (10 bytes):
        //    bLength = 10
        //    bDescriptorType = 0x24 (CS_INTERFACE)
        //    bDescriptorSubtype = 0x06 (FEATURE_UNIT)
        //    bUnitID = 0x02
        //    bSourceID = 0x01
        //    bControlSize = 0x01
        //    bmaControls[0] = 0x02 (Master channel has volume control bit 1 set)
        //    bmaControls[1] = 0x02 (Channel 1 has volume control bit 1 set)
        //    bmaControls[2] = 0x02 (Channel 2 has volume control bit 1 set)
        //    iFeature = 0x00
        val syntheticDescriptors = byteArrayOf(
            // Interface Descriptor (Standard AC)
            0x09.toByte(), 0x04.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x01.toByte(), 0x01.toByte(), 0x00.toByte(), 0x00.toByte(),

            // CS_INTERFACE Feature Unit Descriptor
            0x0A.toByte(), // bLength = 10
            0x24.toByte(), // bDescriptorType = CS_INTERFACE
            0x06.toByte(), // bDescriptorSubtype = FEATURE_UNIT
            0x02.toByte(), // bUnitID = 2
            0x01.toByte(), // bSourceID = 1
            0x01.toByte(), // bControlSize = 1 byte
            0x02.toByte(), // bmaControls[0] = Master Volume
            0x02.toByte(), // bmaControls[1] = Channel 1 Volume
            0x02.toByte(), // bmaControls[2] = Channel 2 Volume
            0x00.toByte()  // iFeature
        )

        val units = UsbDescriptorParser.findAudioFeatureUnits(syntheticDescriptors)
        assertEquals(1, units.size)

        val fu = units[0]
        assertEquals(2, fu.unitId)
        assertEquals(0, fu.interfaceNumber)
        assertEquals(false, fu.isUac2)

        // Assert 3 declared entries: master (0), ch1 (1), ch2 (2)
        assertEquals(3, fu.volumeChannels.size)
        assertTrue(fu.volumeChannels.contains(0))
        assertTrue(fu.volumeChannels.contains(1))
        assertTrue(fu.volumeChannels.contains(2))
    }

    @Test
    fun testUac2FeatureUnit_parsesDeclaredVolumeChannels_realLayout() {
        // F5: Real UAC2 Feature Unit Descriptor layout:
        // 5 header bytes (bLength, bDescriptorType 0x24, bDescriptorSubtype 0x06, bUnitID, bSourceID)
        // followed by N * 4 bytes bmaControls (no bControlSize header field!)
        // followed by 1 byte iFeature.
        // For 2 channels (Master ch0 + Ch1): length = 5 + (2 * 4) + 1 = 14 bytes (0x0E).
        val syntheticUac2Descriptors = byteArrayOf(
            // Interface Descriptor: Class 1, Subclass 1, Protocol 0x20 (UAC2)
            0x09.toByte(), 0x04.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x01.toByte(), 0x01.toByte(), 0x20.toByte(), 0x00.toByte(),

            // CS_INTERFACE Feature Unit Descriptor (UAC2)
            0x0E.toByte(), // bLength = 14
            0x24.toByte(), // bDescriptorType = CS_INTERFACE
            0x06.toByte(), // bDescriptorSubtype = FEATURE_UNIT
            0x05.toByte(), // bUnitID = 5
            0x01.toByte(), // bSourceID = 1
            // bmaControls[0] (Master): 4 bytes, volume bits 3..2 (0x0C = RW) + mute (0x03) = 0x0F
            0x0F.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            // bmaControls[1] (Ch 1): 4 bytes, mute only (0x03), no volume control
            0x03.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            // iFeature (1 byte at end)
            0x00.toByte()
        )

        val units = UsbDescriptorParser.findAudioFeatureUnits(syntheticUac2Descriptors)
        assertEquals(1, units.size)
        val fu = units[0]
        assertEquals(5, fu.unitId)
        assertEquals(true, fu.isUac2)
        assertEquals(listOf(0), fu.volumeChannels)
    }

    @Test
    fun testUac1FeatureUnit_withControlSizeTwo() {
        // F5: UAC1 Feature Unit Descriptor with bControlSize = 2:
        // 6 header bytes (bLength, bDescriptorType 0x24, bDescriptorSubtype 0x06, bUnitID, bSourceID, bControlSize=2)
        // followed by N * 2 bytes bmaControls
        // followed by 1 byte iFeature.
        // For 3 channels (Master ch0, Ch1, Ch2): length = 6 + (3 * 2) + 1 = 13 bytes (0x0D).
        val syntheticUac1Size2Descriptors = byteArrayOf(
            // Interface Descriptor: Class 1, Subclass 1, Protocol 0x00 (UAC1)
            0x09.toByte(), 0x04.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x01.toByte(), 0x01.toByte(), 0x00.toByte(), 0x00.toByte(),

            // CS_INTERFACE Feature Unit Descriptor
            0x0D.toByte(), // bLength = 13
            0x24.toByte(), // bDescriptorType = CS_INTERFACE
            0x06.toByte(), // bDescriptorSubtype = FEATURE_UNIT
            0x03.toByte(), // bUnitID = 3
            0x01.toByte(), // bSourceID = 1
            0x02.toByte(), // bControlSize = 2 bytes
            // bmaControls[0] (Master): 2 bytes, volume bit (0x02) set
            0x02.toByte(), 0x00.toByte(),
            // bmaControls[1] (Ch 1): 2 bytes, volume bit (0x02) set
            0x02.toByte(), 0x00.toByte(),
            // bmaControls[2] (Ch 2): 2 bytes, no volume control
            0x01.toByte(), 0x00.toByte(),
            // iFeature (1 byte at end)
            0x00.toByte()
        )

        val units = UsbDescriptorParser.findAudioFeatureUnits(syntheticUac1Size2Descriptors)
        assertEquals(1, units.size)
        val fu = units[0]
        assertEquals(3, fu.unitId)
        assertEquals(false, fu.isUac2)
        assertEquals(listOf(0, 1), fu.volumeChannels)
    }

    @Test
    fun testUac2FeatureUnit_muteOnlyNotTreatedAsVolume() {
        val syntheticUac2MuteOnly = byteArrayOf(
            0x09.toByte(), 0x04.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x01.toByte(), 0x01.toByte(), 0x20.toByte(), 0x00.toByte(),
            0x0E.toByte(), 0x24.toByte(), 0x06.toByte(), 0x02.toByte(), 0x01.toByte(),
            0x02.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), // Mute-only (bits 1..0)
            0x03.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), // Mute RW only
            0x00.toByte()
        )
        val units = UsbDescriptorParser.findAudioFeatureUnits(syntheticUac2MuteOnly)
        assertEquals(1, units.size)
        assertTrue(units[0].volumeChannels.isEmpty())
    }

    @Test
    fun testUac2FeatureUnit_readOnlyVolumeIgnored() {
        val syntheticUac2ReadOnly = byteArrayOf(
            0x09.toByte(), 0x04.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x01.toByte(), 0x01.toByte(), 0x20.toByte(), 0x00.toByte(),
            0x0E.toByte(), 0x24.toByte(), 0x06.toByte(), 0x02.toByte(), 0x01.toByte(),
            0x04.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), // Volume RO (0b01 << 2)
            0x0C.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), // Volume RW (0b11 << 2)
            0x00.toByte()
        )
        val units = UsbDescriptorParser.findAudioFeatureUnits(syntheticUac2ReadOnly)
        assertEquals(1, units.size)
        assertEquals(listOf(1), units[0].volumeChannels)
    }

    @Test
    fun testMalformedAndNullDescriptors_handledSafely() {
        assertTrue(UsbDescriptorParser.findAudioFeatureUnits(null).isEmpty())
        assertTrue(UsbDescriptorParser.findAudioFeatureUnits(byteArrayOf()).isEmpty())
        // Zero length guard (must not infinite loop)
        assertTrue(UsbDescriptorParser.findAudioFeatureUnits(byteArrayOf(0x00, 0x04, 0x00)).isEmpty())
        // Truncated length
        assertTrue(UsbDescriptorParser.findAudioFeatureUnits(byteArrayOf(0x20, 0x04, 0x00)).isEmpty())
    }

    @Test
    fun testUac1ControlSizeZero_yieldsNoVolumeChannels() {
        val uac1SizeZero = byteArrayOf(
            0x09.toByte(), 0x04.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x01.toByte(), 0x01.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x08.toByte(), 0x24.toByte(), 0x06.toByte(), 0x02.toByte(), 0x01.toByte(),
            0x00.toByte(), // bControlSize = 0
            0x02.toByte(), // non-control trailing byte must not be read as control
            0x00.toByte()
        )
        val units = UsbDescriptorParser.findAudioFeatureUnits(uac1SizeZero)
        assertEquals(1, units.size)
        assertTrue(units[0].volumeChannels.isEmpty())
        assertEquals(false, UsbDescriptorParser.hasVolumeFeatureUnits(uac1SizeZero))
    }

    @Test
    fun testUac3Interface_notMisparsedAsUac1() {
        val uac3 = byteArrayOf(
            0x09.toByte(), 0x04.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x01.toByte(), 0x01.toByte(), 0x30.toByte(), 0x00.toByte(),
            0x0A.toByte(), 0x24.toByte(), 0x06.toByte(), 0x02.toByte(), 0x01.toByte(),
            0x01.toByte(), 0x02.toByte(), 0x02.toByte(), 0x02.toByte(), 0x00.toByte()
        )
        assertTrue(UsbDescriptorParser.findAudioFeatureUnits(uac3).isEmpty())
    }
}
