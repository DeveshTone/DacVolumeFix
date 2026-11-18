package com.wrick.DacVolumeFix.util

import java.lang.reflect.Method

/**
 * Grants this process a hidden-API exemption.
 *
 * Needed for exactly one call: android.system.Os.ioctlInt, which is on the ART
 * blocklist on Android 9+ (Vivo reports "hiddenapi: 0x0012 BLOCKED"), and
 * USBDEVFS_RESET cannot be issued without native code any other way.
 *
 * The bootstrap is allowed because it resolves VMRuntime through java.lang.Class,
 * which is itself exempt from the hidden-API check.
 */
object HiddenApiBypass {
    private const val TAG = "HiddenApiBypass"

    @Volatile
    private var applied = false

    @Volatile
    var lastError: String? = null
        private set

    /** Idempotent. Returns true once the exemption is in place. */
    @Synchronized
    fun ensure(): Boolean {
        if (applied) return true
        return try {
            val forName = Class::class.java.getDeclaredMethod("forName", String::class.java)
            val getDeclaredMethod = Class::class.java.getDeclaredMethod(
                "getDeclaredMethod", String::class.java, arrayOfNulls<Class<*>>(0).javaClass
            )
            val vmRuntime = forName.invoke(null, "dalvik.system.VMRuntime") as Class<*>
            val getRuntime = getDeclaredMethod.invoke(vmRuntime, "getRuntime", null) as Method
            val setExemptions = getDeclaredMethod.invoke(
                vmRuntime, "setHiddenApiExemptions", arrayOf<Class<*>>(arrayOf<String>().javaClass)
            ) as Method
            setExemptions.invoke(getRuntime.invoke(null), arrayOf("L"))
            applied = true
            AppLogger.i(TAG, "Hidden API exemptions applied")
            true
        } catch (t: Throwable) {
            lastError = t.toString()
            AppLogger.e(TAG, "Hidden API exemption failed: $t", t)
            false
        }
    }
}
