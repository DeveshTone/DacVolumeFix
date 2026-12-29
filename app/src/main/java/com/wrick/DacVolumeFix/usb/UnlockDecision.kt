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
    val isAlarmActive: Boolean = false,
    val mediaActive: Boolean = false
)

/**
 * Pure decision function governing whether to write now or wait.
 * Priority ladder:
 * 1. no permission -> NeedPermission
 * 2. no volume unit -> Unsupported
 * 3. in call or alarm -> Defer
 * 4. fatal error -> Stop
 * 5. already verified (quietWriteResult == true, or Applied before a quiet attempt) -> DoneAlready
 * 6. media active and quiet not yet failed -> ApplyQuiet
 * 7. media active and quiet failed -> Defer
 * 8. idle and quiet failed -> ApplyLoud
 * Default: ApplyQuiet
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
    if (audioState.isInCall || audioState.isAlarmActive) {
        return WriteMode.Defer
    }
    if (isFatalError) {
        return WriteMode.Stop
    }
    if (quietWriteResult == true || (deviceStatus == DeviceStatus.Applied && quietWriteResult == null)) {
        return WriteMode.DoneAlready
    }
    if (audioState.mediaActive) {
        return if (quietWriteResult != false) {
            WriteMode.ApplyQuiet
        } else {
            WriteMode.Defer
        }
    }
    // Idle (mediaActive == false)
    return if (quietWriteResult != false) {
        WriteMode.ApplyQuiet
    } else {
        WriteMode.ApplyLoud
    }
}
