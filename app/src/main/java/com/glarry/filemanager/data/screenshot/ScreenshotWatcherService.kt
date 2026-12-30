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
 * Pairs instant in-process ContentObserver + FileObserver (with retry for slow OxygenOS writes)
 * with [ScreenshotTriggerJobService] (official MediaStore TriggerContentUri JobScheduler).
 * Uses persistent SharedPreferences deduplication so rapid back-to-back screenshots never drop!
 */
class ScreenshotWatcherService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val LEGACY_WATCHER_NOTIF_ID = 4490

        private val handler = Handler(Looper.getMainLooper())
        private var observer: ContentObserver? = null
        private val fileObservers = mutableListOf<FileObserver>()
        private val retryRunnables = mutableListOf<Runnable>()

        fun start(context: Context) {
            val app = context.applicationContext
            // Immediately clear any lingering legacy foreground watcher notification.
            runCatching {
                val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(LEGACY_WATCHER_NOTIF_ID)
            }
            runCatching { app.stopService(Intent(app, ScreenshotWatcherService::class.java)) }

            // Always schedule official zero-notification JobScheduler MediaStore trigger.
            ScreenshotTriggerJobService.schedule(app)

            // Attach in-process instant observers (zero notification!).
            if (observer == null) {
                val obs = object : ContentObserver(handler) {
                    override fun onChange(selfChange: Boolean) {
                        scheduleBurstCheck(app)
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
                        val fo = object : FileObserver(dir.absolutePath, CREATE or CLOSE_WRITE or MOVED_TO) {
                            override fun onEvent(event: Int, path: String?) {
                                if (path != null && !path.startsWith('.') && !path.startsWith("pending", true)) {
                                    scheduleBurstCheck(app)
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
            retryRunnables.forEach { handler.removeCallbacks(it) }
            retryRunnables.clear()
            observer?.let { runCatching { app.contentResolver.unregisterContentObserver(it) } }
            observer = null
            fileObservers.forEach { runCatching { it.stopWatching() } }
            fileObservers.clear()
            runCatching {
                val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(LEGACY_WATCHER_NOTIF_ID)
            }
        }

        /** Checks at 300ms, 850ms, and 1600ms so slow screenshot flushes are always caught. */
        private fun scheduleBurstCheck(app: Context) {
            retryRunnables.forEach { handler.removeCallbacks(it) }
            retryRunnables.clear()
            longArrayOf(300L, 850L, 1600L).forEach { delay ->
                val r = Runnable { checkLatestStatic(app) }
                retryRunnables.add(r)
                handler.postDelayed(r, delay)
            }
        }

        fun findNewestUnseenScreenshot(context: Context): File? {
            val app = context.applicationContext
            if (!ScreenshotAutoDeleteManager.isEnabledPersistent(app)) return null
            val latest = ScreenshotAutoDeleteManager.listRecentScreenshots(5)
                .firstOrNull { it.isFile && it.length() > 1024L && !it.name.contains("pending", true) }
                ?: return null
            val ageMs = System.currentTimeMillis() - latest.lastModified()
            // Generous 60s window handles delayed OS wake-ups cleanly.
            if (ageMs > 60_000L) return null
            return latest
        }

        fun checkLatestStatic(context: Context) {
            val app = context.applicationContext
            val latest = findNewestUnseenScreenshot(app) ?: return
            triggerPopupIfNew(app, latest)
        }

        fun triggerPopupIfNew(context: Context, file: File) {
            val app = context.applicationContext
            if (!ScreenshotAutoDeleteManager.isEnabledPersistent(app)) return
            if (!file.isFile || file.length() <= 1024L) return
            if (!ScreenshotAutoDeleteManager.markScreenshotSeenIfNew(app, file)) return

            // Cancel any pending retry checks once we handled this screenshot.
            retryRunnables.forEach { handler.removeCallbacks(it) }
            retryRunnables.clear()

            // Immediately index OCR + AI visual labels in background.
            ScreenshotOcrIndexer.indexSingle(app, file)

            // Show floating animated Snap popup overlay (no notification!).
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
