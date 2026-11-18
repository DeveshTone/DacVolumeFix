package com.wrick.DacVolumeFix.usb

import com.wrick.DacVolumeFix.util.AppLogger

object NativeBridge {
    private const val TAG = "NativeBridge"

    @Volatile
    private var loaded = false

    init {
        try {
            System.loadLibrary("dac_reset")
            loaded = true
            AppLogger.i(TAG, "libdac_reset.so loaded successfully")
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Failed to load libdac_reset.so: ${t.message}")
            loaded = false
        }
    }

    val isAvailable: Boolean
        get() = loaded

    external fun resetDevice(fd: Int): Int
}
