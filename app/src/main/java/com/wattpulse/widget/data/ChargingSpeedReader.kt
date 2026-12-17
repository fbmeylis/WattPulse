package com.wattpulse.widget.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlin.math.abs
import kotlin.math.roundToInt

enum class SpeedTier(val label: String, val shortLabel: String) {
    UNPLUGGED("Unplugged", "IDLE"),
    FULL("Charged", "FULL"),
    SLOW("Slow Charge", "SLOW"),
    NORMAL("Charging", "STD"),
    FAST("Fast Charge", "FAST"),
    SUPER_FAST("Super Fast", "SUPER"),
    HYPER("Hyper Charge", "HYPER")
}

enum class PlugType(val label: String) {
    NONE("Unplugged"),
    AC("AC Adapter"),
    USB("USB Port"),
    WIRELESS("Wireless"),
    DOCK("Dock")
}

data class ChargingSnapshot(
    val isPlugged: Boolean,
    val isCharging: Boolean,
    val isFull: Boolean,
    val watts: Double,
    val peakWatts: Double,
    val currentMa: Int,
    val voltageV: Double,
    val speedTier: SpeedTier,
    val plugType: PlugType,
    val filledSegments: Int,
    val filledDialSegments: Int,
    val filledMiniSegments: Int,
    val maxScaleWatts: Float,
    val extremeChargeEnabled: Boolean
) {
    val formattedWattsNumber: String
        get() = when {
            !isPlugged -> "—"
            watts >= 100.0 -> String.format("%.0f", watts)
            else -> String.format("%.1f", watts)
        }

    val formattedCompactWattsNumber: String
        get() = when {
            !isPlugged -> "0"
            watts >= 99.5 -> String.format("%.0f", watts)
            else -> String.format("%.1f", watts)
        }

    val formattedWattsWithUnit: String
        get() = if (!isPlugged) "0.0 W" else "$formattedWattsNumber W"

    val formattedElectricalLine: String
        get() = if (!isPlugged) {
            "Plug in to measure speed"
        } else {
            String.format("%,d mA · %.2f V", currentMa, voltageV)
        }

    val formattedPeak: String
        get() = if (peakWatts <= 0.05) "—" else String.format("%.1f W", peakWatts)
}

object ChargingSpeedReader {

    fun read(context: Context): ChargingSnapshot {
        val prefs = WidgetPreferences(context)
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val stickyIntent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )

        val status = stickyIntent?.getIntExtra(
            BatteryManager.EXTRA_STATUS,
            BatteryManager.BATTERY_STATUS_UNKNOWN
        ) ?: BatteryManager.BATTERY_STATUS_UNKNOWN

        val pluggedRaw = stickyIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isPlugged = pluggedRaw != 0
        val isFull = isPlugged && status == BatteryManager.BATTERY_STATUS_FULL
        val isCharging = isPlugged && (
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            )

        val plugType = when (pluggedRaw) {
            BatteryManager.BATTERY_PLUGGED_AC -> PlugType.AC
            BatteryManager.BATTERY_PLUGGED_USB -> PlugType.USB
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> PlugType.WIRELESS
            BatteryManager.BATTERY_PLUGGED_DOCK -> PlugType.DOCK
            else -> PlugType.NONE
        }

        val rawVoltage = stickyIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val baseVolts = normalizeVoltage(rawVoltage)

        if (!isPlugged) {
            if (prefs.sessionPeakWatts > 0.0) {
                prefs.resetSessionPeak()
            }
            return ChargingSnapshot(
                isPlugged = false,
                isCharging = false,
                isFull = false,
                watts = 0.0,
                peakWatts = 0.0,
                currentMa = 0,
                voltageV = baseVolts,
                speedTier = SpeedTier.UNPLUGGED,
                plugType = PlugType.NONE,
                filledSegments = 0,
                filledDialSegments = 0,
                filledMiniSegments = 0,
                maxScaleWatts = prefs.maxWattScale,
                extremeChargeEnabled = prefs.extremeChargeEnabled
            )
        }

        val rawCurrent = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val validCurrent = if (rawCurrent == Int.MIN_VALUE) 0 else rawCurrent

