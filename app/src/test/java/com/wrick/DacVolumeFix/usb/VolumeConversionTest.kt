package com.wrick.DacVolumeFix.usb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeConversionTest {

    @Test
    fun zeroDb_producesZeroBytes() {
        val bytes = DacVolumeEngine.dbToUacVolumeBytes(0)
        assertArrayEquals(byteArrayOf(0x00, 0x00), bytes)
    }

    @Test
    fun minus10Db_producesCorrectFixedPointBytes() {
        // -10 dB * 256 = -2560 = 0xF600 (little endian: [0x00, 0xF6])
        val bytes = DacVolumeEngine.dbToUacVolumeBytes(-10)
        assertArrayEquals(byteArrayOf(0x00, 0xF6.toByte()), bytes)
    }

    @Test
    fun minus80Db_producesCorrectFixedPointBytes() {
        // -80 dB * 256 = -20480 = 0xB000 (little endian: [0x00, 0xB0])
        val bytes = DacVolumeEngine.dbToUacVolumeBytes(-80)
        assertArrayEquals(byteArrayOf(0x00, 0xB0.toByte()), bytes)
    }

    @Test
    fun minus90Db_clampsToMinus80Db() {
        val clampedBytes = DacVolumeEngine.dbToUacVolumeBytes(-90)
        val expectedBytes = DacVolumeEngine.dbToUacVolumeBytes(-80)
        assertArrayEquals(expectedBytes, clampedBytes)
    }

    @Test
    fun positive5Db_clampsTo0Db() {
        val clampedBytes = DacVolumeEngine.dbToUacVolumeBytes(5)
        val expectedBytes = DacVolumeEngine.dbToUacVolumeBytes(0)
        assertArrayEquals(expectedBytes, clampedBytes)
    }

    @Test
    fun fixedPointToDbRounded_roundsNearestDb() {
        assertEquals(0, DacVolumeEngine.fixedPointToDbRounded(0))
        assertEquals(-1, DacVolumeEngine.fixedPointToDbRounded(-128))
        assertEquals(-1, DacVolumeEngine.fixedPointToDbRounded(-255))
        assertEquals(-10, DacVolumeEngine.fixedPointToDbRounded(-2560))
        assertEquals(-20, DacVolumeEngine.fixedPointToDbRounded(-5120))
    }

    @Test
    fun extremeValues_clampCleanly() {
        assertArrayEquals(DacVolumeEngine.dbToUacVolumeBytes(-80), DacVolumeEngine.dbToUacVolumeBytes(Int.MIN_VALUE))
        assertArrayEquals(DacVolumeEngine.dbToUacVolumeBytes(0), DacVolumeEngine.dbToUacVolumeBytes(Int.MAX_VALUE))
    }
}
