package com.wattpulse.widget.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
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
import kotlinx.coroutines.launch

/**
 * OS-level charging watcher backed by [JobScheduler.setRequiresCharging].
 * Acts as a rock-solid backup alongside [com.wattpulse.widget.receiver.PowerConnectionReceiver]
 * so plugging in a cable or placing the phone on a wireless pad automatically wakes the app,
 * refreshes every widget during PD/Qi handshake, and starts live monitoring.
 */
class ChargingTriggerJobService : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var burstJob: Job? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        val context = this
        ExtremeChargingController.onPowerConnected(context)

        burstJob?.cancel()
        burstJob = scope.launch {
            try {
                // Sample across the first ~6 seconds so USB-PD / Qi wattage settles on widgets
                val delaysMs = longArrayOf(0L, 700L, 1200L, 1800L, 2200L)
                for (wait in delaysMs) {
                    if (wait > 0L) delay(wait)
                    val snapshot = ChargingSpeedReader.read(context)
                    if (ChargingWidgetProvider.hasActiveWidgets(context)) {
                        ChargingWidgetProvider.updateAllWidgets(context, snapshot)
                    }
                    if (snapshot.isPlugged && WidgetPreferences(context).liveMonitorEnabled) {
                        ChargingMonitorService.startIfAllowed(context, fromChargerEvent = true)
                    }
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        burstJob?.cancel()
        burstJob = null
        // Re-schedule when job stops so the next plug-in event triggers automatically
        return true
    }

    override fun onDestroy() {
        burstJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_ID_CHARGING_WATCH = 4201

        fun schedule(context: Context, forceReplace: Boolean = false) {
            runCatching {
                val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
                val existing = scheduler.getPendingJob(JOB_ID_CHARGING_WATCH)
                if (existing != null && !forceReplace) return

                val component = ComponentName(context, ChargingTriggerJobService::class.java)
                val jobInfo = JobInfo.Builder(JOB_ID_CHARGING_WATCH, component)
                    .setRequiresCharging(true)
                    .setPersisted(true)
                    .setMinimumLatency(0L)
                    .build()

                scheduler.schedule(jobInfo)
            }
        }

        fun cancel(context: Context) {
            runCatching {
                val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
                scheduler.cancel(JOB_ID_CHARGING_WATCH)
            }
        }
    }
}
