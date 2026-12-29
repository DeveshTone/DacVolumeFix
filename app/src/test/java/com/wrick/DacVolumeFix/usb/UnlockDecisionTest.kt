package com.wrick.DacVolumeFix.usb

import com.wrick.DacVolumeFix.data.DeviceStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class UnlockDecisionTest {

    // Audio states
    private val idleAudio = AudioState(isInCall = false, isAlarmActive = false, mediaActive = false)
    private val mediaAudio = AudioState(isInCall = false, isAlarmActive = false, mediaActive = true)
    private val callAudio = AudioState(isInCall = true, isAlarmActive = false, mediaActive = false)
    private val alarmAudio = AudioState(isInCall = false, isAlarmActive = true, mediaActive = false)

    // Row 1: no volume unit -> Unsupported
    @Test
    fun testRow1_noVolumeUnit_returnsUnsupported() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = false,
            audioState = idleAudio
        )
        assertEquals(WriteMode.Unsupported, mode)
    }

    // Row 2: no USB permission -> NeedPermission
    @Test
    fun testRow2_noUsbPermission_returnsNeedPermission() {
        val mode = decide(
            hasPermission = false,
            hasVolumeFeatureUnit = true,
            audioState = idleAudio
        )
        assertEquals(WriteMode.NeedPermission, mode)
    }

    // Row 3: in call or alarm -> Defer
    @Test
    fun testRow3_inCallOrAlarm_returnsDefer() {
        val modeCall = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            audioState = callAudio
        )
        assertEquals(WriteMode.Defer, modeCall)

        val modeAlarm = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            audioState = alarmAudio
        )
        assertEquals(WriteMode.Defer, modeAlarm)
    }

    // Row 4: media active, quiet write supported (or not yet failed) -> ApplyQuiet
    @Test
    fun testRow4_mediaActive_quietWriteSupported_returnsApplyQuiet() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            quietWriteResult = null,
            audioState = mediaAudio
        )
        assertEquals(WriteMode.ApplyQuiet, mode)
    }

    // Row 5: media active, quiet write unsupported (quiet failed) -> Defer
    @Test
    fun testRow5_mediaActive_quietWriteUnsupported_returnsDefer() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            quietWriteResult = false,
            audioState = mediaAudio
        )
        assertEquals(WriteMode.Defer, mode)
    }

    // Row 6: idle, quiet write supported (or not yet tried) -> ApplyQuiet
    @Test
    fun testRow6_idle_quietWriteSupported_returnsApplyQuiet() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            quietWriteResult = null,
            audioState = idleAudio
        )
        assertEquals(WriteMode.ApplyQuiet, mode)
    }

    // Row 7: idle, quiet write unsupported (quiet failed) -> ApplyLoud
    @Test
    fun testRow7_idle_quietWriteUnsupported_returnsApplyLoud() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            quietWriteResult = false,
            audioState = idleAudio
        )
        assertEquals(WriteMode.ApplyLoud, mode)
    }

    // Row 8: idle, last loud write failed (fatal) -> Stop
    @Test
    fun testRow8_idle_lastLoudWriteFailed_returnsStop() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            quietWriteResult = false,
            audioState = idleAudio,
            isFatalError = true
        )
        assertEquals(WriteMode.Stop, mode)
    }

    // Additional coverage: quiet write verified -> DoneAlready
    @Test
    fun testDoneAlready_whenQuietWriteSucceeded() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            deviceStatus = DeviceStatus.Applied,
            quietWriteResult = true,
            audioState = idleAudio
        )
        assertEquals(WriteMode.DoneAlready, mode)
    }

    @Test
    fun testDoneAlready_whenStatusAppliedAndQuietNotRetried() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            deviceStatus = DeviceStatus.Applied,
            quietWriteResult = null,
            audioState = idleAudio
        )
        assertEquals(WriteMode.DoneAlready, mode)
    }

    @Test
    fun testPrecedence_fatalErrorBeatsIdleAndQuiet() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            quietWriteResult = true,
            audioState = idleAudio,
            isFatalError = true
        )
        assertEquals(WriteMode.Stop, mode)
    }
}
