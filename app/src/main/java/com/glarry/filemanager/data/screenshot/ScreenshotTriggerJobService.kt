package com.glarry.filemanager.data.screenshot

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.MediaStore

/**
 * Zero-notification background screenshot watcher using Android's official
 * JobInfo.TriggerContentUri API (API 24+). Wakes up automatically when MediaStore
 * detects a new image — no persistent "Snap Screenshot Watcher" foreground notification!
 */
class ScreenshotTriggerJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        if (ScreenshotAutoDeleteManager.enabled.value) {
            ScreenshotWatcherService.checkLatestStatic(applicationContext)
            // Re-arm immediately for the next screenshot.
            schedule(applicationContext)
        }
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        return ScreenshotAutoDeleteManager.enabled.value
    }

    companion object {
        private const val JOB_ID = 4492

        fun schedule(context: Context) {
            runCatching {
                val app = context.applicationContext
                val js = app.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
                val component = ComponentName(app, ScreenshotTriggerJobService::class.java)
                val info = JobInfo.Builder(JOB_ID, component)
                    .addTriggerContentUri(
                        JobInfo.TriggerContentUri(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
                        )
                    )
                    .setTriggerContentUpdateDelay(200L)
                    .setTriggerContentMaxDelay(700L)
                    .build()
                js.schedule(info)
            }
        }

        fun cancel(context: Context) {
            runCatching {
                val js = context.applicationContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
                js.cancel(JOB_ID)
            }
        }
    }
}
