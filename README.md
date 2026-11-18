<div align="center">
  <img src="docs/icon.png" width="100" height="100" style="border-radius: 22px;" alt="DacVolumeFix App Icon" />

  <h1>DacVolumeFix</h1>

  <p><strong>Automatically unlocks full hardware volume on USB DACs connected to Android — no root.</strong></p>

  <p>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-blue.svg" alt="License: GPL-3.0" /></a>
    <a href="https://developer.android.com"><img src="https://img.shields.io/badge/Android-9.0%2B%20(API%2028%2B)-green.svg" alt="Android 9.0+" /></a>
    <a href="https://github.com/DeveshTone/DacVolumeFix/releases"><img src="https://img.shields.io/badge/APK%20Size-2.2%20MB-success.svg" alt="APK Size: 2.2 MB" /></a>
    <a href="https://github.com/DeveshTone/DacVolumeFix/releases"><img src="https://img.shields.io/github/v/release/DeveshTone/DacVolumeFix" alt="GitHub release" /></a>
    <a href="https://gitlab.com/fdroid/fdroiddata/-/merge_requests/48006"><img src="https://img.shields.io/badge/F--Droid-In%20Review-orange.svg" alt="F-Droid In Review" /></a>
  </p>
</div>

<p align="center">
  <img src="docs/screenshots/always_ready_in_the_background.png" width="31%" alt="Always Ready in the Background" />
  &nbsp;
  <img src="docs/screenshots/plug_in_done.png" width="31%" alt="Plug In. Done" />
  &nbsp;
  <img src="docs/screenshots/build_for_audiophiles.png" width="31%" alt="Build For Audiophiles" />
</p>

---

## The Problem

Most modern Android smartphones have dropped the 3.5mm headphone jack, requiring you to use a USB-C to 3.5mm headphone adapter or DAC. However, when you connect popular DACs like the **Apple USB-C Headphone Adapter**, your music often sounds surprisingly quiet and underpowered—even with your Android volume slider maxed out at 100%.

This happens because the DAC initializes its internal hardware volume chip to an aggressive low default (usually around -20 dB to -40 dB, or roughly 15% to 25% of potential output). While Windows, macOS, and iOS automatically set the DAC's internal hardware volume to full (0 dB unity gain), **Android does not adjust the DAC's hardware volume registers**. The Android volume slider only scales the digital audio before sending it out, leaving the physical hardware amplifier starved of power.

**DacVolumeFix solves this automatically.** Whenever your DAC is connected, DacVolumeFix sends standard USB Audio Class commands to set the hardware volume register to full 0 dB output—giving you the full volume, dynamic range, and driving power your headphones were designed for.

---

## Supported DACs

| DAC / Headphone Adapter | Chipset / Model | Status | Output Level |
|---|---|---|---|
| **Apple USB-C Adapter (US)** | Model A2049 (VID: `0x05AC`, PID: `0x110A`) | **Confirmed Working** | 1.0 Vrms (Full Output) |
| **Apple USB-C Adapter (EU)** | Model A2155 (VID: `0x05AC`, PID: `0x110B`) | **Confirmed Working** | 0.5 Vrms (Full Output) |
| **Conexant / Synaptics** | CX31993 (JCALLY JA04, Abigail, etc.) | **Confirmed Working** | Full Hardware Volume |
| **Realtek** | ALC5686 / ALC4042 / ALC4050 | *Expected Compatible* | Needs Community Test |
| **Cirrus Logic** | CS43131 / CS43198 (Moondrop, Tanchjim) | *Expected Compatible* | Needs Community Test |
| **FiiO** | KA11, KA13, JA11 | *Expected Compatible* | Needs Community Test |
| **ESS Sabre** | ES9280AC / ES9281AC / ES9038Q2M | *Expected Compatible* | Needs Community Test |
| **Generic USB Audio Class 1/2** | Any compliant UAC1 / UAC2 DAC with Feature Units | *Expected Compatible* | Needs Community Test |

