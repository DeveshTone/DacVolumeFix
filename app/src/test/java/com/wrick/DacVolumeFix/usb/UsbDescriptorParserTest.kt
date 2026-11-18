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
    fun testUac2FeatureUnit_parsesDeclaredVolumeChannels() {
        // UAC2 Feature Unit Descriptor with bControlSize = 4
        // Length: 6 + (2 channels * 4) = 14
        val syntheticUac2Descriptors = byteArrayOf(
            // Interface Descriptor: Class 1, Subclass 1, Protocol 0x20 (UAC2)
            0x09.toByte(), 0x04.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x01.toByte(), 0x01.toByte(), 0x20.toByte(), 0x00.toByte(),

            // CS_INTERFACE Feature Unit Descriptor (UAC2)
            0x0E.toByte(), // bLength = 14
            0x24.toByte(), // CS_INTERFACE
            0x06.toByte(), // FEATURE_UNIT
            0x05.toByte(), // bUnitID = 5
            0x01.toByte(), // bSourceID = 1
            0x04.toByte(), // bControlSize = 4 bytes
            // bmaControls[0] (Master): 4 bytes, volume bit in byte 0
            0x0C.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            // bmaControls[1] (Ch 1): 4 bytes, no volume
            0x01.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte()
        )

        val units = UsbDescriptorParser.findAudioFeatureUnits(syntheticUac2Descriptors)
        assertEquals(1, units.size)
        val fu = units[0]
        assertEquals(5, fu.unitId)
        assertEquals(true, fu.isUac2)
        assertEquals(listOf(0), fu.volumeChannels)
    }
}
