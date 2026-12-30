# Changelog

All notable changes to **DacVolumeFix** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [1.0.2] - 2026-12-30

### Stability, Android 14–17 & Background Lifecycle
- **No Persistent Background Service or Stuck Notification:** `UsbUnlockService` now stops immediately after unlocking (unless the user opts into **Playback Drift Guard**, which is off by default), and result notifications are swipeable and auto-dismiss after 5 seconds.
- **No More Non-Audio Wakeups or Freezes:** Narrowed `device_filter.xml` to USB Audio Class (`class="1"`), removed blocking `openDevice()` USB I/O from `UsbTrampolineActivity`, `DacTileService`, and `ApplyReceiver` (moved to `Dispatchers.IO`), and added `try/catch` + `singleTop` launch handling.
- **Eliminated `USBDEVFS_RESET` Re-Enumeration Loops:** Added a 6-second self-reset cooldown across `UsbUnlockService`, `UsbTrampolineActivity`, and `MainActivity`, plus proper detach cleanup when the app is closed.
- **FGS Crash Fix:** Guaranteed `startForeground()` before `stopSelf()` and switched `setDriftGuard(false)` to `stopService()`.

### USB Core, Diagnostics & UI Polish
- **UAC1/UAC2/UAC3 Correctness:** Required writable UAC2 volume bits (`0x0C`), added UAC2 `RANGE` (`0x02`) resolution support, skipped UAC3 (`0x30`) in legacy parsing, honored `fu.interfaceNumber`, and filtered `findAudioDevice()` to AudioControl (`subclass == 0x01`).
- **Diagnostics & Accessibility:** Added vertical log scrolling, `try/finally` around self-test, lock-free `AppLogger` crash handling + `logs/` backup exclusion, `try/catch` on external browser links, and merged `Role.Switch` TalkBack semantics.

---

## [1.0.1] - 2026-12-28

### Native Driver Re-bind & Stereo Balance
- **Native `USBDEVFS_RESET` Shim (`libdac_reset.so`):** Added minimal CMake/NDK `ioctl(fd, USBDEVFS_RESET, 0)` fallback with `-errno` reporting and 16 KB page alignment so `snd-usb-audio` cleanly re-binds on OEM ROMs (such as Vivo FuntouchOS) that block hidden-API reflection.
- **L/R + Master Channel Sync:** Synchronizes Master (ch 0) alongside Left (ch 1) and Right (ch 2) hardware registers with strict `GET_CUR` read-back verification and rounded dB reporting.
- **UAC2 Descriptor Parser Fix:** Fixed UAC2 `bmaControls` volume bitmask (`0x0C` bits 3..2 instead of Mute bit `0x02`) and deduplicated multi-configuration Feature Units.

### Reliability, Automation & UI/UX
- **Apple HIG-Inspired Redesign:** Clean inset-grouped layout with iOS system light & OLED dark palettes, quick dB preset pills, smooth slider persistence, smart contextual `Apply` button, and non-intrusive permission repair banners.
- **Responsive Across Devices:** Added `safeDrawing` horizontal insets, single-line `Diagnostics` top bar with overflow menu, and flexible key-value rows for compact phones, foldables, and tablets.
- **Service & Background Fixes:** Fixed `handleDeferred()` retry-loop bug, `ApplyReceiver` Android 12+ background FGS fallback notification, `DacSelfTest` interface claim + driver restore, and `MainViewModel` detach status handling.
- **Diagnostics & Build Hygiene:** Moved USB descriptor probing off the main thread, scoped `FileProvider` to `logs/`, wired backup exclusion rules in `AndroidManifest.xml`, and disabled `dependenciesInfo` for reproducible F-Droid builds.

---

## [1.0.0] - 2026-09-06

### 🚀 Core Architecture & Engine
- **Pure Kotlin Framework Engine:** Replaced native C++ `libusb` wrappers with Android's native `UsbDeviceConnection.controlTransfer()` over Endpoint 0, eliminating native `.so` binaries, JNI boundaries, and reducing APK footprint from **21.5 MB down to ~2.2 MB** (an 89% reduction).
- **Zero-UI Windowless Trampoline:** Introduced `UsbTrampolineActivity` (`Theme.NoDisplay`) to intercept `ACTION_USB_DEVICE_ATTACHED` and immediately forward events to the background unlock service without interrupting active foreground applications or introducing window focus flicker.
- **Self-Terminating Background Service:** Implemented `UsbUnlockService` as a transient foreground service that executes in < 250 ms, posts an unlock confirmation notification, and terminates immediately—guaranteeing **0.0% idle battery drain**.

### 🎛️ Audio & Hardware Control
- **Multi-Tier UAC Unlock Pipeline:** Engineered multi-strategy control transfers:
  - *Strategy 1:* Non-claiming interface transfer (`0x21` request type) to manipulate volume registers while maintaining active ALSA audio playback.
  - *Strategy 2:* Device-recipient transfer (`0x20` request type) for compliant UAC2 peripherals.
  - *Strategy 3:* Channel-specific discrete targeting (`0x0201` Left, `0x0202` Right).
  - *Strategy 4:* Claimed interface fallback with kernel driver re-binding.
- **Dynamic Descriptor Parsing:** Developed `UsbDescriptorParser` to walk raw USB configuration descriptors at runtime, identifying AudioControl interfaces and Feature Unit IDs across diverse DAC chipsets (Apple A2049/A2155, CX31993, ALC5686, CS43131, ES9280, etc.).
- **Hardware Decibel Fine-Tuning:** Provided continuous -80 dB to 0 dB volume customization using standard USB Audio Class 8.8 signed fixed-point math.
- **Kernel Driver Recovery (`USBDEVFS_RESET`):** Built pure-Kotlin reflection wrapper over `android.system.Os.ioctlInt` to issue ioctl 21780, forcing ALSA sound card re-enumeration if strict driver detachment occurs.

### 🛡️ Permissions & System Integration
- **USB Audio Capture Warning Suppression:** Declared `RECORD_AUDIO` with a clear, user-facing rationale dialog on first launch to permanently suppress Android's recurring modal warning on DACs exposing microphone/ADC endpoints.
- **Automated USB Hardware Grants:** Configured `device_filter.xml` with explicit Vendor/Product IDs and class filters (`Audio` Class 1 and `IAD` Class 239/2/1) to enable permanent permission persistence.
- **Android 14/15 Compatibility:** Added `FOREGROUND_SERVICE_CONNECTED_DEVICE` and explicit service type declarations for compliance with modern Android security models.

### 🎨 User Interface & Experience
- **Material 3 Design:** Built clean, symmetric dashboard with Google Material 3 components, dynamic color theming, and real-time connection status indicators.
- **Status Bar Notification:** Added status bar unlock indicator to confirm successful volume unlock upon DAC insertion.
- **Privacy Assurance:** 100% offline application with zero network permissions (`android.permission.INTERNET`), zero telemetry, and zero tracking.
