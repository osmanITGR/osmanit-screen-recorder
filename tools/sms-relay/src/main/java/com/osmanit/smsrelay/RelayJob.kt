package com.osmanit.smsrelay

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlin.concurrent.thread

/**
 * The safety net, every 15 minutes whenever there is internet: reads the inbox for anything missed and sends
 * whatever is still queued. Survives reboots. The 15 minutes is Android's shortest allowed period.
 */
class RelayJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "SmsRelayJob") {
            var retry = false
            try {
                Relay.scanInbox(applicationContext)
                retry = Relay.flush(applicationContext) > 0
            } finally {
                jobFinished(params, retry)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val JOB_ID = 4021

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, RelayJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .build()
            scheduler.schedule(job)
        }
    }
}
