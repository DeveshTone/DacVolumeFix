package com.wrick.DacVolumeFix

import android.app.Application
import com.wrick.DacVolumeFix.util.AppLogger

class DacApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLogger.init(filesDir)
        AppLogger.installCrashHandler(filesDir)
        AppLogger.i("DacApplication", "DacApplication initialized")
    }
}
