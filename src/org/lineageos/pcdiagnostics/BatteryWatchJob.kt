package org.lineageos.pcdiagnostics

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.Process
import android.os.UserManager
import android.util.Log
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.lineageos.pcdiagnostics.core.BatteryWatch

/**
 * Starts the daily battery check in the person's user once it is unlocked. Android delivers BOOT_COMPLETED in
 * every user; the headless system user has nobody to tell, so it checks nothing.
 */
class BatteryWatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (UserManager.isHeadlessSystemUserMode() && Process.myUserHandle().isSystem) return
        val scheduler = context.getSystemService(JobScheduler::class.java)
        // Scheduled once: scheduling it again on every boot would start its day over.
        if (scheduler.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, BatteryWatchJob::class.java))
            .setPeriodic(TimeUnit.DAYS.toMillis(1))
            .setPersisted(true)
            .build()
        scheduler.schedule(job)
    }

    private companion object {
        const val JOB_ID = 702
    }
}

/** Reads the battery's wear once a day, keeps a line a day, and warns when it gets worse. */
class BatteryWatchJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "pcdiagnostics-battery-watch") {
            runCatching { check() }.onFailure { Log.w(TAG, "Battery check failed", it) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    private fun check() {
        // PCs on mains power have no battery: nothing to keep.
        val battery = SystemSource(Environment.getDataDirectory()).readBattery() ?: return
        val today = System.currentTimeMillis() / TimeUnit.DAYS.toMillis(1)
        val historyFile = File(filesDir, HISTORY_FILE)
        val history = BatteryWatch.parseHistory(historyFile.takeIf { it.exists() }?.readText().orEmpty())
        val record = BatteryWatch.Record(today, battery.healthPercent, battery.cycleCount)
        historyFile.writeText(BatteryWatch.formatHistory(BatteryWatch.appendRecord(history, record)))
        val wear = BatteryWatch.wearOf(battery.healthPercent) ?: return
        warnIfWorse(wear, battery.healthPercent ?: return)
    }

    private fun warnIfWorse(wear: BatteryWatch.Wear, healthPercent: Int) {
        val store = getSharedPreferences(STORE, MODE_PRIVATE)
        val lastWarned = store.getString(KEY_WARNED, null)?.let { name -> BatteryWatch.Wear.entries.firstOrNull { it.name == name } }
        if (!BatteryWatch.shouldWarn(wear, lastWarned)) return
        store.edit().putString(KEY_WARNED, wear.name).apply()
        notify(wear, healthPercent)
    }

    private fun notify(wear: BatteryWatch.Wear, healthPercent: Int) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.battery_watch_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val (title, text) = TEXTS.getValue(wear)
        val body = getString(text, healthPercent)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            NOTIFICATION_ID,
            Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(getString(title))
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    private companion object {
        const val TAG = "PcDiagnostics"
        const val STORE = "battery_watch"
        const val KEY_WARNED = "warned"
        const val HISTORY_FILE = "battery_history"
        const val CHANNEL = "battery_health"
        const val NOTIFICATION_ID = 702

        val TEXTS: Map<BatteryWatch.Wear, Pair<Int, Int>> = mapOf(
            BatteryWatch.Wear.WORN to (R.string.battery_watch_worn_title to R.string.battery_watch_worn_text),
            BatteryWatch.Wear.VERY_WORN to (R.string.battery_watch_very_worn_title to R.string.battery_watch_very_worn_text),
        )
    }
}
