package com.wattpulse.widget.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.IdRes
import androidx.core.content.ContextCompat
import com.wattpulse.widget.MainActivity
import com.wattpulse.widget.R
import com.wattpulse.widget.data.ChargingSnapshot
import com.wattpulse.widget.data.ChargingSpeedReader
import com.wattpulse.widget.data.ExtremeChargingController
import com.wattpulse.widget.data.WidgetPreferences
import com.wattpulse.widget.service.ChargingMonitorService
import com.wattpulse.widget.service.ChargingTriggerJobService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

open class ChargingWidgetProvider : AppWidgetProvider() {

    private enum class LayoutTier {
        CIRCLE_1X1,
        COMPACT_2X1,
        WIDE_3X1,
        CARD_2X2
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        ChargingTriggerJobService.schedule(context)
        val snapshot = ChargingSpeedReader.read(context)
        val default1x1 = this is ChargingWidget1x1Provider
        for (widgetId in appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, widgetId, snapshot, default1x1)
        }
        syncMonitorState(context, snapshot)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val snapshot = ChargingSpeedReader.read(context)
        val default1x1 = this is ChargingWidget1x1Provider
        updateSingleWidget(context, appWidgetManager, appWidgetId, snapshot, default1x1)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        ChargingTriggerJobService.schedule(context, forceReplace = true)
        val snapshot = ChargingSpeedReader.read(context)
        syncMonitorState(context, snapshot)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        if (!hasActiveWidgets(context)) {
            ChargingMonitorService.stop(context)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_REFRESH_WIDGET -> {
                val snapshot = ChargingSpeedReader.read(context)
                updateAllWidgets(context, snapshot)

                if (snapshot.isPlugged) {
                    val prefs = WidgetPreferences(context)
                    if (prefs.liveMonitorEnabled) {
                        ChargingMonitorService.startIfAllowed(context)
                    } else {
                        val pendingResult = goAsync()
                        CoroutineScope(Dispatchers.Default).launch {
                            try {
                                repeat(3) {
                                    delay(2000L)
                                    updateAllWidgets(context)
                                }
                            } finally {
                                pendingResult.finish()
                            }
                        }
                    }
                } else {
                    ChargingMonitorService.stop(context)
                }
            }

            ACTION_TOGGLE_EXTREME -> {
                val before = ChargingSpeedReader.read(context)
                val nowExtreme = ExtremeChargingController.toggle(context, before.isPlugged)
                val updated = ChargingSpeedReader.read(context)
                updateAllWidgets(context, updated)
                ChargingMonitorService.refreshNotificationIfRunning(context)

                val message = if (nowExtreme) {
                    if (updated.isPlugged) "⚡ Extreme Charging ON (1s Turbo)" else "⚡ Extreme Charging Armed (ON)"
                } else {
                    "Extreme Charging OFF"
                }
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
                }

                if (updated.isPlugged) {
                    if (WidgetPreferences(context).liveMonitorEnabled) {
                        ChargingMonitorService.startIfAllowed(context, fromChargerEvent = true)
                    } else {
                        val pendingResult = goAsync()
                        CoroutineScope(Dispatchers.Default).launch {
                            try {
                                repeat(3) {
                                    delay(1500L)
                                    updateAllWidgets(context)
                                }
                            } finally {
                                pendingResult.finish()
                            }
                        }
                    }
                }
            }

