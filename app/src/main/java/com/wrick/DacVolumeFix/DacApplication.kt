package com.wrick.DacVolumeFix

import android.app.Application
import com.wrick.DacVolumeFix.util.AppLogger
import com.wrick.DacVolumeFix.util.HiddenApiBypass

class DacApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLogger.init(filesDir)
        AppLogger.installCrashHandler(filesDir)
        val nativeLoaded = com.wrick.DacVolumeFix.usb.NativeBridge.isAvailable
        AppLogger.i("DacApplication", "NativeBridge isAvailable=$nativeLoaded")
        if (!nativeLoaded) {
            // Only attempt hidden-API reflection fallback when the native reset shim isn't available.
            HiddenApiBypass.ensure()
        }
        AppLogger.i("DacApplication", "DacApplication initialized")
    }
}
