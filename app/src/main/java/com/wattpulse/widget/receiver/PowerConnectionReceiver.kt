package com.wattpulse.widget.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wattpulse.widget.data.ChargingSpeedReader
import com.wattpulse.widget.data.ExtremeChargingController
import com.wattpulse.widget.data.WidgetPreferences
import com.wattpulse.widget.service.ChargingMonitorService
import com.wattpulse.widget.service.ChargingTriggerJobService
import com.wattpulse.widget.widget.ChargingWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PowerConnectionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_POWER_CONNECTED -> {
                ExtremeChargingController.onPowerConnected(context)
                val prefs = WidgetPreferences(context)

                // Kick off FGS immediately with charger grace period (retries if EXTRA_PLUGGED lags)
                if (prefs.liveMonitorEnabled) {
                    ChargingMonitorService.startIfAllowed(context, fromChargerEvent = true)
                }

                // Also perform a goAsync() widget sampling burst so widgets update automatically
                // even on phones where background FGS start is temporarily restricted.
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.Default).launch {
                    try {
                        val delaysMs = longArrayOf(0L, 500L, 1000L, 1500L, 2000L)
                        for (wait in delaysMs) {
                            if (wait > 0L) delay(wait)
                            val snapshot = ChargingSpeedReader.read(context)
                            if (ChargingWidgetProvider.hasActiveWidgets(context)) {
                                ChargingWidgetProvider.updateAllWidgets(context, snapshot)
                            }
                            if (snapshot.isPlugged && prefs.liveMonitorEnabled) {
                                ChargingMonitorService.startIfAllowed(context, fromChargerEvent = true)
                            }
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            Intent.ACTION_POWER_DISCONNECTED -> {
                ExtremeChargingController.onPowerDisconnected(context)
                WidgetPreferences(context).resetSessionPeak()
                ChargingMonitorService.stop(context)
                if (ChargingWidgetProvider.hasActiveWidgets(context)) {
                    ChargingWidgetProvider.updateAllWidgets(context)
                }
                // Re-arm JobScheduler charging watcher for the next plug-in
                ChargingTriggerJobService.schedule(context, forceReplace = true)
            }

            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            ACTION_QUICKBOOT_POWERON,
            ACTION_HTC_QUICKBOOT_POWERON -> {
                ChargingTriggerJobService.schedule(context, forceReplace = true)
                val snapshot = ChargingSpeedReader.read(context)
                if (ChargingWidgetProvider.hasActiveWidgets(context)) {
                    ChargingWidgetProvider.updateAllWidgets(context, snapshot)
                }
                if (snapshot.isPlugged && WidgetPreferences(context).liveMonitorEnabled) {
                    ChargingMonitorService.startIfAllowed(context, fromChargerEvent = true)
                }
            }
        }
    }

    companion object {
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
        private const val ACTION_HTC_QUICKBOOT_POWERON = "com.htc.intent.action.QUICKBOOT_POWERON"
    }
}
