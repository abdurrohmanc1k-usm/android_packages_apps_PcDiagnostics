package org.lineageos.pcdiagnostics

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Runs in every user once the user is unlocked and hands the check to a job, which may take minutes. */
class GoogleBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, GoogleBootJob::class.java)).setExpedited(false).build()
        context.getSystemService(JobScheduler::class.java).schedule(job)
    }

    private companion object {
        const val JOB_ID = 331
    }
}

/** [GoogleUpdateGuard] off the main thread. */
class GoogleBootJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            GoogleUpdateGuard(this@GoogleBootJob).run()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        scope.cancel()
        return false
    }
}
