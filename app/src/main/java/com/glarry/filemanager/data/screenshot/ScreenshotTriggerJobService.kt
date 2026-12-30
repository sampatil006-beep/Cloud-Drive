package com.glarry.filemanager.data.screenshot

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import java.io.File

/**
 * Reliable zero-notification background screenshot watcher using Android's official
 * JobInfo.TriggerContentUri API (API 24+).
 *
 * Key reliability fixes:
 *  - Returns `true` from onStartJob() so Android keeps the process awake until the Snap overlay
 *    is actually added to WindowManager (never drops popups during cold-start/background!).
 *  - Inspects params.triggeredContentUris directly AND retries while ColorOS/OxygenOS finishes
 *    flushing IS_PENDING=1 screenshot files to disk.
 *  - Persists enabled state and last handled screenshot in SharedPreferences.
 *  - Re-arms immediately after every trigger and after boot / app update.
 */
class ScreenshotTriggerJobService : JobService() {

    private val handler = Handler(Looper.getMainLooper())
    private var cancelled = false

    override fun onStartJob(params: JobParameters?): Boolean {
        cancelled = false
        val app = applicationContext
        if (!ScreenshotAutoDeleteManager.isEnabledPersistent(app)) {
            return false
        }
        val uris = params?.triggeredContentUris?.toList().orEmpty()
        attemptDetect(app, uris, attempt = 0) {
            if (!cancelled) {
                // Re-arm AFTER handling the current screenshot so JobScheduler never cancels us mid-flight!
                schedule(app)
                if (params != null) jobFinished(params, false)
            }
        }
        return true // Keep process alive until overlay popup is actually shown!
    }

    private fun attemptDetect(
        app: Context,
        uris: List<Uri>,
        attempt: Int,
        onDone: () -> Unit
    ) {
        if (cancelled) {
            onDone()
            return
        }
        val found = resolveScreenshotFromUris(app, uris)
            ?: ScreenshotWatcherService.findNewestUnseenScreenshot(app)

        if (found != null && found.isFile && found.length() > 1024L) {
            ScreenshotWatcherService.triggerPopupIfNew(app, found)
            // Keep job alive briefly (~450ms) so mainHandler.post adds the overlay view cleanly.
            handler.postDelayed({ onDone() }, 450L)
            return
        }

        // Retry while OS finishes writing/un-pending the screenshot (350ms, 900ms, 1700ms).
        val delays = longArrayOf(350L, 550L, 800L)
        if (attempt < delays.size) {
            handler.postDelayed({ attemptDetect(app, uris, attempt + 1, onDone) }, delays[attempt])
        } else {
            onDone()
        }
    }

    private fun resolveScreenshotFromUris(app: Context, uris: List<Uri>): File? {
        if (uris.isEmpty()) return null
        val projection = buildList {
            add(MediaStore.Images.Media.DATA)
            add(MediaStore.Images.Media.DISPLAY_NAME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Images.Media.RELATIVE_PATH)
                add(MediaStore.Images.Media.IS_PENDING)
            }
        }.toTypedArray()

        for (uri in uris.reversed()) {
            val file = runCatching {
                var cursor: Cursor? = null
                try {
                    cursor = app.contentResolver.query(uri, projection, null, null, null)
                    if (cursor != null && cursor.moveToFirst()) {
                        val pendingIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            cursor.getColumnIndex(MediaStore.Images.Media.IS_PENDING)
                        } else -1
                        if (pendingIdx >= 0 && cursor.getInt(pendingIdx) == 1) {
                            return@runCatching null // Still being written by OS; retry loop will catch it!
                        }
                        val dataIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATA)
                        val nameIdx = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                        val relIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                        } else -1
                        val dataPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                        val rel = if (relIdx >= 0) cursor.getString(relIdx).orEmpty() else ""
                        val isShot = rel.contains("screenshot", true) ||
                            name.contains("screenshot", true) ||
                            (dataPath?.contains("screenshot", true) == true)
                        if (isShot && !dataPath.isNullOrBlank()) File(dataPath) else null
                    } else null
                } finally {
                    cursor?.close()
                }
            }.getOrNull()
            if (file != null && file.isFile && !file.name.startsWith('.')) return file
        }
        return null
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        cancelled = true
        handler.removeCallbacksAndMessages(null)
        return ScreenshotAutoDeleteManager.isEnabledPersistent(applicationContext)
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
                    .setTriggerContentUpdateDelay(150L)
                    .setTriggerContentMaxDelay(600L)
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

/** Re-arms the zero-notification Snap watcher automatically after reboot or app update. */
class SnapWatcherBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (ScreenshotAutoDeleteManager.isEnabledPersistent(context)) {
                ScreenshotWatcherService.start(context)
            }
        }
    }
}
