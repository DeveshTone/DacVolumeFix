package com.wrick.DacVolumeFix.data

import android.content.Context
import android.content.SharedPreferences

enum class DeviceStatus {
    Unknown,
    Unsupported,
    NoPermission,
    Blocked,
    Applied,
    Reverted,
    Failed
}

class DacRepository(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "dac_volume_fix_prefs"
        private const val KEY_AUTO_APPLY = "auto_apply_enabled"
        private const val KEY_VOL_PREFIX = "vol_"
        private const val KEY_STATUS_PREFIX = "status_"
        private const val KEY_UNLOCKED_PREFIX = "unlocked_"
    }

    var isAutoApplyEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_APPLY, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_APPLY, value).apply()

    fun getDeviceStatus(vendorId: Int, productId: Int): DeviceStatus {
        val name = prefs.getString("${KEY_STATUS_PREFIX}${vendorId}_${productId}", null)
            ?: return if (isDeviceUnlockedLegacy(vendorId, productId)) DeviceStatus.Applied else DeviceStatus.Unknown
        return try {
            DeviceStatus.valueOf(name)
        } catch (_: Exception) {
            DeviceStatus.Unknown
        }
    }

    fun setDeviceStatus(vendorId: Int, productId: Int, status: DeviceStatus) {
        prefs.edit()
            .putString("${KEY_STATUS_PREFIX}${vendorId}_${productId}", status.name)
            .putBoolean("${KEY_UNLOCKED_PREFIX}${vendorId}_${productId}", status == DeviceStatus.Applied)
            .apply()
    }

    private fun isDeviceUnlockedLegacy(vendorId: Int, productId: Int): Boolean {
        return prefs.getBoolean("${KEY_UNLOCKED_PREFIX}${vendorId}_${productId}", false)
    }

    fun isDeviceUnlocked(vendorId: Int, productId: Int): Boolean {
        return getDeviceStatus(vendorId, productId) == DeviceStatus.Applied
    }

    fun setDeviceUnlocked(vendorId: Int, productId: Int, unlocked: Boolean) {
        val status = if (unlocked) DeviceStatus.Applied else DeviceStatus.Failed
        setDeviceStatus(vendorId, productId, status)
    }

    fun clearAllStatuses() {
        val editor = prefs.edit()
        for (key in prefs.all.keys) {
            if (key.startsWith(KEY_STATUS_PREFIX) || key.startsWith(KEY_UNLOCKED_PREFIX)) {
                editor.remove(key)
            }
        }
        editor.apply()
    }

    fun getTargetVolume(vendorId: Int, productId: Int): Int {
        return prefs.getInt(volumeKey(vendorId, productId), 0).coerceIn(-80, 0)
    }

    fun setTargetVolume(vendorId: Int, productId: Int, volumeDb: Int) {
        prefs.edit().putInt(volumeKey(vendorId, productId), volumeDb.coerceIn(-80, 0)).apply()
    }

    fun getLastDecision(vendorId: Int, productId: Int): Pair<String, String>? {
        val raw = prefs.getString("last_decision_${vendorId}_${productId}", null) ?: return null
        val parts = raw.split("|", limit = 2)
        return Pair(parts[0], if (parts.size > 1) parts[1] else "")
    }

    fun setLastDecision(vendorId: Int, productId: Int, decision: String, reason: String) {
        prefs.edit().putString("last_decision_${vendorId}_${productId}", "$decision|$reason").apply()
    }

    private fun volumeKey(vendorId: Int, productId: Int): String {
        return "${KEY_VOL_PREFIX}${vendorId}_${productId}"
    }
}
