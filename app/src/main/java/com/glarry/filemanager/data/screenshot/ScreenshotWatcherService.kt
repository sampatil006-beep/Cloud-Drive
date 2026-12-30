package com.glarry.filemanager.data.screenshot

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Environment
import android.os.FileObserver
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import com.glarry.filemanager.feature.tools.ScreenshotPopupActivity
import java.io.File

/**
 * Silent, zero-notification real-time screenshot watcher.
 * Pairs a lightweight process-level ContentObserver + FileObserver (instant <0.35s popup)
 * with [ScreenshotTriggerJobService] (official MediaStore TriggerContentUri JobScheduler)
 * so NO persistent "Snap Screenshot Watcher" notification is ever shown!
 */
class ScreenshotWatcherService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Legacy stub kept only so existing manifest/intents never crash.
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val LEGACY_WATCHER_NOTIF_ID = 4490

        private val handler = Handler(Looper.getMainLooper())
        private var observer: ContentObserver? = null
        private val fileObservers = mutableListOf<FileObserver>()
        private var checkRunnable: Runnable? = null

        @Volatile
        private var lastTriggeredPath: String? = null

        @Volatile
        private var lastTriggeredMs: Long = 0L

        fun start(context: Context) {
            val app = context.applicationContext
            // Immediately remove any old lingering persistent watcher notification.
            runCatching {
                val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(LEGACY_WATCHER_NOTIF_ID)
            }
            // Stop legacy foreground service if it was still running from an earlier version.
            runCatching { app.stopService(Intent(app, ScreenshotWatcherService::class.java)) }

            // Schedule official zero-notification JobScheduler MediaStore trigger.
            ScreenshotTriggerJobService.schedule(app)

            // Attach in-process instant observers (zero notification!).
            if (observer == null) {
                lastTriggeredMs = System.currentTimeMillis()
                val r = Runnable { checkLatestStatic(app) }
                checkRunnable = r
                val obs = object : ContentObserver(handler) {
                    override fun onChange(selfChange: Boolean) {
                        handler.removeCallbacks(r)
                        handler.postDelayed(r, 400L)
                    }
                }
                runCatching {
                    app.contentResolver.registerContentObserver(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        true,
                        obs
                    )
                    observer = obs
                }

                val dirs = listOf(
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Screenshots"),
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Screenshots")
                ).filter { it.isDirectory }
                dirs.forEach { dir ->
                    runCatching {
                        @Suppress("DEPRECATION")
                        val fo = object : FileObserver(dir.absolutePath, CLOSE_WRITE or MOVED_TO) {
                            override fun onEvent(event: Int, path: String?) {
                                if (path != null && !path.startsWith('.')) {
                                    handler.removeCallbacks(r)
                                    handler.postDelayed(r, 320L)
                                }
                            }
                        }
                        fo.startWatching()
                        fileObservers.add(fo)
                    }
                }
            }
        }

        fun stop(context: Context) {
            val app = context.applicationContext
            ScreenshotTriggerJobService.cancel(app)
            checkRunnable?.let { handler.removeCallbacks(it) }
            checkRunnable = null
            observer?.let { runCatching { app.contentResolver.unregisterContentObserver(it) } }
            observer = null
            fileObservers.forEach { runCatching { it.stopWatching() } }
            fileObservers.clear()
            runCatching {
                val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(LEGACY_WATCHER_NOTIF_ID)
            }
        }

        fun checkLatestStatic(context: Context) {
            val app = context.applicationContext
            if (!ScreenshotAutoDeleteManager.enabled.value) return
            val latest = ScreenshotAutoDeleteManager.listRecentScreenshots(3).firstOrNull() ?: return
            val now = System.currentTimeMillis()
            val ageMs = now - latest.lastModified()
            if (ageMs > 20_000L) return
            if (latest.absolutePath == lastTriggeredPath && now - lastTriggeredMs < 15_000L) return
            if (latest.lastModified() <= lastTriggeredMs - 1_500L) return

            lastTriggeredPath = latest.absolutePath
            lastTriggeredMs = now
            onNewScreenshot(app, latest)
        }

        private fun onNewScreenshot(app: Context, file: File) {
            // Immediately index OCR + AI visual labels in background.
            ScreenshotOcrIndexer.indexSingle(app, file)
            // Show true floating Snap popup overlay (no notification!).
            if (MarkOverlayManager.show(app, file)) {
                return
            }
            // Fallback notification only if "Display over other apps" permission is NOT granted.
            val popupIntent = Intent(app, ScreenshotPopupActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(ScreenshotPopupActivity.EXTRA_PATH, file.absolutePath)
            }
            ScreenshotAutoDeleteManager.postMarkNotificationPublic(app, file, popupIntent)
        }
    }
}
