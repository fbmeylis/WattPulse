package com.wattpulse.widget.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.widget.RemoteViews
import androidx.annotation.ColorRes
import androidx.annotation.IdRes
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.wattpulse.widget.MainActivity
import com.wattpulse.widget.R
import com.wattpulse.widget.data.ChargingSnapshot
import com.wattpulse.widget.data.ChargingSpeedReader
import com.wattpulse.widget.data.ExtremeChargingController
import com.wattpulse.widget.data.PlugType
import com.wattpulse.widget.data.SpeedTier
import com.wattpulse.widget.data.WidgetPreferences
import com.wattpulse.widget.widget.ChargingWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class ChargingMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pollingJob: Job? = null
    private var receiverRegistered = false

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_DISCONNECTED -> {
                    ExtremeChargingController.onPowerDisconnected(context)
                    WidgetPreferences(context).resetSessionPeak()
                    ChargingWidgetProvider.updateAllWidgets(context)
                    ChargingTriggerJobService.schedule(context, forceReplace = true)
                    stopSelf()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    stopPolling()
                }
                Intent.ACTION_SCREEN_ON -> {
                    refreshOnceAndSyncNotification()
                    startPolling()
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    if (isScreenInteractive()) {
                        val snapshot = ChargingSpeedReader.read(context)
                        ChargingWidgetProvider.updateAllWidgets(context, snapshot)
                        if (snapshot.isPlugged && WidgetPreferences(context).liveMonitorEnabled) {
                            updateNotification(snapshot)
                        }
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel(this)
        val initialSnapshot = ChargingSpeedReader.read(this)
        startForegroundCompat(buildChargingNotification(this, initialSnapshot, ongoing = true))
        registerDynamicReceivers()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = WidgetPreferences(this)
        val fromChargerEvent = intent?.getBooleanExtra(EXTRA_FROM_CHARGER_EVENT, false) ?: false
        val snapshot = ChargingSpeedReader.read(this)
        ChargingWidgetProvider.updateAllWidgets(this, snapshot)

        if (!prefs.liveMonitorEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }

        // Cancel any standalone preview banner if real live charging is active
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(PREVIEW_NOTIFICATION_ID)

        if (!snapshot.isPlugged) {
            if (fromChargerEvent) {
                // Grace period while USB-PD / QC / Qi negotiates EXTRA_PLUGGED after plug-in
                startChargerHandshakeRetry()
                return START_STICKY
            }
            stopSelf()
            return START_NOT_STICKY
        }

        updateNotification(snapshot)
        if (isScreenInteractive()) {
            startPolling()
        }
        return START_STICKY
    }

    private fun startChargerHandshakeRetry() {
        pollingJob?.cancel()
        pollingJob = serviceScope.launch {
            var connected = false
            for (attempt in 1..12) {
                delay(500L)
                if (!WidgetPreferences(this@ChargingMonitorService).liveMonitorEnabled) {
                    stopSelf()
                    return@launch
                }
                val snap = refreshOnceAndSyncNotification()
                if (snap.isPlugged) {
                    connected = true
                    break
                }
            }
            if (connected) {
                if (isScreenInteractive()) {
                    pollingJob = null
                    startPolling()
                }
            } else {
                ChargingTriggerJobService.schedule(this@ChargingMonitorService, forceReplace = true)
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        stopPolling()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(stateReceiver) }
            receiverRegistered = false
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startPolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = serviceScope.launch {
            while (isActive) {
                if (!WidgetPreferences(this@ChargingMonitorService).liveMonitorEnabled) {
                    stopSelf()
                    break
                }
                val snapshot = refreshOnceAndSyncNotification()
                if (!snapshot.isPlugged) {
                    stopSelf()
                    break
                }
                val intervalMs = if (snapshot.extremeChargeEnabled) {
                    TURBO_SAMPLE_INTERVAL_MS
                } else {
                    SAMPLE_INTERVAL_MS
                }
                delay(intervalMs)
            }
        }
    }

    private fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private fun refreshOnceAndSyncNotification(): ChargingSnapshot {
        val snapshot = ChargingSpeedReader.read(this)
        ChargingWidgetProvider.updateAllWidgets(this, snapshot)
        if (snapshot.isPlugged && WidgetPreferences(this).liveMonitorEnabled) {
            updateNotification(snapshot)
        }
        return snapshot
    }

    private fun isScreenInteractive(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isInteractive
    }

    private fun registerDynamicReceivers() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            stateReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(snapshot: ChargingSnapshot) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildChargingNotification(this, snapshot, ongoing = true))
    }

    companion object {
        private const val CHANNEL_ID = "wattpulse_live_monitor"
        private const val NOTIFICATION_ID = 1042
        private const val PREVIEW_NOTIFICATION_ID = 1043
        private const val SAMPLE_INTERVAL_MS = 2000L
        private const val TURBO_SAMPLE_INTERVAL_MS = 1000L
        const val EXTRA_FROM_CHARGER_EVENT = "extra_from_charger_event"

        private val NOTIF_SEGMENT_IDS = intArrayOf(
            R.id.nseg_1,
            R.id.nseg_2,
            R.id.nseg_3,
            R.id.nseg_4,
            R.id.nseg_5,
            R.id.nseg_6,
            R.id.nseg_7,
            R.id.nseg_8,
            R.id.nseg_9,
            R.id.nseg_10
        )

        fun startIfAllowed(context: Context, fromChargerEvent: Boolean = false) {
            if (!WidgetPreferences(context).liveMonitorEnabled) return
            runCatching {
                val intent = Intent(context, ChargingMonitorService::class.java).apply {
                    putExtra(EXTRA_FROM_CHARGER_EVENT, fromChargerEvent)
                }
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, ChargingMonitorService::class.java))
            }
            cancelAllNotifications(context)
        }

        fun cancelAllNotifications(context: Context) {
            runCatching {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.cancel(NOTIFICATION_ID)
                manager.cancel(PREVIEW_NOTIFICATION_ID)
            }
        }

        fun refreshNotificationIfRunning(context: Context) {
            val prefs = WidgetPreferences(context)
            if (!prefs.liveMonitorEnabled) {
                stop(context)
                return
            }
            val snapshot = ChargingSpeedReader.read(context)
            if (snapshot.isPlugged) {
                startIfAllowed(context)
            }
        }

        /**
         * Posts a live preview of the custom Material You charging notification in the shade
         * (using real battery data if plugged in, or a realistic demo snapshot if unplugged)
         * so the user can inspect and test the notification design anytime.
         */
        fun postPreviewNotification(context: Context) {
            ensureNotificationChannel(context)
            val real = ChargingSpeedReader.read(context)
            val displaySnapshot = if (real.isPlugged) {
                real
            } else {
                val prefs = WidgetPreferences(context)
                val demoWatts = (prefs.maxWattScale * 0.72).coerceIn(12.0, 120.0)
                ChargingSnapshot(
                    isPlugged = true,
                    isCharging = true,
                    isFull = false,
                    batteryPercent = real.batteryPercent.coerceIn(15, 92),
                    minutesToFull = 26,
                    watts = demoWatts,
                    peakWatts = demoWatts * 1.06,
                    currentMa = ((demoWatts / 4.42) * 1000.0).roundToInt(),
                    voltageV = 4.42,
                    speedTier = if (demoWatts >= 30.0) SpeedTier.SUPER_FAST else SpeedTier.FAST,
                    plugType = PlugType.AC,
                    filledSegments = 7,
                    filledDialSegments = 9,
                    filledMiniSegments = 3,
                    maxScaleWatts = prefs.maxWattScale,
                    extremeChargeEnabled = prefs.extremeChargeEnabled
                )
            }

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val targetId = if (real.isPlugged && WidgetPreferences(context).liveMonitorEnabled) {
                NOTIFICATION_ID
            } else {
                PREVIEW_NOTIFICATION_ID
            }
            val isOngoing = real.isPlugged && WidgetPreferences(context).liveMonitorEnabled
            manager.notify(
                targetId,
                buildChargingNotification(
                    context = context,
                    snapshot = displaySnapshot,
                    ongoing = isOngoing,
                    isDemoPreview = !real.isPlugged
                )
            )
        }

        private fun ensureNotificationChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.monitor_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Live Material You charging speed gauge and status while plugged in."
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            manager.createNotificationChannel(channel)
        }

        private fun setDynamicNotifColor(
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

        fun buildChargingNotification(
            context: Context,
            snapshot: ChargingSnapshot,
            ongoing: Boolean,
            isDemoPreview: Boolean = false
        ): Notification {
            val prefs = WidgetPreferences(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // Quick Action 1: Toggle Extreme Charge Mode right from notification / lock screen
            val extremeIntent = Intent(context, ChargingWidgetProvider::class.java).apply {
                action = ChargingWidgetProvider.ACTION_TOGGLE_EXTREME
            }
            val extremePendingIntent = PendingIntent.getBroadcast(
                context,
                10,
                extremeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val extremeActionLabel = if (snapshot.extremeChargeEnabled) {
                "⚡ Extreme: ON"
            } else {
                "⚡ Boost Charge"
            }

            // Quick Action 2: One-tap Disable Live Status directly from notification shade
            val disableIntent = Intent(context, ChargingWidgetProvider::class.java).apply {
                action = ChargingWidgetProvider.ACTION_DISABLE_LIVE_STATUS
            }
            val disablePendingIntent = PendingIntent.getBroadcast(
                context,
                11,
                disableIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val tierLabel = if (snapshot.extremeChargeEnabled) {
                "${snapshot.sourceBadgeLabel} · ⚡"
            } else {
                snapshot.formattedSourceAndTier
            }
            val demoPrefix = if (isDemoPreview) "[Preview] " else ""
            val fallbackTitle = "$demoPrefix${snapshot.formattedWattsWithUnit} · $tierLabel · ${snapshot.formattedEtaBadge}"
            val fallbackSubtitle = if (snapshot.peakWatts > 0.05) {
                "${snapshot.formattedElectricalLine} · ${snapshot.batteryPercent}% · Peak ${snapshot.formattedPeak}"
            } else {
                "${snapshot.formattedElectricalLine} · ${snapshot.batteryPercent}%"
            }
            val headerSubText = if (snapshot.isPlugged) {
                "${snapshot.sourceBadgeLabel} · ${snapshot.formattedEtaShort}"
            } else {
                "${snapshot.batteryPercent}%"
            }

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(ChargingWidgetProvider.resolveSourceIcon(snapshot))
                .setContentTitle(fallbackTitle)
                .setContentText(fallbackSubtitle)
                .setSubText(headerSubText)
                .setContentIntent(openPendingIntent)
                .setOngoing(ongoing)
                .setAutoCancel(!ongoing)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .addAction(R.drawable.ic_bolt_active, extremeActionLabel, extremePendingIntent)
                .addAction(0, "Turn Off Live Status", disablePendingIntent)

            if (prefs.richNotificationDesign) {
                val collapsed = buildCustomNotificationViews(
                    context = context,
                    layoutId = R.layout.notification_live_charging_collapsed,
                    snapshot = snapshot,
                    tierLabel = tierLabel,
                    isExpanded = false,
                    isDemoPreview = isDemoPreview
                )
                val expanded = buildCustomNotificationViews(
                    context = context,
                    layoutId = R.layout.notification_live_charging_expanded,
                    snapshot = snapshot,
                    tierLabel = tierLabel,
                    isExpanded = true,
                    isDemoPreview = isDemoPreview
                )
                builder
                    .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                    .setCustomContentView(collapsed)
                    .setCustomBigContentView(expanded)
            } else {
                val maxProgress = (snapshot.maxScaleWatts * 10f).roundToInt().coerceAtLeast(100)
                val currentProgress = (snapshot.watts * 10.0).roundToInt().coerceIn(0, maxProgress)
                builder.setProgress(maxProgress, currentProgress, false)
            }

            return builder.build()
        }

        private fun buildCustomNotificationViews(
            context: Context,
            layoutId: Int,
            snapshot: ChargingSnapshot,
            tierLabel: String,
            isExpanded: Boolean,
            isDemoPreview: Boolean
        ): RemoteViews {
            val views = RemoteViews(context.packageName, layoutId)

            views.setTextViewText(R.id.notif_watts_value, snapshot.formattedWattsNumber)
            setDynamicNotifColor(views, R.id.notif_watts_value, context, R.color.widget_text_primary)
            setDynamicNotifColor(
                views,
                R.id.notif_watts_unit,
                context,
                if (snapshot.isPlugged) R.color.widget_accent_primary else R.color.widget_text_secondary
            )

            val badgeText = if (isExpanded) {
                tierLabel
            } else if (snapshot.extremeChargeEnabled) {
                "${snapshot.sourceBadgeLabel} ⚡"
            } else {
                snapshot.sourceBadgeLabel
            }
            views.setTextViewText(R.id.notif_tier_badge, badgeText)
            views.setInt(
                R.id.notif_tier_badge,
                "setBackgroundResource",
                when {
                    snapshot.extremeChargeEnabled -> R.drawable.bg_extreme_pill_on
                    snapshot.isPlugged -> R.drawable.bg_tier_pill_active
                    else -> R.drawable.bg_tier_pill_idle
                }
            )
            setDynamicNotifColor(
                views,
                R.id.notif_tier_badge,
                context,
                if (snapshot.isPlugged || snapshot.extremeChargeEnabled) {
                    R.color.widget_on_accent_container
                } else {
                    R.color.widget_text_secondary
                }
            )

            for (index in NOTIF_SEGMENT_IDS.indices) {
                val segNum = index + 1
                val drawableRes = when {
                    !snapshot.isPlugged || segNum > snapshot.filledSegments ->
                        R.drawable.bg_segment_inactive
                    segNum >= 8 || snapshot.extremeChargeEnabled ->
                        R.drawable.bg_segment_high
                    else ->
                        R.drawable.bg_segment_active
                }
                views.setImageViewResource(NOTIF_SEGMENT_IDS[index], drawableRes)
            }

            val elecLine = if (isExpanded && snapshot.isPlugged) {
                val plugTag = if (isDemoPreview) "${snapshot.plugType.label} · Preview" else snapshot.plugType.label
                "$plugTag · ${String.format("%,d mA · %.2f V", snapshot.currentMa, snapshot.voltageV)}"
            } else if (snapshot.isPlugged) {
                val suffix = if (isDemoPreview) " · Preview" else ""
                "${snapshot.sourceBadgeLabel} · ${snapshot.formattedEtaBadge} (${snapshot.batteryPercent}%)$suffix"
            } else {
                snapshot.formattedElectricalLine
            }
            views.setTextViewText(R.id.notif_electrical, elecLine)
            setDynamicNotifColor(views, R.id.notif_electrical, context, R.color.widget_text_secondary)

            if (isExpanded) {
                views.setTextViewText(R.id.notif_eta_badge, snapshot.formattedEtaBadge)
                views.setInt(
                    R.id.notif_eta_badge,
                    "setBackgroundResource",
                    if (snapshot.isPlugged) R.drawable.bg_eta_pill else R.drawable.bg_tier_pill_idle
                )
                setDynamicNotifColor(
                    views,
                    R.id.notif_eta_badge,
                    context,
                    if (snapshot.isPlugged) R.color.widget_on_accent_container else R.color.widget_text_secondary
                )

                views.setInt(
                    R.id.notif_bolt_badge,
                    "setBackgroundResource",
                    if (snapshot.isPlugged || snapshot.extremeChargeEnabled) {
                        R.drawable.bg_bolt_badge_active
                    } else {
                        R.drawable.bg_bolt_badge_idle
                    }
                )
                views.setImageViewResource(
                    R.id.notif_bolt_icon,
                    ChargingWidgetProvider.resolveSourceIcon(snapshot)
                )
                val peakText = if (snapshot.isPlugged && snapshot.peakWatts > 0.05) {
                    "${snapshot.batteryPercent}% · Peak ${snapshot.formattedPeak}"
                } else {
                    "${snapshot.batteryPercent}%"
                }
                views.setTextViewText(R.id.notif_peak, peakText)
                setDynamicNotifColor(views, R.id.notif_peak, context, R.color.widget_text_primary)
            }

            return views
        }
    }
}
