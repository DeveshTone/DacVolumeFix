package com.wrick.DacVolumeFix

import android.app.Application
import com.wrick.DacVolumeFix.util.AppLogger
import com.wrick.DacVolumeFix.util.HiddenApiBypass

class DacApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLogger.init(filesDir)
        AppLogger.installCrashHandler(filesDir)
        // Needed before Strategy 4's USBDEVFS_RESET; applied up front so a ROM
        // that blocks it shows up in the log immediately, not mid-unlock.
        HiddenApiBypass.ensure()
        val nativeLoaded = com.wrick.DacVolumeFix.usb.NativeBridge.isAvailable
        AppLogger.i("DacApplication", "NativeBridge isAvailable=$nativeLoaded")
        AppLogger.i("DacApplication", "DacApplication initialized")
    }
}