            ACTION_DISABLE_LIVE_STATUS -> {
                WidgetPreferences(context).liveMonitorEnabled = false
                ChargingMonitorService.stop(context)
                updateAllWidgets(context)
            }
        }
    }

    companion object {
        const val ACTION_REFRESH_WIDGET = "com.wattpulse.widget.ACTION_REFRESH_WIDGET"
        const val ACTION_TOGGLE_EXTREME = "com.wattpulse.widget.ACTION_TOGGLE_EXTREME"
        const val ACTION_DISABLE_LIVE_STATUS = "com.wattpulse.widget.ACTION_DISABLE_LIVE_STATUS"

        private val SEGMENT_IDS = intArrayOf(
            R.id.seg_1,
            R.id.seg_2,
            R.id.seg_3,
            R.id.seg_4,
            R.id.seg_5,
            R.id.seg_6,
            R.id.seg_7,
            R.id.seg_8,
            R.id.seg_9,
            R.id.seg_10
        )

        private val CIRCLE_DIAL_DRAWABLES = intArrayOf(
            R.drawable.bg_circle_dial_0,
            R.drawable.bg_circle_dial_1,
            R.drawable.bg_circle_dial_2,
            R.drawable.bg_circle_dial_3,
            R.drawable.bg_circle_dial_4,
            R.drawable.bg_circle_dial_5,
            R.drawable.bg_circle_dial_6,
            R.drawable.bg_circle_dial_7,
            R.drawable.bg_circle_dial_8,
            R.drawable.bg_circle_dial_9,
            R.drawable.bg_circle_dial_10,
            R.drawable.bg_circle_dial_11,
            R.drawable.bg_circle_dial_12
        )

        fun hasActiveWidgets(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            val wideIds = manager.getAppWidgetIds(ComponentName(context, ChargingWidgetProvider::class.java))
            val tileIds = manager.getAppWidgetIds(ComponentName(context, ChargingWidget1x1Provider::class.java))
            return wideIds.isNotEmpty() || tileIds.isNotEmpty()
        }

        fun updateAllWidgets(
            context: Context,
            snapshot: ChargingSnapshot = ChargingSpeedReader.read(context)
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val wideIds = manager.getAppWidgetIds(ComponentName(context, ChargingWidgetProvider::class.java))
            for (id in wideIds) {
                updateSingleWidget(context, manager, id, snapshot, default1x1 = false)
            }
            val tileIds = manager.getAppWidgetIds(ComponentName(context, ChargingWidget1x1Provider::class.java))
            for (id in tileIds) {
                updateSingleWidget(context, manager, id, snapshot, default1x1 = true)
            }
        }

        @DrawableRes
        fun resolveSourceIcon(snapshot: ChargingSnapshot): Int {
            return when {
                snapshot.isWireless -> R.drawable.ic_source_wireless
                snapshot.isPlugged && snapshot.extremeChargeEnabled -> R.drawable.ic_bolt_extreme
                snapshot.isPlugged -> R.drawable.ic_source_cable
                snapshot.extremeChargeEnabled -> R.drawable.ic_bolt_extreme
                else -> R.drawable.ic_bolt_idle
            }
        }

        private fun syncMonitorState(context: Context, snapshot: ChargingSnapshot) {
            val prefs = WidgetPreferences(context)
            if (snapshot.isPlugged && prefs.liveMonitorEnabled) {
                ChargingMonitorService.startIfAllowed(context)
            } else if (!snapshot.isPlugged || !prefs.liveMonitorEnabled) {
                ChargingMonitorService.stop(context)
            }
        }

        private fun updateSingleWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            snapshot: ChargingSnapshot,
            default1x1: Boolean
        ) {
            val remoteViews = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val circle1x1 = buildLayoutViews(
                    context = context,
                    layoutId = R.layout.widget_charging_1x1,
                    snapshot = snapshot,
                    tier = LayoutTier.CIRCLE_1X1
                )
                val compact = buildLayoutViews(
                    context = context,
                    layoutId = R.layout.widget_charging_compact,
                    snapshot = snapshot,
                    tier = LayoutTier.COMPACT_2X1
                )
                val wide = buildLayoutViews(
                    context = context,
                    layoutId = R.layout.widget_charging_wide,
                    snapshot = snapshot,
                    tier = LayoutTier.WIDE_3X1
                )
                val card = buildLayoutViews(
                    context = context,
                    layoutId = R.layout.widget_charging_card,
                    snapshot = snapshot,
                    tier = LayoutTier.CARD_2X2
                )
                RemoteViews(
                    mapOf(
                        SizeF(48f, 48f) to circle1x1,
                        SizeF(115f, 48f) to compact,
                        SizeF(190f, 48f) to wide,
                        SizeF(190f, 135f) to card
                    )
                )
            } else {
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val fallbackWidth = if (default1x1) 64 else 220
                val fallbackHeight = if (default1x1) 64 else 70
                val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, fallbackWidth)
                val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, fallbackHeight)
                when {
                    minWidth < 115 -> buildLayoutViews(
                        context = context,
                        layoutId = R.layout.widget_charging_1x1,
                        snapshot = snapshot,
                        tier = LayoutTier.CIRCLE_1X1
                    )
                    minWidth < 185 -> buildLayoutViews(
                        context = context,
                        layoutId = R.layout.widget_charging_compact,
                        snapshot = snapshot,
                        tier = LayoutTier.COMPACT_2X1
                    )
                    minHeight >= 135 -> buildLayoutViews(
                        context = context,
                        layoutId = R.layout.widget_charging_card,
                        snapshot = snapshot,
                        tier = LayoutTier.CARD_2X2
                    )
                    else -> buildLayoutViews(
                        context = context,
                        layoutId = R.layout.widget_charging_wide,
                        snapshot = snapshot,
                        tier = LayoutTier.WIDE_3X1
                    )
                }
            }

            appWidgetManager.updateAppWidget(appWidgetId, remoteViews)
        }

        private fun setDynamicTextColor(
            views: RemoteViews,
            @IdRes viewId: Int,
            context: Context,
            @ColorRes colorRes: Int
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                views.setColor(viewId, "setTextColor", colorRes)
            } else {
                views.setTextColor(viewId, ContextCompat.getColor(context, colorRes))
            }
        }

        private fun buildLayoutViews(
            context: Context,
            layoutId: Int,
            snapshot: ChargingSnapshot,
            tier: LayoutTier
        ): RemoteViews {
            val views = RemoteViews(context.packageName, layoutId)

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                1,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val refreshIntent = Intent(context, ChargingWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_WIDGET
                component = ComponentName(context, ChargingWidgetProvider::class.java)
                setPackage(context.packageName)
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            }
            val refreshPendingIntent = PendingIntent.getBroadcast(
                context,
                0,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // Dedicated explicit foreground broadcast for Extreme Charging toggle
            val extremeIntent = Intent(context, ChargingWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE_EXTREME
                component = ComponentName(context, ChargingWidgetProvider::class.java)
                setPackage(context.packageName)
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            }
            val extremePendingIntent = PendingIntent.getBroadcast(
                context,
                2,
                extremeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // Bind NON-OVERLAPPING touch zones so launchers NEVER swallow Extreme toggle taps
            when (tier) {
                LayoutTier.CIRCLE_1X1 -> {
                    views.setOnClickPendingIntent(R.id.dial_open_app_zone, openAppPendingIntent)
                    views.setOnClickPendingIntent(R.id.bolt_badge, openAppPendingIntent)
                }
                LayoutTier.COMPACT_2X1 -> {
                    views.setOnClickPendingIntent(R.id.widget_main_zone, refreshPendingIntent)
                    views.setOnClickPendingIntent(R.id.bolt_badge, openAppPendingIntent)
                }
                LayoutTier.WIDE_3X1 -> {
                    views.setOnClickPendingIntent(R.id.widget_main_zone, refreshPendingIntent)
                    views.setOnClickPendingIntent(R.id.widget_footer_zone, refreshPendingIntent)
                    views.setOnClickPendingIntent(R.id.bolt_badge, openAppPendingIntent)
                }
                LayoutTier.CARD_2X2 -> {
                    views.setOnClickPendingIntent(R.id.widget_main_zone, refreshPendingIntent)
                    views.setOnClickPendingIntent(R.id.bolt_badge, openAppPendingIntent)
                }
            }
            views.setOnClickPendingIntent(R.id.btn_extreme_hitbox, extremePendingIntent)
            views.setOnClickPendingIntent(R.id.btn_extreme_toggle, extremePendingIntent)

            // Hero Wattage
            val wattsText = if (tier == LayoutTier.CIRCLE_1X1) {
                snapshot.formattedCompactWattsNumber
            } else {
                snapshot.formattedWattsNumber
            }
            views.setTextViewText(R.id.txt_watts_value, wattsText)
            setDynamicTextColor(views, R.id.txt_watts_value, context, R.color.widget_text_primary)

            // Source Icon Badge (Wireless Waves vs Cable Plug vs Extreme Twin-Bolt)
            val activeBadgeRes = if (tier == LayoutTier.CIRCLE_1X1) {
                R.drawable.bg_circle_bolt_active
            } else {
                R.drawable.bg_bolt_badge_active
            }
            val idleBadgeRes = if (tier == LayoutTier.CIRCLE_1X1) {
                R.drawable.bg_circle_bolt_idle
            } else {
                R.drawable.bg_bolt_badge_idle
            }
            val highlightBolt = snapshot.isPlugged || snapshot.extremeChargeEnabled
            views.setInt(
                R.id.bolt_badge,
                "setBackgroundResource",
                if (highlightBolt) activeBadgeRes else idleBadgeRes
            )
            views.setImageViewResource(R.id.bolt_icon, resolveSourceIcon(snapshot))

            // Extreme Toggle Pill background
            views.setInt(
                R.id.btn_extreme_toggle,
                "setBackgroundResource",
                if (snapshot.extremeChargeEnabled) R.drawable.bg_extreme_pill_on else R.drawable.bg_extreme_pill_off
            )

            when (tier) {
                LayoutTier.CIRCLE_1X1 -> {
                    val dialIdx = if (snapshot.isPlugged) {
                        snapshot.filledDialSegments.coerceIn(0, 12)
                    } else {
                        0
                    }
                    views.setImageViewResource(R.id.circle_dial_bg, CIRCLE_DIAL_DRAWABLES[dialIdx])
                    views.setViewVisibility(
                        R.id.circle_extreme_ring,
                        if (snapshot.extremeChargeEnabled) View.VISIBLE else View.GONE
                    )

                    // Source + Time-to-Full sub-line inside circular dial (e.g. "Qi 38m" or "⚡ 24m")
                    views.setTextViewText(R.id.txt_eta, snapshot.formattedCircleSubline)
                    setDynamicTextColor(
                        views,
                        R.id.txt_eta,
                        context,
                        if (snapshot.isPlugged) R.color.widget_accent_primary else R.color.widget_text_secondary
                    )

                    views.setTextViewText(
                        R.id.btn_extreme_toggle,
                        if (snapshot.extremeChargeEnabled) "MAX W" else "⚡ W"
                    )
                    setDynamicTextColor(
                        views,
                        R.id.btn_extreme_toggle,
                        context,
                        when {
                            snapshot.extremeChargeEnabled -> R.color.widget_on_accent_container
                            snapshot.isPlugged -> R.color.widget_accent_primary
                            else -> R.color.widget_text_secondary
                        }
                    )
                }

                LayoutTier.COMPACT_2X1 -> {
                    setDynamicTextColor(
                        views,
                        R.id.txt_watts_unit,
                        context,
                        if (snapshot.isPlugged) R.color.widget_accent_primary else R.color.widget_text_secondary
                    )
                    // Shows "Wireless · 38m" or "Cable · 24m"
                    views.setTextViewText(R.id.txt_tier_badge, snapshot.formattedCompactSourceAndEta)
                    setDynamicTextColor(
                        views,
                        R.id.txt_tier_badge,
                        context,
                        if (snapshot.isPlugged) R.color.widget_accent_primary else R.color.widget_text_secondary
                    )
                    views.setTextViewText(
                        R.id.btn_extreme_toggle,
                        if (snapshot.extremeChargeEnabled) "MAX" else "⚡"
                    )
                    setDynamicTextColor(
                        views,
                        R.id.btn_extreme_toggle,
                        context,
                        if (snapshot.extremeChargeEnabled) R.color.widget_on_accent_container else R.color.widget_text_secondary
                    )
                }

                LayoutTier.WIDE_3X1,
                LayoutTier.CARD_2X2 -> {
                    setDynamicTextColor(
                        views,
                        R.id.txt_watts_unit,
                        context,
                        if (snapshot.isPlugged) R.color.widget_accent_primary else R.color.widget_text_secondary
                    )
                    views.setTextViewText(
                        R.id.btn_extreme_toggle,
                        if (snapshot.extremeChargeEnabled) "⚡ Extreme" else "⚡ Boost"
                    )
                    setDynamicTextColor(
                        views,
                        R.id.btn_extreme_toggle,
                        context,
                        if (snapshot.extremeChargeEnabled) R.color.widget_on_accent_container else R.color.widget_text_secondary
                    )

                    // Shows "Wireless · Fast" or "Cable · Super Fast"
                    views.setTextViewText(R.id.txt_tier_badge, snapshot.formattedSourceAndTier)
                    views.setInt(
                        R.id.txt_tier_badge,
                        "setBackgroundResource",
                        if (snapshot.isPlugged) R.drawable.bg_tier_pill_active else R.drawable.bg_tier_pill_idle
                    )
                    setDynamicTextColor(
                        views,
                        R.id.txt_tier_badge,
                        context,
                        if (snapshot.isPlugged) R.color.widget_on_accent_container else R.color.widget_text_secondary
                    )

                    for (index in SEGMENT_IDS.indices) {
                        val segmentNumber = index + 1
                        val drawableRes = when {
                            !snapshot.isPlugged || segmentNumber > snapshot.filledSegments ->
                                R.drawable.bg_segment_inactive
                            segmentNumber >= 8 || snapshot.extremeChargeEnabled ->
                                R.drawable.bg_segment_high
                            else ->
                                R.drawable.bg_segment_active
                        }
                        views.setImageViewResource(SEGMENT_IDS[index], drawableRes)
                    }

                    views.setTextViewText(R.id.txt_electrical, snapshot.formattedElectricalLine)
                    setDynamicTextColor(views, R.id.txt_electrical, context, R.color.widget_text_secondary)

                    // Highlighted Time-to-Full Pill ("Full in 24m" / "Charged · 100%" / "Standby · 76%")
                    views.setTextViewText(R.id.txt_eta, snapshot.formattedEtaBadge)
                    views.setInt(
                        R.id.txt_eta,
                        "setBackgroundResource",
                        if (snapshot.isPlugged) R.drawable.bg_eta_pill else R.drawable.bg_tier_pill_idle
                    )
                    setDynamicTextColor(
                        views,
                        R.id.txt_eta,
                        context,
                        if (snapshot.isPlugged) R.color.widget_on_accent_container else R.color.widget_text_secondary
                    )

                    if (tier == LayoutTier.CARD_2X2) {
                        val cardSideText = if (snapshot.isPlugged && snapshot.peakWatts > 0.05) {
                            "${snapshot.batteryPercent}%\nPeak ${snapshot.formattedPeak}"
                        } else {
                            "${snapshot.batteryPercent}%"
                        }
                        views.setTextViewText(R.id.txt_peak, cardSideText)
                        setDynamicTextColor(views, R.id.txt_peak, context, R.color.widget_text_secondary)
                    }
                }
            }

            return views
        }
    }
}
