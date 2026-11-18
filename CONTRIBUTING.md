# Contributing & Manual Acceptance Guide

Thank you for contributing to DacVolumeFix!

## Development Requirements
- JDK 17 or 21 (tested with Eclipse Adoptium Temurin 21)
- Android SDK (compileSdk 36, minSdk 28, targetSdk 35)

## Verification Gates
Before submitting a pull request, all automated gates must pass:
```bash
./gradlew test
./gradlew lintDebug
./gradlew assembleDebug
```

---

## Final Manual Acceptance Script

Every release must pass this complete 12-point hardware acceptance verification:

1. **No DAC connected:**  
   Open the Diagnostics screen. Verify the device list reports "No USB devices currently enumerated". Log lines should be cleanly rendered and scrollable.

2. **Attach while idle:**  
   Plug in the DAC while no audio is playing. Verify the notification displays `Set X dB · read back X dB`. Diagnostics log confirms `decide() -> ApplyQuiet` and read-back verification succeeded.

3. **Attach while a song plays:**  
   Start music playback in any app, then plug in the DAC. Confirm audio routes smoothly without audible gaps or stutter. Verify in logs that `decide()` returns `ApplyQuiet` or `Defer`, and NEVER `ApplyLoud` (no disruptive kernel driver resets during active playback).

4. **Start playback after apply (Issue #1 verification):**  
   With the DAC plugged in and volume set, start audio playback. The service's `AudioPlaybackCallback` monitors the route change and performs a read-back after ~1 s. If the DAC reverted its internal register, verify that DacVolumeFix automatically re-applies the target volume quietly.

5. **Attach during a call:**  
   Initiate a voice/VoIP call, then connect the DAC. Verify that `decide()` returns `Defer`, avoiding any reset during communication. When the call ends, verify the volume is applied.

6. **Attach a USB flash drive / non-audio device:**  
   Connect a USB mass-storage drive or keyboard. Verify that DacVolumeFix ignores the device: it is never claimed, never reset, and no notification is posted beyond "Ignored non-audio USB device" in logs.

7. **Revoke `RECORD_AUDIO` permission, attach:**  
   Revoke audio permission in system settings and plug in the DAC. Verify the app displays the permission rationale dialog rather than failing silently.

8. **Revoke USB permission, attach:**  
   Revoke USB host permission for the DAC. Plug the DAC in. Verify the fallback "DAC detected — tap to apply" notification appears, and tapping opens the permission request prompt.

9. **Offline logging verification:**  
   Turn off Wi-Fi and mobile data. Repeat test step 2. Tap "Share log" in Diagnostics. Verify the generated log file is saved and contains the matching state transition lines.

10. **Debug crash capture:**  
    Trigger a debug crash or uncaught exception. Verify `crash.txt` is created in internal storage containing the exception stack trace and the last 50 log lines.

11. **Debug self-test on Apple dongle:**  
    In a debug build, open Diagnostics screen and tap "Run Hardware Self-Test". Confirm all table steps show `✓ PASS`, including:
    - Enumerate and verify AudioControl interface
    - Read initial pre-test volume
    - Write -10 dB test target
    - Read-back compare test target
    - **Restore original pre-test volume**  
    Confirm that the DAC volume after the test exactly matches its pre-test level.

12. **Pure JVM unit tests:**  
    Run `./gradlew test`. Confirm all unit tests pass, verifying the `decide()` truth table for all 7 modes:
    - `ApplyQuiet`
    - `ApplyLoud`
    - `Defer`
    - `DoneAlready`
    - `NeedPermission`
    - `Unsupported`
    - `Stop`
