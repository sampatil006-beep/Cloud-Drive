package com.glarry.filemanager.data.screenshot

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.core.security.FastVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class ScheduledScreenshot(
    val path: String,
    val name: String,
    val deleteAtMs: Long,
    val keepInDriveAccount: String? = null
)

/**
 * Mark-style Screenshot Auto-Delete manager:
 * Detects new screenshots, notifies with instant action buttons (45m / 2h / 3d / Keep / Vault),
 * and automatically deletes expired screenshots safely via WorkManager.
 */
object ScreenshotAutoDeleteManager {
    private const val PREFS = "screenshot_autodelete_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_QUEUE = "queue_json"
    private const val KEY_SEEN = "last_seen_ms"
    private const val KEY_DEFAULT_MINS = "default_mins"
    private const val UNIQUE_WORK = "screenshot_autodelete_periodic"
    private const val CHANNEL_ID = "screenshot_mark_channel"

    private val _queue = MutableStateFlow<List<ScheduledScreenshot>>(emptyList())
    val queue: StateFlow<List<ScheduledScreenshot>> = _queue.asStateFlow()

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _defaultMinutes = MutableStateFlow(120) // 2h default
    val defaultMinutes: StateFlow<Int> = _defaultMinutes.asStateFlow()

    fun isEnabledPersistent(context: Context): Boolean {
        val on = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)
        if (_enabled.value != on) _enabled.value = on
        return on
    }

    /** Returns true if this screenshot path has not been popped up yet, and marks it seen atomically. */
    fun markScreenshotSeenIfNew(context: Context, file: File): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastPath = prefs.getString("last_popup_path", null)
        val lastMtime = prefs.getLong("last_popup_mtime", 0L)
        val path = file.absolutePath
        val mtime = file.lastModified()
        if (path == lastPath && mtime <= lastMtime) return false
        if (mtime < lastMtime && path != lastPath) {
            // Older file than what we already handled
            return false
        }
        prefs.edit()
            .putString("last_popup_path", path)
            .putLong("last_popup_mtime", mtime)
            .putLong(KEY_SEEN, maxOf(prefs.getLong(KEY_SEEN, 0L), mtime))
            .apply()
        return true
    }

    fun init(context: Context) {
        ScreenshotMetadataStore.ensureLoaded(context)
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _enabled.value = prefs.getBoolean(KEY_ENABLED, false)
        _defaultMinutes.value = prefs.getInt(KEY_DEFAULT_MINS, 120)
        _queue.value = loadQueue(context)
        if (_enabled.value) {
            schedule(context)
            ScreenshotWatcherService.start(context)
        } else {
            ScreenshotWatcherService.stop(context)
        }
    }

    fun setEnabled(context: Context, on: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_ENABLED, on).apply()
        if (on && prefs.getLong(KEY_SEEN, 0L) == 0L) {
            prefs.edit().putLong(KEY_SEEN, System.currentTimeMillis()).apply()
        }
        _enabled.value = on
        if (on) {
            val now = System.currentTimeMillis()
            prefs.edit()
                .putLong(KEY_SEEN, now)
                .putLong("last_popup_mtime", now)
                .apply()
            schedule(context)
            ScreenshotWatcherService.start(context)
        } else {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK)
            ScreenshotWatcherService.stop(context)
        }
    }

    fun setDefaultMinutes(context: Context, mins: Int) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_DEFAULT_MINS, mins).apply()
        _defaultMinutes.value = mins
    }

    fun scheduleDelete(context: Context, file: File, minutesFromNow: Int, keepInDriveEmail: String? = null) {
        val list = loadQueue(context).filterNot { it.path == file.absolutePath } +
            ScheduledScreenshot(
                path = file.absolutePath,
                name = file.name,
                deleteAtMs = System.currentTimeMillis() + minutesFromNow * 60_000L,
                keepInDriveAccount = keepInDriveEmail
            )
        saveQueue(context, list)
        schedule(context)
    }

    fun keep(context: Context, path: String) {
        saveQueue(context, loadQueue(context).filterNot { it.path == path })
    }

    fun deleteNow(context: Context, path: String): Boolean {
        val f = File(path)
        val ok = !f.exists() || f.delete()
        if (ok) {
            MediaScannerConnection.scanFile(context, arrayOf(path), null, null)
            saveQueue(context, loadQueue(context).filterNot { it.path == path })
        }
        return ok
    }

    fun listAllScreenshots(includeCollections: Boolean = false): List<File> {
        val dirs = listOf(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Screenshots"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Screenshots")
        ).filter { it.isDirectory }
        val exts = setOf("jpg", "jpeg", "png", "webp")
        val files = mutableListOf<File>()
        dirs.forEach { dir ->
            if (includeCollections) {
                dir.walkTopDown().maxDepth(2).filter { it.isFile }.forEach { files.add(it) }
            } else {
                dir.listFiles()?.forEach { if (it.isFile) files.add(it) }
            }
        }
        return files
            .filter { !it.name.startsWith('.') && it.extension.lowercase() in exts }
            .distinctBy { it.absolutePath }
            .sortedByDescending { it.lastModified() }
    }

    fun listRecentScreenshots(limit: Int = 40): List<File> =
        listAllScreenshots(includeCollections = false).take(limit)

    fun schedule(context: Context) {
        val req = PeriodicWorkRequestBuilder<ScreenshotAutoDeleteWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(UNIQUE_WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    internal fun processQueueAndScan(context: Context): Int {
        val now = System.currentTimeMillis()
        var deletedCount = 0
        val current = loadQueue(context).toMutableList()
        val remaining = mutableListOf<ScheduledScreenshot>()
        for (item in current) {
            if (ScreenshotMetadataStore.isPinned(context, item.path)) {
                // Pinned screenshots are protected from auto-delete.
                continue
            }
            if (item.deleteAtMs <= now) {
                val f = File(item.path)
                if (!f.exists() || f.delete()) {
                    MediaScannerConnection.scanFile(context, arrayOf(item.path), null, null)
                    deletedCount++
                } else {
                    remaining.add(item)
                }
            } else {
                remaining.add(item)
            }
        }
        saveQueue(context, remaining)

        if (_enabled.value) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val lastSeen = prefs.getLong(KEY_SEEN, now)
            val newest = listRecentScreenshots(10).filter { it.lastModified() > lastSeen }
            if (newest.isNotEmpty()) {
                prefs.edit().putLong(KEY_SEEN, newest.maxOf { it.lastModified() }).apply()
                newest.take(1).forEach { file ->
                    if (!MarkOverlayManager.show(context, file)) {
                        val popupIntent = Intent(context, com.glarry.filemanager.feature.tools.ScreenshotPopupActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            putExtra(com.glarry.filemanager.feature.tools.ScreenshotPopupActivity.EXTRA_PATH, file.absolutePath)
                        }
                        postMarkNotification(context, file, popupIntent)
                    }
                }
            }
        }
        return deletedCount
    }

    fun postMarkNotificationPublic(context: Context, file: File, tapIntent: Intent? = null) {
        postMarkNotification(context, file, tapIntent)
    }

    private fun postMarkNotification(context: Context, file: File, tapIntent: Intent? = null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Snap — Screenshot Auto-Delete", NotificationManager.IMPORTANCE_HIGH)
        )
        fun action(act: String, mins: Int, reqCode: Int): PendingIntent {
            val i = Intent(context, ScreenshotActionReceiver::class.java).apply {
                action = act
                putExtra("path", file.absolutePath)
                putExtra("mins", mins)
                putExtra("notif_id", 4491)
            }
            return PendingIntent.getBroadcast(
                context, reqCode, i,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
        val reqCodeBase = file.absolutePath.hashCode()
        val notifId = 4491 // Single replaceable notification id (never spams multiple cards!)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_delete)
            .setContentTitle("Snap: Delete screenshot?")
            .setContentText(file.name)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "45m", action(ACTION_SCHEDULE, 45, reqCodeBase + 1))
            .addAction(0, "2h", action(ACTION_SCHEDULE, 120, reqCodeBase + 2))
            .addAction(0, "3d", action(ACTION_SCHEDULE, 4320, reqCodeBase + 3))
            .addAction(0, "Vault", action(ACTION_VAULT, 0, reqCodeBase + 4))
        if (tapIntent != null) {
            builder.setContentIntent(
                PendingIntent.getActivity(
                    context, reqCodeBase, tapIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        }
        runCatching { NotificationManagerCompat.from(context).notify(notifId, builder.build()) }
    }

    private fun loadQueue(context: Context): List<ScheduledScreenshot> {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_QUEUE, null)
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        ScheduledScreenshot(
                            path = o.getString("path"),
                            name = o.getString("name"),
                            deleteAtMs = o.getLong("deleteAtMs"),
                            keepInDriveAccount = o.optString("drive", "").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveQueue(context: Context, list: List<ScheduledScreenshot>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply {
                put("path", it.path)
                put("name", it.name)
                put("deleteAtMs", it.deleteAtMs)
                put("drive", it.keepInDriveAccount ?: "")
            })
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_QUEUE, arr.toString()).apply()
        _queue.value = list
    }

    const val ACTION_SCHEDULE = "com.glarry.filemanager.mark.SCHEDULE"
    const val ACTION_VAULT = "com.glarry.filemanager.mark.VAULT"
}

class ScreenshotAutoDeleteWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        ScreenshotAutoDeleteManager.processQueueAndScan(applicationContext)
        return Result.success()
    }
}

class ScreenshotActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val path = intent.getStringExtra("path") ?: return
        val notifId = intent.getIntExtra("notif_id", 0)
        when (intent.action) {
            ScreenshotAutoDeleteManager.ACTION_SCHEDULE -> {
                val mins = intent.getIntExtra("mins", 120)
                ScreenshotAutoDeleteManager.scheduleDelete(context, File(path), mins)
            }
            ScreenshotAutoDeleteManager.ACTION_VAULT -> {
                val f = File(path)
                if (f.isFile) FastVault.moveToVault(context, f)
            }
        }
        NotificationManagerCompat.from(context).cancel(notifId)
    }
}
