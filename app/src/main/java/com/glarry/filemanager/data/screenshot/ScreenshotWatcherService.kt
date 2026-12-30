package com.glarry.filemanager.data.screenshot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.os.Build
import android.os.Environment
import android.os.FileObserver
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.glarry.filemanager.feature.tools.ScreenshotPopupActivity
import java.io.File

/**
 * Real-time screenshot watcher using a MediaStore ContentObserver so the Mark-style popup
 * appears immediately (<0.5s) after taking a screenshot — no 15-minute WorkManager delay.
 */
class ScreenshotWatcherService : Service() {

    private var observer: ContentObserver? = null
    private val fileObservers = mutableListOf<FileObserver>()
    private val handler = Handler(Looper.getMainLooper())
    private var lastTriggeredPath: String? = null
    private var lastTriggeredMs: Long = 0L

    private val checkRunnable = Runnable { checkLatestScreenshot() }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val notif = buildWatcherNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(WATCHER_NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(WATCHER_NOTIF_ID, notif)
        }
        lastTriggeredMs = System.currentTimeMillis()
        observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                handler.removeCallbacks(checkRunnable)
                // Small settle delay so Android finishes flushing the screenshot PNG/JPG to disk.
                handler.postDelayed(checkRunnable, 450L)
            }
        }
        contentResolver.registerContentObserver(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            true,
            observer!!
        )
        // Also watch Screenshot directories directly (faster & works on OxygenOS/ColorOS!)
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
                            handler.removeCallbacks(checkRunnable)
                            handler.postDelayed(checkRunnable, 350L)
                        }
                    }
                }
                fo.startWatching()
                fileObservers.add(fo)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!ScreenshotAutoDeleteManager.enabled.value) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun checkLatestScreenshot() {
        if (!ScreenshotAutoDeleteManager.enabled.value) return
        val latest = ScreenshotAutoDeleteManager.listRecentScreenshots(3).firstOrNull() ?: return
        val now = System.currentTimeMillis()
        val ageMs = now - latest.lastModified()
        if (ageMs > 20_000L) return // Ignore old screenshots when gallery changes.
        if (latest.absolutePath == lastTriggeredPath && now - lastTriggeredMs < 15_000L) return
        if (latest.lastModified() <= lastTriggeredMs - 1_500L) return

        lastTriggeredPath = latest.absolutePath
        lastTriggeredMs = now
        onNewScreenshot(latest)
    }

    private fun onNewScreenshot(file: File) {
        // Immediately index OCR text in background so new screenshots are searchable right away.
        ScreenshotOcrIndexer.indexSingle(applicationContext, file)
        // Use a real TYPE_APPLICATION_OVERLAY window directly — never blocked by Android 14/15/16 BAL rules!
        if (MarkOverlayManager.show(this, file)) {
            return
        }
        // Fallback only if "Display over other apps" permission is not granted yet.
        val popupIntent = Intent(this, ScreenshotPopupActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(ScreenshotPopupActivity.EXTRA_PATH, file.absolutePath)
        }
        ScreenshotAutoDeleteManager.postMarkNotificationPublic(this, file, popupIntent)
    }

    private fun buildWatcherNotification(): Notification {
        return NotificationCompat.Builder(this, WATCHER_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Snap Screenshot Watcher")
            .setContentText("Ready to auto-clean new screenshots")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(WATCHER_CHANNEL_ID, "Screenshot Watcher", NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
            }
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacks(checkRunnable)
        observer?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        observer = null
        fileObservers.forEach { runCatching { it.stopWatching() } }
        fileObservers.clear()
        super.onDestroy()
    }

    companion object {
        private const val WATCHER_CHANNEL_ID = "screenshot_watcher_service"
        private const val WATCHER_NOTIF_ID = 4490

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, ScreenshotWatcherService::class.java)
                )
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.applicationContext.stopService(
                    Intent(context.applicationContext, ScreenshotWatcherService::class.java)
                )
            }
        }
    }
}
