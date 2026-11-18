package com.wrick.DacVolumeFix.usb

import com.wrick.DacVolumeFix.data.DeviceStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class UnlockDecisionTest {

    private val idleAudio = AudioState(isInCall = false, isAlarmActive = false)
    private val callAudio = AudioState(isInCall = true, isAlarmActive = false)
    private val alarmAudio = AudioState(isInCall = false, isAlarmActive = true)

    @Test
    fun testNeedPermission_whenPermissionMissing() {
        val mode = decide(
            hasPermission = false,
            hasVolumeFeatureUnit = true,
            audioState = idleAudio
        )
        assertEquals(WriteMode.NeedPermission, mode)
    }

    @Test
    fun testUnsupported_whenNoVolumeFeatureUnit() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = false,
            audioState = idleAudio
        )
        assertEquals(WriteMode.Unsupported, mode)
    }

    @Test
    fun testStop_onFatalError() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            isFatalError = true
        )
        assertEquals(WriteMode.Stop, mode)
    }

    @Test
    fun testApplyQuiet_onInitialAttempt() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            quietWriteResult = null,
            audioState = idleAudio
        )
        assertEquals(WriteMode.ApplyQuiet, mode)
    }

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
    fun testDefer_whenQuietFailedAndInCall() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            quietWriteResult = false,
            audioState = callAudio
        )
        assertEquals(WriteMode.Defer, mode)
    }

    @Test
    fun testDefer_whenQuietFailedAndAlarmActive() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            quietWriteResult = false,
            audioState = alarmAudio
        )
        assertEquals(WriteMode.Defer, mode)
    }

    @Test
    fun testApplyLoud_whenQuietFailedAndIdle() {
        val mode = decide(
            hasPermission = true,
            hasVolumeFeatureUnit = true,
            quietWriteResult = false,
            audioState = idleAudio
        )
        assertEquals(WriteMode.ApplyLoud, mode)
    }
}
