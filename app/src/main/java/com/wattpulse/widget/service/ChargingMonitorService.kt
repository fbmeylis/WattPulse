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
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.wattpulse.widget.MainActivity
import com.wattpulse.widget.R
import com.wattpulse.widget.data.ChargingSnapshot
import com.wattpulse.widget.data.ChargingSpeedReader
import com.wattpulse.widget.data.ExtremeChargingController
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
                    stopSelf()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    stopPolling()
                }
                Intent.ACTION_SCREEN_ON -> {
                    refreshOnceAndSyncNotification()
                    startPolling()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val initialSnapshot = ChargingSpeedReader.read(this)
        startForegroundCompat(buildNotification(initialSnapshot))

        if (!initialSnapshot.isPlugged || !ChargingWidgetProvider.hasActiveWidgets(this)) {
            ChargingWidgetProvider.updateAllWidgets(this, initialSnapshot)
            stopSelf()
            return
        }

        registerDynamicReceivers()
        if (isScreenInteractive()) {
            startPolling()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val snapshot = ChargingSpeedReader.read(this)
        ChargingWidgetProvider.updateAllWidgets(this, snapshot)

        val prefs = WidgetPreferences(this)
        if (!snapshot.isPlugged ||
            !ChargingWidgetProvider.hasActiveWidgets(this) ||
            (!prefs.liveMonitorEnabled && !prefs.extremeChargeEnabled)
        ) {
            stopSelf()
            return START_NOT_STICKY
        }

        updateNotification(snapshot)
        if (isScreenInteractive()) {
            startPolling()
        }
        return START_STICKY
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
                val snapshot = refreshOnceAndSyncNotification()
                if (!snapshot.isPlugged || !ChargingWidgetProvider.hasActiveWidgets(this@ChargingMonitorService)) {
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
        if (snapshot.isPlugged) {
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

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.monitor_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Updates the charging speed home screen widget while plugged in."
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(snapshot: ChargingSnapshot): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (snapshot.isPlugged) {
            val suffix = if (snapshot.extremeChargeEnabled) " · ⚡ Extreme" else ""
            "${snapshot.formattedWattsWithUnit} · ${snapshot.speedTier.label}$suffix"
        } else {
            getString(R.string.monitor_notification_title)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bolt_active)
            .setContentTitle(title)
            .setContentText(snapshot.formattedElectricalLine)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
    }

    private fun updateNotification(snapshot: ChargingSnapshot) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(snapshot))
    }

    companion object {
        private const val CHANNEL_ID = "wattpulse_live_monitor"
        private const val NOTIFICATION_ID = 1042
        private const val SAMPLE_INTERVAL_MS = 2000L
        private const val TURBO_SAMPLE_INTERVAL_MS = 1000L

        fun startIfAllowed(context: Context) {
            runCatching {
                val intent = Intent(context, ChargingMonitorService::class.java)
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, ChargingMonitorService::class.java))
            }
        }
    }
}
