package com.iosuite.core

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.ContactsContract

/**
 * Wakes the app when the address book changes while its process is not running (or is frozen), so the mirror is
 * already current the next time the app opens. A content-trigger job fires once: it re-schedules itself first.
 */
class ContactsJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        schedule(applicationContext)
        Thread {
            try {
                ContactCache.get(applicationContext).syncBlocking()
            } catch (_: Throwable) {
            } finally {
                jobFinished(params, false)
            }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val JOB_ID = 7421

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, ContactsJobService::class.java))
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(ContactsContract.Contacts.CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS)
                )
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(ContactsContract.Data.CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS)
                )
                .setTriggerContentUpdateDelay(300L)
                .setTriggerContentMaxDelay(3_000L)
                .build()
            runCatching { scheduler.schedule(info) }
        }
    }
}
