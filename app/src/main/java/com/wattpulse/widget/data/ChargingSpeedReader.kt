package com.wattpulse.widget.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import kotlin.math.abs
import kotlin.math.roundToInt

enum class SpeedTier(val label: String, val shortLabel: String) {
    UNPLUGGED("Unplugged", "IDLE"),
    FULL("Charged", "FULL"),
    SLOW("Slow", "SLOW"),
    NORMAL("Charging", "STD"),
    FAST("Fast", "FAST"),
    SUPER_FAST("Super Fast", "SUPER"),
    HYPER("Hyper", "HYPER")
}

enum class PlugType(
    val label: String,
    val shortSource: String,
    val isWireless: Boolean
) {
    NONE("Unplugged", "Idle", false),
    AC("Cable (AC)", "Cable", false),
    USB("Cable (USB)", "Cable", false),
    WIRELESS("Wireless Qi", "Wireless", true),
    DOCK("Wireless / Dock", "Dock", true)
}

data class ChargingSnapshot(
    val isPlugged: Boolean,
    val isCharging: Boolean,
    val isFull: Boolean,
    val batteryPercent: Int,
    val minutesToFull: Int?,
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
    val isWireless: Boolean
        get() = isPlugged && plugType.isWireless

    val sourceBadgeLabel: String
        get() = when {
            !isPlugged -> "Unplugged"
            isWireless -> "Wireless"
            else -> "Cable"
        }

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

    /**
     * Short duration string e.g. "28m", "1h 14m", "Full", or "—".
     */
    val formattedEtaShort: String
        get() {
            if (!isPlugged) return "—"
            if (isFull || batteryPercent >= 100) return "Full"
            val mins = minutesToFull ?: return "…"
            if (mins <= 1) return "<1m"
            val h = mins / 60
            val m = mins % 60
            return when {
                h <= 0 -> "${m}m"
                m == 0 -> "${h}h"
                else -> "${h}h ${m}m"
            }
        }

    /**
     * Expressive ETA badge text for 3x1, 2x2, and Live Notification e.g. "Full in 28m" or "Charged 100%".
     */
    val formattedEtaBadge: String
        get() {
            if (!isPlugged) return "Standby · $batteryPercent%"
            if (isFull || batteryPercent >= 100) return "Charged · 100%"
            val mins = minutesToFull ?: return "Calculating… · $batteryPercent%"
            return "Full in $formattedEtaShort"
        }

    /**
     * Ultra-compact sub-line inside the 1x1 Circular Dial e.g. "Qi · 38m" or "Cable · 24m".
     */
    val formattedCircleSubline: String
        get() {
            if (!isPlugged) return "$batteryPercent%"
            val src = if (isWireless) "Qi" else "⚡"
            return "$src $formattedEtaShort"
        }

    /**
     * Compact 2x1 subtitle showing connection type + time to full e.g. "Wireless · 38m" or "Cable · 24m".
     */
    val formattedCompactSourceAndEta: String
        get() {
            if (!isPlugged) return "Idle · $batteryPercent%"
            if (isFull || batteryPercent >= 100) return "$sourceBadgeLabel · Full"
            return "$sourceBadgeLabel · $formattedEtaShort"
        }

    /**
     * Combined source + tier pill e.g. "Wireless · Fast" or "Cable · Super Fast".
     */
    val formattedSourceAndTier: String
        get() {
            if (!isPlugged) return "Unplugged"
            return "$sourceBadgeLabel · ${speedTier.label}"
        }

    val formattedElectricalLine: String
        get() = if (!isPlugged) {
            "Plug in cable or wireless pad"
        } else {
            String.format("%s · %,d mA · %.2f V", sourceBadgeLabel, currentMa, voltageV)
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

        val level = stickyIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = stickyIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPercent = if (level >= 0 && scale > 0) {
            ((level * 100f) / scale).roundToInt().coerceIn(0, 100)
        } else {
            50
        }

        val pluggedRaw = stickyIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isPlugged = pluggedRaw != 0
        val isFull = isPlugged && (status == BatteryManager.BATTERY_STATUS_FULL || batteryPercent >= 100)
        val isCharging = isPlugged && (
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            )

        // Bitmask-safe detection: check WIRELESS first so Qi / Qi2 pads never get masked by combined flags
        val plugType = when {
            (pluggedRaw and BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0 -> PlugType.WIRELESS
            (pluggedRaw and BatteryManager.BATTERY_PLUGGED_AC) != 0 -> PlugType.AC
            (pluggedRaw and BatteryManager.BATTERY_PLUGGED_USB) != 0 -> PlugType.USB
            (pluggedRaw and BatteryManager.BATTERY_PLUGGED_DOCK) != 0 -> PlugType.DOCK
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
                batteryPercent = batteryPercent,
                minutesToFull = null,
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

        val rawCurrentNow = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        var validCurrent = if (rawCurrentNow == Int.MIN_VALUE) 0 else rawCurrentNow

        // Wireless Qi coils occasionally pulse 0 on CURRENT_NOW for a brief instant; fall back to CURRENT_AVERAGE
        if (validCurrent == 0 && plugType.isWireless) {
            val avg = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
            if (avg != Int.MIN_VALUE) {
                validCurrent = avg
            }
        }

        // When plugged in (cable or wireless) and charging, OEM kernels vary in + vs - sign convention
        val magnitude = if (status == BatteryManager.BATTERY_STATUS_CHARGING || plugType.isWireless) {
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

        val rawWatts = if (isFull && ampsSingleCell < 0.08) {
            0.0
        } else if (prefs.dualCellBattery && baseVolts >= 6.0) {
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

        val minutesToFull = estimateMinutesToFull(
            context = context,
            batteryManager = batteryManager,
            batteryPercent = batteryPercent,
            isFull = isFull,
            currentMa = currentMa
        )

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
            batteryPercent = batteryPercent,
            minutesToFull = minutesToFull,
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

    /**
     * Estimates minutes until 100% full at the current live charging speed, combining the
     * hardware coulomb counter (`BATTERY_PROPERTY_CHARGE_COUNTER` / `PowerProfile` capacity)
     * with live `currentMa` (including CV-phase taper modeling above 80%), and falling back to
     * Android's `computeChargeTimeRemaining()` when instantaneous current is settling.
     */
    private fun estimateMinutesToFull(
        context: Context,
        batteryManager: BatteryManager,
        batteryPercent: Int,
        isFull: Boolean,
        currentMa: Int
    ): Int? {
        if (isFull || batteryPercent >= 100) return 0

        if (currentMa >= 100) {
            val chargeCounterUah = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            val remainingMah = if (chargeCounterUah > 50_000 && batteryPercent in 5..99) {
                val currentMah = chargeCounterUah / 1000.0
                val estimatedTotalMah = (currentMah / (batteryPercent / 100.0)).coerceIn(2000.0, 16000.0)
                (estimatedTotalMah - currentMah).coerceAtLeast(20.0)
            } else {
                val totalMah = readDeviceDesignCapacityMah(context)
                totalMah * ((100 - batteryPercent) / 100.0)
            }

            // Account for CC -> CV constant-voltage taper as the cell approaches 100%
            val cvTaperFactor = when {
                batteryPercent >= 90 -> 1.35
                batteryPercent >= 80 -> 1.22
                else -> 1.12
            }
            val hours = (remainingMah / currentMa.toDouble()) * cvTaperFactor
            val mins = (hours * 60.0).roundToInt()
            if (mins in 1..1440) {
                return mins
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val osRemainingMs = batteryManager.computeChargeTimeRemaining()
            if (osRemainingMs > 0L) {
                return ((osRemainingMs / 60_000.0).roundToInt()).coerceIn(1, 1440)
            }
        }

        return null
    }

    private fun readDeviceDesignCapacityMah(context: Context): Double {
        return runCatching {
            val powerProfileClass = Class.forName("com.android.internal.os.PowerProfile")
            val instance = powerProfileClass.getConstructor(Context::class.java).newInstance(context)
            val cap = powerProfileClass.getMethod("getBatteryCapacity").invoke(instance) as Double
            if (cap in 1500.0..20000.0) cap else 4800.0
        }.getOrDefault(4800.0)
    }

    private fun normalizeVoltage(rawVoltage: Int): Double {
        return when {
            rawVoltage <= 0 -> 4.0
            rawVoltage > 100_000 -> rawVoltage / 1_000_000.0
            rawVoltage > 100 -> rawVoltage / 1_000.0
            else -> rawVoltage.toDouble()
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