        // When actively charging, OEM kernels differ in sign convention (+ vs -).
        // When plugged in but NOT charging (e.g. battery protection pause or 100% full idle), clamp near-zero drain to 0.
        val magnitude = if (status == BatteryManager.BATTERY_STATUS_CHARGING) {
            abs(validCurrent.toLong())
        } else {
            validCurrent.toLong().coerceAtLeast(0L)
        }

        val ampsSingleCell = when (prefs.currentUnitMode) {
            CurrentUnitMode.MICROAMPS -> magnitude / 1_000_000.0
            CurrentUnitMode.MILLIAMPS -> magnitude / 1_000.0
        }

        val cellMultiplier = if (prefs.dualCellBattery) 2.0 else 1.0
        val effectiveVolts = if (prefs.dualCellBattery && baseVolts < 6.0) {
            baseVolts * 2.0
        } else {
            baseVolts
        }

        // If dual-cell reports single-cell V (~4.2V) and single-cell I, doubling effectiveVolts doubles total Watts (P = V_pack * I_cell).
        // If dual-cell already reports pack voltage (~8.4V), cellMultiplier avoids double-counting unless voltage was < 6.0V.
        val rawWatts = if (isFull && ampsSingleCell < 0.08) {
            0.0
        } else if (prefs.dualCellBattery && baseVolts >= 6.0) {
            // Kernel already reports series pack voltage; multiply only if current is per-parallel-branch
            ampsSingleCell * baseVolts * cellMultiplier
        } else {
            ampsSingleCell * effectiveVolts
        }

        val watts = rawWatts.coerceIn(0.0, 300.0)
        val currentMa = (ampsSingleCell * 1000.0).roundToInt()

        val peakWatts = maxOf(prefs.sessionPeakWatts, watts)
        if (peakWatts > prefs.sessionPeakWatts) {
            prefs.sessionPeakWatts = peakWatts
        }

        val tier = classifyTier(isPlugged = true, isFull = isFull, watts = watts)
        val maxScale = prefs.maxWattScale.coerceAtLeast(10f)
        val segments = if (watts <= 0.1) {
            0
        } else {
            ((watts / maxScale) * 10.0).roundToInt().coerceIn(1, 10)
        }
        val dialSegments = if (watts <= 0.1) {
            0
        } else {
            ((watts / maxScale) * 12.0).roundToInt().coerceIn(1, 12)
        }
        val miniSegments = if (watts <= 0.1) {
            0
        } else {
            ((watts / maxScale) * 4.0).roundToInt().coerceIn(1, 4)
        }

        return ChargingSnapshot(
            isPlugged = true,
            isCharging = isCharging,
            isFull = isFull,
            watts = watts,
            peakWatts = peakWatts,
            currentMa = currentMa,
            voltageV = effectiveVolts,
            speedTier = tier,
            plugType = plugType,
            filledSegments = segments,
            filledDialSegments = dialSegments,
            filledMiniSegments = miniSegments,
            maxScaleWatts = maxScale,
            extremeChargeEnabled = prefs.extremeChargeEnabled
        )
    }

    private fun normalizeVoltage(rawVoltage: Int): Double {
        return when {
            rawVoltage <= 0 -> 4.0
            rawVoltage > 100_000 -> rawVoltage / 1_000_000.0 // µV
            rawVoltage > 100 -> rawVoltage / 1_000.0 // standard mV (e.g., 4200 -> 4.20 V)
            else -> rawVoltage.toDouble() // V
        }
    }

    private fun classifyTier(isPlugged: Boolean, isFull: Boolean, watts: Double): SpeedTier {
        if (!isPlugged) return SpeedTier.UNPLUGGED
        if (isFull && watts < 0.5) return SpeedTier.FULL
        return when {
            watts < 5.0 -> SpeedTier.SLOW
            watts < 15.0 -> SpeedTier.NORMAL
            watts < 30.0 -> SpeedTier.FAST
            watts < 60.0 -> SpeedTier.SUPER_FAST
            else -> SpeedTier.HYPER
        }
    }
}
