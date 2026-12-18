package com.wattpulse.widget.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

object ExtremeChargingController {

    /**
     * Toggles Extreme Charging Mode and applies (or restores) real display/thermal power-drain
     * optimizations when plugged in. Returns the new Extreme Mode state.
     */
    fun toggle(context: Context, isPlugged: Boolean): Boolean {
        val prefs = WidgetPreferences(context)
        val next = !prefs.extremeChargeEnabled
        setEnabled(context, next, isPlugged)
        return next
    }

    fun setEnabled(context: Context, enabled: Boolean, isPlugged: Boolean) {
        val prefs = WidgetPreferences(context)
        prefs.extremeChargeEnabled = enabled
        if (enabled && isPlugged && prefs.extremeReduceScreenDrain) {
            applyDisplayDrainReduction(context, prefs)
        } else if (!enabled) {
            restoreDisplaySettingsIfNeeded(context, prefs)
        }
    }

    fun onPowerConnected(context: Context) {
        val prefs = WidgetPreferences(context)
        if (prefs.extremeChargeEnabled && prefs.extremeReduceScreenDrain) {
            applyDisplayDrainReduction(context, prefs)
        }
    }

    fun onPowerDisconnected(context: Context) {
        val prefs = WidgetPreferences(context)
        restoreDisplaySettingsIfNeeded(context, prefs)
    }

    fun canWriteSystemSettings(context: Context): Boolean {
        return Settings.System.canWrite(context)
    }

    fun requestWriteSettingsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_WRITE_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Lowers parasitic screen power draw (down to ~12% brightness + 15s screen-off timeout) while
     * Extreme Charging is active and plugged in, keeping battery temperature lower so the PMIC
     * sustains peak fast-charge current longer. Restores previous user values automatically on unplug.
     */
    fun applyDisplayDrainReduction(context: Context, prefs: WidgetPreferences = WidgetPreferences(context)) {
        if (!Settings.System.canWrite(context) || prefs.displayOptimizationApplied) return
        val resolver = context.contentResolver
        runCatching {
            val prevMode = Settings.System.getInt(
                resolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            )
            val prevBrightness = Settings.System.getInt(
                resolver,
                Settings.System.SCREEN_BRIGHTNESS,
                128
            )
            val prevTimeout = Settings.System.getInt(
                resolver,
                Settings.System.SCREEN_OFF_TIMEOUT,
                60_000
            )

            prefs.savedBrightnessMode = prevMode
            prefs.savedBrightnessValue = prevBrightness
            prefs.savedScreenTimeoutMs = prevTimeout
            prefs.displayOptimizationApplied = true

            Settings.System.putInt(
                resolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 28)
            Settings.System.putInt(resolver, Settings.System.SCREEN_OFF_TIMEOUT, 15_000)
        }
    }

    fun restoreDisplaySettingsIfNeeded(context: Context, prefs: WidgetPreferences = WidgetPreferences(context)) {
        if (!prefs.displayOptimizationApplied || !Settings.System.canWrite(context)) return
        val resolver = context.contentResolver
        runCatching {
            if (prefs.savedBrightnessValue >= 0) {
                Settings.System.putInt(
                    resolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    prefs.savedBrightnessValue
                )
            }
            if (prefs.savedBrightnessMode >= 0) {
                Settings.System.putInt(
                    resolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    prefs.savedBrightnessMode
                )
            }
            if (prefs.savedScreenTimeoutMs > 0) {
                Settings.System.putInt(
                    resolver,
                    Settings.System.SCREEN_OFF_TIMEOUT,
                    prefs.savedScreenTimeoutMs
                )
            }
        }
        prefs.displayOptimizationApplied = false
    }

    /**
     * Human-readable label for the phone manufacturer's native hardware fast-charge setting.
     */
    fun getOemBoostButtonLabel(): String {
        val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        return when {
            "xiaomi" in brand || "redmi" in brand || "poco" in brand ->
                "Open HyperOS / MIUI Boost Charging Speed"
            "samsung" in brand ->
                "Open Samsung Super Fast Charging Settings"
            "oneplus" in brand || "oppo" in brand || "realme" in brand ->
                "Open Smart Rapid Charging Settings"
            "vivo" in brand || "iqoo" in brand ->
                "Open FlashCharge Battery Settings"
            "asus" in brand ->
                "Open HyperCharge Battery Care"
            else ->
                "Open System Fast-Charge & Battery Settings"
        }
    }

    /**
     * Deep-links directly to OEM hardware fast-charging / boost charging screens
     * (Xiaomi Boost Charge, OnePlus/OPPO Smart Rapid Charge, Samsung Super Fast Charge),
     * gracefully falling back to Android's native Power Usage Summary settings.
     */
    fun openOemHardwareBoostSettings(context: Context) {
        val candidates = listOf(
            // Xiaomi / Redmi / POCO — Boost Charging Speed
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.powercenter.fastcharge.FastChargeActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.powercenter.PowerSettings"
                )
            ),
            // OnePlus / OPPO / Realme — Smart Rapid Charging
            Intent().setComponent(
                ComponentName(
                    "com.oplus.battery",
                    "com.oplus.powermanager.fuelgaue.SmartChargeActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.coloros.oppoguardelf",
                    "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity"
                )
            ),
            // Samsung One UI — Battery & Super Fast Charging Settings
            Intent().setComponent(
                ComponentName(
                    "com.samsung.android.lool",
                    "com.samsung.android.sm.battery.ui.BatteryActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.samsung.android.sm_cn",
                    "com.samsung.android.sm.battery.ui.BatteryActivity"
                )
            ),
            // Standard Android Battery & Charging Optimization screen
            Intent(Intent.ACTION_POWER_USAGE_SUMMARY),
            Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )

        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val succeeded = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (succeeded) return
        }
    }

    fun isUnrestrictedBattery(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun requestUnrestrictedBattery(context: Context) {
        val directIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching {
            context.startActivity(directIntent)
            true
        }.getOrDefault(false)
        if (!opened) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
    }

    fun hasOemAutostartManager(): Boolean {
        val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        return listOf(
            "xiaomi", "redmi", "poco",
            "oppo", "oneplus", "realme",
            "vivo", "iqoo",
            "huawei", "honor",
            "asus", "infinix", "tecno"
        ).any { it in brand }
    }

    fun openOemAutostartSettings(context: Context) {
        val candidates = listOf(
            // Xiaomi / Redmi / POCO HyperOS & MIUI Autostart
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            ),
            // OnePlus / OPPO / Realme Autostart
            Intent().setComponent(
                ComponentName(
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.permission.startup.StartupAppListActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.oplus.safecenter",
                    "com.oplus.safecenter.permission.startup.StartupAppListActivity"
                )
            ),
            // Vivo / iQOO
            Intent().setComponent(
                ComponentName(
                    "com.vivo.permissionmanager",
                    "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
                )
            ),
            // Huawei / Honor
            Intent().setComponent(
                ComponentName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                )
            ),
            // Fallback: App Details screen where user can set Battery -> Unrestricted
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
        )

        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val succeeded = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (succeeded) return
        }
    }
}
