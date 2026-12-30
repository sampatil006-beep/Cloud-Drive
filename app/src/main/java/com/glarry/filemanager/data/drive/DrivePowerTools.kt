package com.glarry.filemanager.data.drive

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.glarry.filemanager.GlarryApp
import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.client.http.HttpRequestInitializer
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.model.Permission
import com.google.api.services.drive.model.File as DriveFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class SharedPermissionEntry(
    val email: String,
    val fileId: String,
    val fileName: String,
    val permissionId: String,
    val role: String,
    val type: String,
    val targetEmail: String?
)

data class DriveDuplicateGroup(
    val md5: String,
    val sizeBytes: Long,
    val files: List<DriveDupFile>
)

data class DriveDupFile(val accountEmail: String, val fileId: String, val name: String, val modifiedAt: Long)

data class DriveRevisionEntry(val id: String, val modifiedAt: Long, val size: Long)

data class DriveCategoryBreakdown(val label: String, val bytes: Long, val count: Int)

data class SharedDriveInfo(val id: String, val name: String)

/**
 * Extra Google Drive API v3 Power Tools — reuses existing OAuth tokens via DriveAccountManager.
 */
class DrivePowerTools(private val accountManager: DriveAccountManager) {

    private suspend fun <T> withDrive(email: String, block: (Drive) -> T): Result<T> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = accountManager.getToken(email)
                val drive = Drive.Builder(
                    NetHttpTransport(),
                    GsonFactory.getDefaultInstance(),
                    HttpRequestInitializer { req ->
                        req.headers.setAuthorization("Bearer $token")
                        req.connectTimeout = 20_000
                        req.readTimeout = 60_000
                    }
                ).setApplicationName("CLOUD").build()
                block(drive)
            }
        }

    // 1. Cross-Drive Duplicate Finder (ALL connected accounts via MD5 + size)
    suspend fun findDuplicatesAcrossAccounts(emails: List<String>): List<DriveDuplicateGroup> =
        withContext(Dispatchers.IO) {
            val map = HashMap<String, MutableList<DriveDupFile>>()
            val sizes = HashMap<String, Long>()
            for (email in emails) {
                withDrive(email) { drive ->
                    var pageToken: String? = null
                    do {
                        val page = drive.files().list()
                            .setQ("trashed = false and mimeType != 'application/vnd.google-apps.folder'")
                            .setPageSize(1000)
                            .setPageToken(pageToken)
                            .setFields("nextPageToken,files(id,name,size,md5Checksum,modifiedTime)")
                            .execute()
                        for (f in page.files.orEmpty()) {
                            val md5 = f.md5Checksum?.lowercase() ?: continue
                            val sz = f.getSize() ?: continue
                            if (sz <= 0L) continue
                            val key = "$md5:$sz"
                            sizes[key] = sz
                            map.getOrPut(key) { mutableListOf() }.add(
                                DriveDupFile(email, f.id, f.name, f.modifiedTime?.value ?: 0L)
                            )
                        }
                        pageToken = page.nextPageToken
                    } while (!pageToken.isNullOrBlank())
                }
            }
            map.filter { it.value.size > 1 }
                .map { (key, list) ->
                    DriveDuplicateGroup(
                        md5 = key.substringBefore(':'),
                        sizeBytes = sizes[key] ?: 0L,
                        files = list.sortedByDescending { it.modifiedAt }
                    )
                }
                .sortedByDescending { it.sizeBytes * (it.files.size - 1) }
        }

    // 2. Public Drive Link -> Your Drive Saver (0 MB phone data!)
    fun extractDriveFileId(rawUrl: String): String? {
        val patterns = listOf(
            Regex("/file/d/([a-zA-Z0-9_-]{10,})"),
            Regex("[?&]id=([a-zA-Z0-9_-]{10,})"),
            Regex("/folders/([a-zA-Z0-9_-]{10,})")
        )
        for (p in patterns) {
            p.find(rawUrl)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return rawUrl.trim().takeIf { it.matches(Regex("[a-zA-Z0-9_-]{20,60}")) }
    }

    suspend fun savePublicLinkToDrive(destEmail: String, urlOrId: String, destParentId: String = "root"): Result<String> =
        withDrive(destEmail) { drive ->
            val fileId = extractDriveFileId(urlOrId) ?: error("Invalid Google Drive URL or file ID")
            val meta = drive.files().get(fileId).setSupportsAllDrives(true).setFields("name").execute()
            val body = DriveFile().setName(meta.name).setParents(listOf(destParentId))
            val copied = drive.files().copy(fileId, body).setSupportsAllDrives(true).setFields("id,name").execute()
            copied.name ?: meta.name
        }

    // 3. Permissions & Shared-Links Audit + One-Tap Revoke
    suspend fun auditSharedFiles(email: String): Result<List<SharedPermissionEntry>> =
        withDrive(email) { drive ->
            val out = mutableListOf<SharedPermissionEntry>()
            val page = drive.files().list()
                .setQ("trashed = false and 'me' in owners and visibility != 'limited'")
                .setPageSize(100)
                .setFields("files(id,name,permissions(id,type,role,emailAddress))")
                .execute()
            for (f in page.files.orEmpty()) {
                for (p in f.permissions.orEmpty()) {
                    if (p.role == "owner") continue
                    out.add(
                        SharedPermissionEntry(
                            email = email,
                            fileId = f.id,
                            fileName = f.name,
                            permissionId = p.id,
                            role = p.role ?: "reader",
                            type = p.type ?: "user",
                            targetEmail = p.emailAddress
                        )
                    )
                }
            }
            out
        }

    suspend fun revokePermission(email: String, fileId: String, permissionId: String): Result<Unit> =
        withDrive(email) { drive ->
            drive.permissions().delete(fileId, permissionId).execute()
        }

    // 4. Auto-Expiring Share Link (WorkManager revokes after X hours!)
    suspend fun createExpiringShareLink(
        context: Context,
        email: String,
        fileId: String,
        expireHours: Long
    ): Result<String> = withDrive(email) { drive ->
        val perm = drive.permissions().create(fileId, Permission().setType("anyone").setRole("reader"))
            .setFields("id").execute()
        val link = drive.files().get(fileId).setFields("webViewLink").execute().webViewLink
            ?: "https://drive.google.com/file/d/$fileId/view"
        val req = OneTimeWorkRequestBuilder<RevokeShareWorker>()
            .setInitialDelay(expireHours.coerceIn(1, 720), TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(
                workDataOf(
                    "email" to email,
                    "fileId" to fileId,
                    "permId" to perm.id
                )
            )
            .build()
        WorkManager.getInstance(context.applicationContext).enqueue(req)
        link
    }

    // 5. Orphaned / Unparented Quota-Eating Files Finder & Rescue
    suspend fun findOrphanedFiles(email: String): Result<List<Pair<String, String>>> =
        withDrive(email) { drive ->
            val out = mutableListOf<Pair<String, String>>()
            val page = drive.files().list()
                .setQ("'me' in owners and trashed = false")
                .setPageSize(500)
                .setFields("files(id,name,parents,mimeType)")
                .execute()
            for (f in page.files.orEmpty()) {
                if (f.parents.isNullOrEmpty() && f.mimeType != "application/vnd.google-apps.folder") {
                    out.add(f.id to f.name)
                }
            }
            out
        }

    suspend fun rescueOrphansToFolder(email: String, fileIds: List<String>, folderName: String = "Recovered"): Result<Int> =
        withDrive(email) { drive ->
            val folder = drive.files().create(
                DriveFile().setName(folderName).setMimeType("application/vnd.google-apps.folder")
            ).setFields("id").execute()
            var count = 0
            for (id in fileIds) {
                runCatching {
                    drive.files().update(id, DriveFile()).setAddParents(folder.id).execute()
                    count++
                }
            }
            count
        }

    // 6. Drive Storage Breakdown by Category
    suspend fun storageBreakdown(email: String): Result<List<DriveCategoryBreakdown>> =
        withDrive(email) { drive ->
            val totals = linkedMapOf(
                "Videos" to (0L to 0),
                "Photos" to (0L to 0),
                "APKs" to (0L to 0),
                "Archives" to (0L to 0),
                "Documents" to (0L to 0),
                "Others" to (0L to 0)
            )
            var pageToken: String? = null
            do {
                val page = drive.files().list()
                    .setQ("trashed = false and mimeType != 'application/vnd.google-apps.folder'")
                    .setPageSize(1000)
                    .setPageToken(pageToken)
                    .setFields("nextPageToken,files(name,mimeType,size)")
                    .execute()
                for (f in page.files.orEmpty()) {
                    val sz = f.getSize() ?: 0L
                    val mime = f.mimeType.orEmpty().lowercase()
                    val ext = f.name.orEmpty().substringAfterLast('.', "").lowercase()
                    val cat = when {
                        mime.startsWith("video/") -> "Videos"
                        mime.startsWith("image/") -> "Photos"
                        ext == "apk" -> "APKs"
                        ext in setOf("zip", "rar", "7z", "tar", "gz") -> "Archives"
                        mime.contains("pdf") || mime.contains("document") || mime.contains("sheet") || ext in setOf("pdf", "doc", "docx", "txt") -> "Documents"
                        else -> "Others"
                    }
                    val cur = totals[cat] ?: (0L to 0)
                    totals[cat] = (cur.first + sz) to (cur.second + 1)
                }
                pageToken = page.nextPageToken
            } while (!pageToken.isNullOrBlank())
            totals.map { (k, v) -> DriveCategoryBreakdown(k, v.first, v.second) }
                .sortedByDescending { it.bytes }
        }

    // 7. Full-Text Content Search (inside PDFs, Docs, Sheets!)
    suspend fun fullTextSearch(email: String, query: String): Result<List<Triple<String, String, String>>> =
        withDrive(email) { drive ->
            val safe = query.replace("'", "\\'")
            val page = drive.files().list()
                .setQ("fullText contains '$safe' and trashed = false")
                .setPageSize(50)
                .setFields("files(id,name,mimeType)")
                .execute()
            page.files.orEmpty().map { Triple(it.id, it.name, it.mimeType ?: "") }
        }

    // 8. Google Workspace Exporter (Docs/Sheets/Slides -> PDF/DOCX/XLSX/PPTX)
    suspend fun exportWorkspaceFile(
        email: String,
        fileId: String,
        fileName: String,
        targetMime: String,
        targetExt: String,
        outDir: File
    ): Result<File> = withDrive(email) { drive ->
        outDir.mkdirs()
        val dst = File(outDir, "${fileName.substringBeforeLast('.')}.$targetExt")
        FileOutputStream(dst).use { out ->
            drive.files().export(fileId, targetMime).executeMediaAndDownloadTo(out)
        }
        dst
    }

    // 9. Shared Drives (Team Drives)
    suspend fun listSharedDrives(email: String): Result<List<SharedDriveInfo>> =
        withDrive(email) { drive ->
            drive.drives().list().setPageSize(50).execute().drives.orEmpty()
                .map { SharedDriveInfo(it.id, it.name) }
        }

    // 10. Drive File Description Notes & Folder Color
    suspend fun updateFileNote(email: String, fileId: String, note: String): Result<Unit> =
        withDrive(email) { drive ->
            drive.files().update(fileId, DriveFile().setDescription(note)).execute()
        }

    suspend fun updateFolderColor(email: String, fileId: String, hexColor: String): Result<Unit> =
        withDrive(email) { drive ->
            drive.files().update(fileId, DriveFile().setFolderColorRgb(hexColor)).execute()
        }

    // 11. Drive File Revision / Version History
    suspend fun listRevisions(email: String, fileId: String): Result<List<DriveRevisionEntry>> =
        withDrive(email) { drive ->
            drive.revisions().list(fileId).setFields("revisions(id,modifiedTime,size)").execute()
                .revisions.orEmpty()
                .map { DriveRevisionEntry(it.id, it.modifiedTime?.value ?: 0L, it.getSize() ?: 0L) }
                .sortedByDescending { it.modifiedAt }
        }

    // 12. Scheduled Drive Trash Cleanup (empty trash older than X days)
    suspend fun purgeOldDriveTrash(email: String, olderThanDays: Int): Result<Int> =
        withDrive(email) { drive ->
            val cutoff = System.currentTimeMillis() - olderThanDays * 86_400_000L
            val page = drive.files().list()
                .setQ("trashed = true")
                .setPageSize(200)
                .setFields("files(id,trashedTime)")
                .execute()
            var removed = 0
            for (f in page.files.orEmpty()) {
                val t = f.trashedTime?.value ?: continue
                if (t < cutoff) {
                    runCatching { drive.files().delete(f.id).execute(); removed++ }
                }
            }
            removed
        }
}

class RevokeShareWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val email = inputData.getString("email") ?: return Result.failure()
        val fileId = inputData.getString("fileId") ?: return Result.failure()
        val permId = inputData.getString("permId") ?: return Result.failure()
        val container = (applicationContext as GlarryApp).container
        val res = container.drivePowerTools.revokePermission(email, fileId, permId)
        return if (res.isSuccess) Result.success() else Result.retry()
    }
}

class ScheduledTrashPurgeWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as GlarryApp).container
        val prefs = applicationContext.getSharedPreferences("cloud_power_prefs", Context.MODE_PRIVATE)
        val days = prefs.getInt("drive_trash_days", 0)
        if (days <= 0) return Result.success()
        val emails = prefs.getStringSet("drive_trash_emails", emptySet()).orEmpty()
        for (email in emails) {
            container.drivePowerTools.purgeOldDriveTrash(email, days)
        }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context, days: Int, emails: Set<String>) {
            val prefs = context.applicationContext.getSharedPreferences("cloud_power_prefs", Context.MODE_PRIVATE)
            prefs.edit().putInt("drive_trash_days", days).putStringSet("drive_trash_emails", emails).apply()
            val wm = WorkManager.getInstance(context.applicationContext)
            if (days <= 0) {
                wm.cancelUniqueWork("scheduled_drive_trash_purge")
            } else {
                val req = PeriodicWorkRequestBuilder<ScheduledTrashPurgeWorker>(1, java.util.concurrent.TimeUnit.DAYS)
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.UNMETERED)
                            .setRequiresCharging(prefs.getBoolean("charging_only", false))
                            .build()
                    )
                    .build()
                wm.enqueueUniquePeriodicWork("scheduled_drive_trash_purge", ExistingPeriodicWorkPolicy.UPDATE, req)
            }
        }
    }
}
