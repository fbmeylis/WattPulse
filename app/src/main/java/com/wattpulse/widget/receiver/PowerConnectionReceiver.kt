package com.wattpulse.widget.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wattpulse.widget.data.ChargingSpeedReader
import com.wattpulse.widget.data.ExtremeChargingController
import com.wattpulse.widget.data.WidgetPreferences
import com.wattpulse.widget.service.ChargingMonitorService
import com.wattpulse.widget.widget.ChargingWidgetProvider

class PowerConnectionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_POWER_CONNECTED -> {
                ExtremeChargingController.onPowerConnected(context)
                if (!ChargingWidgetProvider.hasActiveWidgets(context)) return
                val snapshot = ChargingSpeedReader.read(context)
                ChargingWidgetProvider.updateAllWidgets(context, snapshot)
                val prefs = WidgetPreferences(context)
                if (prefs.liveMonitorEnabled || prefs.extremeChargeEnabled) {
                    ChargingMonitorService.startIfAllowed(context)
                }
            }
            Intent.ACTION_POWER_DISCONNECTED -> {
                ExtremeChargingController.onPowerDisconnected(context)
                WidgetPreferences(context).resetSessionPeak()
                ChargingMonitorService.stop(context)
                if (ChargingWidgetProvider.hasActiveWidgets(context)) {
                    ChargingWidgetProvider.updateAllWidgets(context)
                }
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (!ChargingWidgetProvider.hasActiveWidgets(context)) return
                val snapshot = ChargingSpeedReader.read(context)
                ChargingWidgetProvider.updateAllWidgets(context, snapshot)
                val prefs = WidgetPreferences(context)
                if (snapshot.isPlugged && (prefs.liveMonitorEnabled || prefs.extremeChargeEnabled)) {
                    ChargingMonitorService.startIfAllowed(context)
                }
            }
        }
    }
}