*Have a DAC that is not confirmed yet? [Report your test results here!](https://github.com/DeveshTone/DacVolumeFix/issues/new?template=dac_compatibility.yml)*

---

## Why DacVolumeFix

- **Pure Kotlin** — zero C++ native libraries, zero NDK, runs natively on any Android CPU
- **Truthful Status** — verifies every USB write with a `GET_CUR` read-back comparison; never displays success unless hardware confirms
- **Audio-Aware Safety** — prioritizes quiet writes (no interface claim); avoids disruptive driver resets while media, calls, or alarms are active
- **Automatic Re-Apply (Issue #1 Fix)** — monitors audio playback starts via framework callbacks; if DAC hardware volume drifts when playback begins, re-applies quietly within ~1 s (capped at 3 re-applies per attach)
- **Quick Settings Tile** — one-tap manual trigger directly from your quick settings shade
- **Tasker / MacroDroid Support** — exported trigger action `com.wrick.DacVolumeFix.ACTION_APPLY` (rate-limited to 1 per 2 seconds)
- **Boot Recovery** — best-effort check on `BOOT_COMPLETED` for DACs plugged in during system startup
- **In-Memory Diagnostics** — 200-line rotating log buffer, system info, and USB descriptor probe available in-app with one-tap sharing
- **2.2 MB** — minimal footprint, zero native binary overhead
- **Zero idle battery** — completely dormant when no DAC is connected, event-driven only
- **100% Offline** — GPL-3.0, no telemetry, no tracking, zero internet permission

---

## Installation & Setup

### Download APK
Download the signed release APK from [GitHub Releases](https://github.com/DeveshTone/DacVolumeFix/releases/latest).

### Setup
1. Install and launch **DacVolumeFix**.
2. Grant requested permissions:
   - **Microphone / Audio** (`RECORD_AUDIO`): Required to suppress Android's repeated USB audio capture warning dialog on DAC connection (many DACs expose an ADC/microphone interface). DacVolumeFix never records or stores audio.
   - **Notifications** (`POST_NOTIFICATIONS`, Android 13+): Displays the background volume unlock status and actionable notifications.
3. Connect your USB DAC or 3.5mm adapter.
4. The app automatically detects your DAC and unlocks the hardware volume.
5. If "Auto-apply on connect" is enabled, future connections will automatically unlock in the background.

---

## External Automation (Tasker / MacroDroid)

You can trigger volume application from external automation apps without opening the UI:

- **Intent Action:** `com.wrick.DacVolumeFix.ACTION_APPLY`
- **Target:** Broadcast Receiver
- **Rate Limit:** 1 execution per 2,000 ms

---

## What Still Cannot Be Fixed (Honest Limitations)

1. **DACs with No Hardware Volume Feature Unit:**  
   Some USB DACs do not declare or implement a USB Audio Class Feature Unit containing hardware volume controls (e.g. fixed-gain DACs or pure stream receivers). On these devices, the hardware output is already at its physical maximum; digital attenuation in music players is the only volume control mechanism available. DacVolumeFix identifies this and reports "Unsupported".
2. **Aggressive OEM Background Killers:**  
   Certain Android skins (Xiaomi MIUI/HyperOS, Huawei EMUI, Vivo FuntouchOS, Samsung OneUI aggressive sleeping apps) aggressively terminate background services. If the OEM kills the service after DAC attach, the playback-start drift callback cannot run. To prevent this, disable battery optimization for DacVolumeFix (see [DontKillMyApp.com](https://dontkillmyapp.com)).
3. **Restricted `ioctlInt` Environments:**  
   Strategy 4 utilizes internal `android.system.Os.ioctlInt` reflection to issue `USBDEVFS_RESET` and re-bind `snd-usb-audio` if a force-claim was required. If an OEM or future Android version restricts this reflection, DacVolumeFix aborts Strategy 4 rather than leaving the audio driver detached and muted. Non-destructive Strategies 1–3 continue to operate normally.

---

## How It Works

1. **Background Trampoline:** When your DAC is inserted, Android triggers an invisible, windowless dispatcher (`UsbTrampolineActivity`) that checks device interfaces and permissions.
2. **Pure Framework Control Transfers:** DacVolumeFix is written entirely in pure Kotlin using Android's native `UsbDeviceConnection.controlTransfer()`, avoiding native C++ dependencies.
3. **Descriptor-Driven Volume Targeting:** Parses `bmaControls` from USB descriptors: if master channel 0 is declared, writes only to channel 0; otherwise targets declared individual channels.
4. **Read-Back Verification:** Immediately executes `GET_CUR` transfers on the Feature Unit to verify that the hardware accepted the target volume within quantisation tolerance (1 dB).
5. **Playback Drift Monitor:** Monitors framework audio playback configurations to detect if playback start caused the DAC to revert its hardware registers, quietly re-applying if needed.

> 📖 **Want the deep technical breakdown?**  
> Read our full [Technical Documentation & Architecture Specification](docs/TECHNICAL_DOCUMENTATION.md) covering kernel `devio` internals, UAC 8.8 fixed-point decibel conversion, descriptor parsing, and `USBDEVFS_RESET`.

---

## Building from Source

### Prerequisites
- JDK 17 or 21 (tested with Eclipse Adoptium Temurin 21)
- Android SDK (compileSdk 36, minSdk 28, targetSdk 35)

### Build Steps
1. Clone the repository:
   ```bash
   git clone https://github.com/DeveshTone/DacVolumeFix.git
   cd DacVolumeFix
   ```
2. Run unit tests:
   ```bash
   ./gradlew test
   ```
3. Build the debug APK:
   ```bash
   ./gradlew assembleDebug
   ```

---

## Permissions & Privacy

| Permission | Type | Reason |
|---|---|---|
| `android.permission.RECORD_AUDIO` | Runtime | Suppresses Android's repeated USB audio capture warning dialog on DAC connection. **DacVolumeFix never records or stores audio.** |
| `android.permission.POST_NOTIFICATIONS` | Runtime | Displays a status bar notification when your DAC is unlocked on Android 13+. |
| `android.permission.FOREGROUND_SERVICE` | Normal | Allows the transient unlock service to run reliably across Android versions. |
| `android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE` | Normal | Required on Android 14+ for foreground services interacting with external USB hardware. |
| `android.permission.RECEIVE_BOOT_COMPLETED` | Normal | Best-effort restore of hardware volume for DACs attached during device power-on. |

DacVolumeFix is **100% offline** — zero internet permission (`android.permission.INTERNET`), zero telemetry, and zero tracking.

---

## Acknowledgements

- Built with the assistance of [Antigravity AI](https://antigravity.google/) for code generation, architecture design, and debugging.
- Technical research inspired by the prior work of [ibaiGorordo](https://github.com/ibaiGorordo/libusbAndroidTest), [guyman624](https://github.com/guyman624/usbDacVolumeAndroid), and [polhdez](https://github.com/polhdez/usbDacVolumeAndroid).

---

## License

This project is licensed under the **GNU General Public License v3.0** — see the [LICENSE](LICENSE) file for details.
