package com.wattpulse.widget.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.ColorRes
import androidx.annotation.IdRes
import androidx.core.content.ContextCompat
import com.wattpulse.widget.MainActivity
import com.wattpulse.widget.R
import com.wattpulse.widget.data.ChargingSnapshot
import com.wattpulse.widget.data.ChargingSpeedReader
import com.wattpulse.widget.data.WidgetPreferences
import com.wattpulse.widget.service.ChargingMonitorService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

open class ChargingWidgetProvider : AppWidgetProvider() {

    private enum class LayoutTier {
        TILE_1X1,
        COMPACT_2X1,
        WIDE_3X1,
        CARD_2X2
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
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
        if (intent.action == ACTION_REFRESH_WIDGET) {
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
    }

    companion object {
        const val ACTION_REFRESH_WIDGET = "com.wattpulse.widget.ACTION_REFRESH_WIDGET"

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

        private val MINI_SEGMENT_IDS = intArrayOf(
            R.id.mini_seg_1,
            R.id.mini_seg_2,
            R.id.mini_seg_3,
            R.id.mini_seg_4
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

        private fun syncMonitorState(context: Context, snapshot: ChargingSnapshot) {
            if (snapshot.isPlugged && hasActiveWidgets(context) && WidgetPreferences(context).liveMonitorEnabled) {
                ChargingMonitorService.startIfAllowed(context)
            } else if (!snapshot.isPlugged) {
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
                val tile1x1 = buildLayoutViews(
                    context = context,
                    layoutId = R.layout.widget_charging_1x1,
                    snapshot = snapshot,
                    tier = LayoutTier.TILE_1X1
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
                        SizeF(48f, 48f) to tile1x1,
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
                        tier = LayoutTier.TILE_1X1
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
                // Passes resource ID directly to the Launcher so Material You wallpaper palettes,
                // LocalWallpaperColors, and Dark/Light theme flips resolve live without stale ARGB ints.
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

            val refreshIntent = Intent(context, ChargingWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_WIDGET
            }
            val refreshPendingIntent = PendingIntent.getBroadcast(
                context,
                0,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, refreshPendingIntent)

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                1,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.bolt_badge, openAppPendingIntent)

            // Hero Wattage
            val wattsText = if (tier == LayoutTier.TILE_1X1) {
                snapshot.formattedCompactWattsNumber
            } else {
                snapshot.formattedWattsNumber
            }
            views.setTextViewText(R.id.txt_watts_value, wattsText)
            setDynamicTextColor(views, R.id.txt_watts_value, context, R.color.widget_text_primary)
            setDynamicTextColor(
                views,
                R.id.txt_watts_unit,
                context,
                if (snapshot.isPlugged) R.color.widget_accent_primary else R.color.widget_text_secondary
            )

            // Bolt badge styling
            val activeBadgeRes = if (tier == LayoutTier.TILE_1X1) {
                R.drawable.bg_mini_bolt_active
            } else {
                R.drawable.bg_bolt_badge_active
            }
            val idleBadgeRes = if (tier == LayoutTier.TILE_1X1) {
                R.drawable.bg_mini_bolt_idle
            } else {
                R.drawable.bg_bolt_badge_idle
            }
            views.setInt(
                R.id.bolt_badge,
                "setBackgroundResource",
                if (snapshot.isPlugged) activeBadgeRes else idleBadgeRes
            )
            views.setImageViewResource(
                R.id.bolt_icon,
                if (snapshot.isPlugged) R.drawable.ic_bolt_active else R.drawable.ic_bolt_idle
            )

            when (tier) {
                LayoutTier.TILE_1X1 -> {
                    for (index in MINI_SEGMENT_IDS.indices) {
                        val segmentNumber = index + 1
                        val drawableRes = when {
                            !snapshot.isPlugged || segmentNumber > snapshot.filledMiniSegments ->
                                R.drawable.bg_segment_inactive
                            segmentNumber == 4 ->
                                R.drawable.bg_segment_high
                            else ->
                                R.drawable.bg_segment_active
                        }
                        views.setImageViewResource(MINI_SEGMENT_IDS[index], drawableRes)
                    }
                }
                LayoutTier.COMPACT_2X1 -> {
                    views.setTextViewText(R.id.txt_tier_badge, snapshot.speedTier.shortLabel)
                    setDynamicTextColor(
                        views,
                        R.id.txt_tier_badge,
                        context,
                        if (snapshot.isPlugged) R.color.widget_accent_primary else R.color.widget_text_secondary
                    )
                }
                LayoutTier.WIDE_3X1,
                LayoutTier.CARD_2X2 -> {
                    views.setTextViewText(R.id.txt_tier_badge, snapshot.speedTier.label)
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
                            segmentNumber >= 8 ->
                                R.drawable.bg_segment_high
                            else ->
                                R.drawable.bg_segment_active
                        }
                        views.setImageViewResource(SEGMENT_IDS[index], drawableRes)
                    }

                    views.setTextViewText(R.id.txt_electrical, snapshot.formattedElectricalLine)
                    setDynamicTextColor(views, R.id.txt_electrical, context, R.color.widget_text_secondary)

                    val peakLabel = if (snapshot.isPlugged && snapshot.peakWatts > 0.05) {
                        "Peak ${snapshot.formattedPeak}"
                    } else {
                        ""
                    }
                    views.setTextViewText(R.id.txt_peak, peakLabel)
                    setDynamicTextColor(
                        views,
                        R.id.txt_peak,
                        context,
                        if (tier == LayoutTier.CARD_2X2) R.color.widget_text_primary else R.color.widget_text_secondary
                    )
                }
            }

            return views
        }
    }
}
