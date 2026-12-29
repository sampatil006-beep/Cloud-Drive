package com.glarry.filemanager.data.automove

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.data.backup.BackupRules
import com.glarry.filemanager.data.drive.DriveSyncManager
import com.glarry.filemanager.data.drive.GoogleDriveProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class AutoMoveManager(
    context: Context,
    private val driveProvider: GoogleDriveProvider,
    private val driveSyncManager: DriveSyncManager
) {
    private val app = context.applicationContext
    val store = AutoMoveStore(app)
    private val work get() = WorkManager.getInstance(app)

    fun schedulePeriodic() {
        val anyEnabled = store.getAll().any { it.enabled }
        if (!anyEnabled) {
            work.cancelUniqueWork(UNIQUE_PERIODIC)
            return
        }
        val req = PeriodicWorkRequestBuilder<AutoMoveWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        work.enqueueUniquePeriodicWork(UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun runNow(ruleId: String? = null) {
        val req = OneTimeWorkRequestBuilder<AutoMoveWorker>()
            .setInputData(workDataOf(AutoMoveWorker.KEY_RULE_ID to (ruleId ?: "")))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        work.enqueueUniqueWork(UNIQUE_NOW, ExistingWorkPolicy.REPLACE, req)
    }

    fun isRunningFlow(): Flow<Boolean> =
        work.getWorkInfosForUniqueWorkFlow(UNIQUE_NOW).map { list ->
            list.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
        }

    fun saveRule(rule: AutoMoveRule) {
        store.upsert(rule)
        schedulePeriodic()
    }

    fun deleteRule(ruleId: String) {
        store.delete(ruleId)
        schedulePeriodic()
    }

    fun toggleRule(ruleId: String, enabled: Boolean) {
        store.setEnabled(ruleId, enabled)
        schedulePeriodic()
    }

    companion object {
        private const val UNIQUE_PERIODIC = "auto_move_periodic"
        private const val UNIQUE_NOW = "auto_move_now"
    }
}

class AutoMoveWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as GlarryApp).container
        val manager = container.autoMoveManager
        val store = manager.store
        val provider = container.repository.driveProvider
        val syncManager = container.driveSyncManager

        val requestedRuleId = inputData.getString(KEY_RULE_ID).orEmpty().takeIf { it.isNotBlank() }
        val rules = if (requestedRuleId != null) {
            store.getAll().filter { it.id == requestedRuleId }
        } else {
            store.getAll().filter { it.enabled }
        }
        if (rules.isEmpty()) return Result.success()

        val unmetered = isUnmeteredNetwork()
        val affectedAccounts = mutableSetOf<String>()
        var totalMovedOrCopied = 0
        var totalFailed = 0
        var totalBytes = 0L

        for (rule in rules) {
            currentCoroutineContext().ensureActive()
            if (rule.wifiOnly && !unmetered) {
                if (requestedRuleId != null) {
                    store.updateStatus(rule.id, "Waiting for Wi-Fi")
                }
                continue
            }

            val files = AutoMoveMatcher.collectMatchingFiles(rule)
            if (files.isEmpty()) {
                store.updateStatus(rule.id, "No matching files")
                continue
            }

            var ruleDone = 0
            var ruleFailed = 0
            var ruleBytes = 0L
            var lastError: String? = null
            val deletedPaths = mutableListOf<String>()

            for (file in files) {
                currentCoroutineContext().ensureActive()
                try {
                    if (!file.isFile || runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)) {
                        continue
                    }
                    val size = file.length()
                    val modified = file.lastModified()
                    val md5 = computeMd5(file)
                    val opId = BackupRules.operationId("automove_${rule.id}", "${file.absolutePath}:$size:$modified")
                    val mime = FileActions.mimeOf(file)

                    val uploaded = file.inputStream().use { input ->
                        provider.uploadWithProgress(
                            email = rule.destinationEmail,
                            input = input,
                            name = file.name,
                            mimeType = mime,
                            parentId = rule.destinationFolderId,
                            operationId = opId,
                            size = size,
                            modifiedAt = modified,
                            onProgress = { _, _ -> }
                        )
                    }.getOrThrow()

                    val remoteId = uploaded.id ?: error("Drive did not return a file ID")
                    val remote = provider.getBackupFile(rule.destinationEmail, remoteId).getOrThrow()
                    val verified = remote.trashed != true &&
                        BackupRules.matchesCopy(md5, size, remote.md5Checksum, remote.getSize())
                    check(verified) { "Upload verification failed; local file kept safe" }

                    if (rule.deleteAfterVerify) {
                        // Re-check local file didn't change during upload before deleting.
                        if (file.isFile && file.length() == size && computeMd5(file).equals(md5, ignoreCase = true)) {
                            if (file.delete()) {
                                deletedPaths.add(file.absolutePath)
                            } else {
                                lastError = "Uploaded to Drive, but Android blocked deleting ${file.name}"
                            }
                        } else {
                            lastError = "Uploaded ${file.name}, local file changed so original kept"
                        }
                    }

                    ruleDone++
                    ruleBytes += size
                    affectedAccounts.add(rule.destinationEmail)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ruleFailed++
                    lastError = e.message ?: "Upload failed"
                }
            }

            if (deletedPaths.isNotEmpty()) {
                MediaScannerConnection.scanFile(applicationContext, deletedPaths.toTypedArray(), null, null)
            }

            val verb = if (rule.deleteAfterVerify) "Moved" else "Copied"
            val summary = when {
                ruleFailed == 0 && lastError == null ->
                    "$verb $ruleDone file${if (ruleDone == 1) "" else "s"} (${Formatters.formatFileSize(ruleBytes)})"
                ruleDone == 0 ->
                    "Failed ($ruleFailed): ${lastError ?: "check connection"}"
                else ->
                    "$verb $ruleDone, failed $ruleFailed${lastError?.let { " • $it" } ?: ""}"
            }
            store.updateStatus(rule.id, summary)
            totalMovedOrCopied += ruleDone
            totalFailed += ruleFailed
            totalBytes += ruleBytes
        }

        affectedAccounts.forEach { syncManager.enqueue(it) }

        if (totalMovedOrCopied > 0 || totalFailed > 0) {
            postSummaryNotification(totalMovedOrCopied, totalFailed, totalBytes)
        }
        return Result.success()
    }

    private suspend fun computeMd5(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        val buf = ByteArray(DEFAULT_BUFFER_SIZE)
        file.inputStream().use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    private fun isUnmeteredNetwork(): Boolean {
        val cm = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun postSummaryNotification(done: Int, failed: Int, bytes: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Auto-Move Rules", NotificationManager.IMPORTANCE_LOW)
        )
        val text = when {
            failed == 0 -> "Processed $done file${if (done == 1) "" else "s"} (${Formatters.formatFileSize(bytes)}) to Google Drive"
            done == 0 -> "$failed file${if (failed == 1) "" else "s"} failed to move"
            else -> "$done synced (${Formatters.formatFileSize(bytes)}), $failed failed"
        }
        val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("CLOUD Auto-Move")
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(applicationContext).notify(NOTIF_ID, notif) }
    }

    companion object {
        const val KEY_RULE_ID = "rule_id"
        private const val CHANNEL_ID = "auto_move_channel"
        private const val NOTIF_ID = 4421
    }
}
