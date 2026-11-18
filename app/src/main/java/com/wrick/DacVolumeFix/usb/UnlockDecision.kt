package com.wrick.DacVolumeFix.usb

import com.wrick.DacVolumeFix.data.DeviceStatus

enum class WriteMode {
    ApplyQuiet,
    ApplyLoud,
    Defer,
    DoneAlready,
    NeedPermission,
    Unsupported,
    Stop
}

data class AudioState(
    val isInCall: Boolean = false,
    val isAlarmActive: Boolean = false
)

/**
 * Pure decision function governing whether to write now or wait (D-6).
 * No other code may answer "write now or wait".
 */
fun decide(
    hasPermission: Boolean,
    hasVolumeFeatureUnit: Boolean,
    deviceStatus: DeviceStatus = DeviceStatus.Unknown,
    quietWriteResult: Boolean? = null,
    audioState: AudioState = AudioState(),
    isFatalError: Boolean = false
): WriteMode {
    if (!hasPermission) {
        return WriteMode.NeedPermission
    }
    if (!hasVolumeFeatureUnit) {
        return WriteMode.Unsupported
    }
    if (isFatalError) {
        return WriteMode.Stop
    }
    if (deviceStatus == DeviceStatus.Applied && quietWriteResult == true) {
        return WriteMode.DoneAlready
    }

    // Initial attempt: always try quiet write first (no claim)
    if (quietWriteResult == null) {
        return WriteMode.ApplyQuiet
    }

    // Quiet write was accepted and verified
    if (quietWriteResult == true) {
        return WriteMode.DoneAlready
    }

    // Quiet write was refused: check audio state before attempting loud write
    if (audioState.isInCall || audioState.isAlarmActive) {
        return WriteMode.Defer
    }

    // Device is idle: safe to attempt loud write (claim + reset)
    return WriteMode.ApplyLoud
}
