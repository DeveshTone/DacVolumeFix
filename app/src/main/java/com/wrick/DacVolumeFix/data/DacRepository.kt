package com.wrick.DacVolumeFix.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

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
        private const val KEY_DRIFT_GUARD = "drift_guard_enabled"
        private const val KEY_VOL_PREFIX = "vol_"
        private const val KEY_READ_VOL_PREFIX = "read_vol_"
        private const val KEY_STATUS_PREFIX = "status_"
        private const val KEY_UNLOCKED_PREFIX = "unlocked_"
        private const val KEY_DECISION_PREFIX = "last_decision_"
    }

    var isAutoApplyEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_APPLY, true)
        set(value) = prefs.edit { putBoolean(KEY_AUTO_APPLY, value) }

    var isDriftGuardEnabled: Boolean
        get() = prefs.getBoolean(KEY_DRIFT_GUARD, false)
        set(value) = prefs.edit { putBoolean(KEY_DRIFT_GUARD, value) }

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
        prefs.edit {
            putString("${KEY_STATUS_PREFIX}${vendorId}_${productId}", status.name)
            putBoolean("${KEY_UNLOCKED_PREFIX}${vendorId}_${productId}", status == DeviceStatus.Applied)
        }
    }

    fun resetDeviceStatus(vendorId: Int, productId: Int) {
        prefs.edit {
            remove("${KEY_STATUS_PREFIX}${vendorId}_${productId}")
            remove("${KEY_UNLOCKED_PREFIX}${vendorId}_${productId}")
            remove("${KEY_READ_VOL_PREFIX}${vendorId}_${productId}")
        }
    }

    private fun isDeviceUnlockedLegacy(vendorId: Int, productId: Int): Boolean {
        return prefs.getBoolean("${KEY_UNLOCKED_PREFIX}${vendorId}_${productId}", false)
    }

    fun isDeviceUnlocked(vendorId: Int, productId: Int): Boolean {
        return getDeviceStatus(vendorId, productId) == DeviceStatus.Applied
    }

    fun setDeviceUnlocked(vendorId: Int, productId: Int, unlocked: Boolean) {
        val status = if (unlocked) DeviceStatus.Applied else DeviceStatus.Unknown
        setDeviceStatus(vendorId, productId, status)
    }

    fun clearAllStatuses() {
        prefs.edit {
            for (key in prefs.all.keys) {
                if (key.startsWith(KEY_STATUS_PREFIX) ||
                    key.startsWith(KEY_UNLOCKED_PREFIX) ||
                    key.startsWith(KEY_READ_VOL_PREFIX)
                ) {
                    remove(key)
                }
            }
        }
    }

    fun getTargetVolume(vendorId: Int, productId: Int): Int {
        return prefs.getInt(volumeKey(vendorId, productId), 0).coerceIn(-80, 0)
    }

    fun setTargetVolume(vendorId: Int, productId: Int, volumeDb: Int) {
        prefs.edit { putInt(volumeKey(vendorId, productId), volumeDb.coerceIn(-80, 0)) }
    }

    fun getReadVolumeDb(vendorId: Int, productId: Int): Int? {
        val key = "${KEY_READ_VOL_PREFIX}${vendorId}_${productId}"
        return if (prefs.contains(key)) prefs.getInt(key, 0) else null
    }

    fun setReadVolumeDb(vendorId: Int, productId: Int, readDb: Int?) {
        val key = "${KEY_READ_VOL_PREFIX}${vendorId}_${productId}"
        prefs.edit {
            if (readDb != null) putInt(key, readDb) else remove(key)
        }
    }

    fun getLastDecision(vendorId: Int, productId: Int): Pair<String, String>? {
        val raw = prefs.getString("${KEY_DECISION_PREFIX}${vendorId}_${productId}", null) ?: return null
        val parts = raw.split("|", limit = 2)
        return Pair(parts[0], if (parts.size > 1) parts[1] else "")
    }

    fun setLastDecision(vendorId: Int, productId: Int, decision: String, reason: String) {
        prefs.edit { putString("${KEY_DECISION_PREFIX}${vendorId}_${productId}", "$decision|$reason") }
    }

    private fun volumeKey(vendorId: Int, productId: Int): String {
        return "${KEY_VOL_PREFIX}${vendorId}_${productId}"
    }
}
