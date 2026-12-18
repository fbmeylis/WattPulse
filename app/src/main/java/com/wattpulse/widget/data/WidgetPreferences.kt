package com.wattpulse.widget.data

import android.content.Context

enum class CurrentUnitMode {
    MICROAMPS,
    MILLIAMPS
}

class WidgetPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var maxWattScale: Float
        get() = prefs.getFloat(KEY_MAX_WATT_SCALE, 45f)
        set(value) = prefs.edit().putFloat(KEY_MAX_WATT_SCALE, value.coerceIn(10f, 240f)).apply()

    var currentUnitMode: CurrentUnitMode
        get() {
            val raw = prefs.getString(KEY_UNIT_MODE, CurrentUnitMode.MICROAMPS.name)
            return runCatching { CurrentUnitMode.valueOf(raw ?: CurrentUnitMode.MICROAMPS.name) }
                .getOrDefault(CurrentUnitMode.MICROAMPS)
        }
        set(value) = prefs.edit().putString(KEY_UNIT_MODE, value.name).apply()

    var dualCellBattery: Boolean
        get() = prefs.getBoolean(KEY_DUAL_CELL, false)
        set(value) = prefs.edit().putBoolean(KEY_DUAL_CELL, value).apply()

    var liveMonitorEnabled: Boolean
        get() = prefs.getBoolean(KEY_LIVE_MONITOR, true)
        set(value) { prefs.edit().putBoolean(KEY_LIVE_MONITOR, value).commit() }

    var richNotificationDesign: Boolean
        get() = prefs.getBoolean(KEY_RICH_NOTIFICATION, true)
        set(value) = prefs.edit().putBoolean(KEY_RICH_NOTIFICATION, value).apply()

    var extremeChargeEnabled: Boolean
        get() = prefs.getBoolean(KEY_EXTREME_CHARGE, false)
        set(value) { prefs.edit().putBoolean(KEY_EXTREME_CHARGE, value).commit() }

    var extremeReduceScreenDrain: Boolean
        get() = prefs.getBoolean(KEY_EXTREME_SCREEN_SAVER, false)
        set(value) = prefs.edit().putBoolean(KEY_EXTREME_SCREEN_SAVER, value).apply()

    var savedBrightnessMode: Int
        get() = prefs.getInt(KEY_SAVED_BRIGHTNESS_MODE, -1)
        set(value) = prefs.edit().putInt(KEY_SAVED_BRIGHTNESS_MODE, value).apply()

    var savedBrightnessValue: Int
        get() = prefs.getInt(KEY_SAVED_BRIGHTNESS_VALUE, -1)
        set(value) = prefs.edit().putInt(KEY_SAVED_BRIGHTNESS_VALUE, value).apply()

    var savedScreenTimeoutMs: Int
        get() = prefs.getInt(KEY_SAVED_TIMEOUT_MS, -1)
        set(value) = prefs.edit().putInt(KEY_SAVED_TIMEOUT_MS, value).apply()

    var displayOptimizationApplied: Boolean
        get() = prefs.getBoolean(KEY_DISPLAY_OPT_APPLIED, false)
        set(value) = prefs.edit().putBoolean(KEY_DISPLAY_OPT_APPLIED, value).apply()

    var sessionPeakWatts: Double
        get() = prefs.getFloat(KEY_SESSION_PEAK_WATTS, 0f).toDouble()
        set(value) = prefs.edit().putFloat(KEY_SESSION_PEAK_WATTS, value.toFloat()).apply()

    fun resetSessionPeak() {
        sessionPeakWatts = 0.0
    }

    companion object {
        private const val PREFS_NAME = "wattpulse_prefs"
        private const val KEY_MAX_WATT_SCALE = "max_watt_scale"
        private const val KEY_UNIT_MODE = "current_unit_mode"
        private const val KEY_DUAL_CELL = "dual_cell_battery"
        private const val KEY_LIVE_MONITOR = "live_monitor_enabled"
        private const val KEY_RICH_NOTIFICATION = "rich_notification_design"
        private const val KEY_EXTREME_CHARGE = "extreme_charge_enabled"
        private const val KEY_EXTREME_SCREEN_SAVER = "extreme_screen_saver"
        private const val KEY_SAVED_BRIGHTNESS_MODE = "saved_brightness_mode"
        private const val KEY_SAVED_BRIGHTNESS_VALUE = "saved_brightness_value"
        private const val KEY_SAVED_TIMEOUT_MS = "saved_timeout_ms"
        private const val KEY_DISPLAY_OPT_APPLIED = "display_opt_applied"
        private const val KEY_SESSION_PEAK_WATTS = "session_peak_watts"
    }
}
