package com.nuvio.tv.data.local

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ImagePerformancePreferences @Inject constructor(
    @param:ApplicationContext context: Context
) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    val rgb565Enabled: Boolean
        get() = preferences.getBoolean(KEY_RGB565_ENABLED, true)

    fun setRgb565Enabled(enabled: Boolean): Boolean {
        return commitBoolean(KEY_RGB565_ENABLED, enabled, rgb565Enabled)
    }

    val hardwareBitmapsEnabled: Boolean
        get() = preferences.getBoolean(
            KEY_HARDWARE_BITMAPS_ENABLED,
            Build.VERSION.SDK_INT <= Build.VERSION_CODES.R
        )

    fun setHardwareBitmapsEnabled(enabled: Boolean): Boolean {
        return commitBoolean(KEY_HARDWARE_BITMAPS_ENABLED, enabled, hardwareBitmapsEnabled)
    }

    private fun commitBoolean(key: String, enabled: Boolean, previous: Boolean): Boolean {
        val wasStored = preferences.contains(key)
        if (preferences.edit().putBoolean(key, enabled).commit()) return true
        // SharedPreferences changes its in-memory map even if the disk commit fails.
        // Restore it so the next write to the same file cannot persist a rejected choice.
        val rollback = preferences.edit()
        if (wasStored) rollback.putBoolean(key, previous) else rollback.remove(key)
        rollback.commit()
        return false
    }

    private companion object {
        const val PREFERENCES_NAME = "image_performance"
        const val KEY_RGB565_ENABLED = "rgb565_enabled"
        const val KEY_HARDWARE_BITMAPS_ENABLED = "hardware_bitmaps_enabled"
    }
}
