package com.glarry.filemanager.core.tools

import android.content.Context
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import com.glarry.filemanager.domain.usecase.ArchiveManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// -----------------------------------------------------------------------------
// 1. Batch Rename (with live preview & undo)
// -----------------------------------------------------------------------------

enum class RenameCase { KEEP, LOWER, UPPER, TITLE }

data class BatchRenameOptions(
    val prefix: String = "",
    val suffix: String = "",
    val find: String = "",
    val replace: String = "",
    val useRegex: Boolean = false,
    val addNumbering: Boolean = false,
    val startNumber: Int = 1,
    val padDigits: Int = 3,
    val addDateStamp: Boolean = false,
    val caseMode: RenameCase = RenameCase.KEEP
)

data class RenamePreviewItem(val file: File, val newName: String)

object BatchRenamer {
    private val dateFmt = SimpleDateFormat("yyyyMMdd", Locale.US)

    fun preview(files: List<File>, opts: BatchRenameOptions): List<RenamePreviewItem> {
        val regex = if (opts.useRegex && opts.find.isNotEmpty()) {
            runCatching { Regex(opts.find) }.getOrNull()
        } else null
        return files.mapIndexed { idx, file ->
            val ext = if (file.isDirectory) "" else file.extension
            var base = if (file.isDirectory) file.name else file.nameWithoutExtension
            if (opts.find.isNotEmpty()) {
                base = if (regex != null) base.replace(regex, opts.replace)
                else base.replace(opts.find, opts.replace)
            }
            base = when (opts.caseMode) {
                RenameCase.KEEP -> base
                RenameCase.LOWER -> base.lowercase(Locale.getDefault())
                RenameCase.UPPER -> base.uppercase(Locale.getDefault())
                RenameCase.TITLE -> base.split(" ").joinToString(" ") { w ->
                    w.lowercase().replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                }
            }
            val datePart = if (opts.addDateStamp) "_${dateFmt.format(Date(file.lastModified()))}" else ""
            val numPart = if (opts.addNumbering) {
                val n = opts.startNumber + idx
                "_" + n.toString().padStart(opts.padDigits.coerceIn(1, 6), '0')
            } else ""
            val finalBase = "${opts.prefix}$base${opts.suffix}$datePart$numPart".replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val finalName = if (ext.isNotEmpty()) "$finalBase.$ext" else finalBase
            RenamePreviewItem(file, finalName)
        }
    }

    /** Returns list of (newFile, oldFile) pairs for 1-tap Undo. */
    suspend fun apply(items: List<RenamePreviewItem>): List<Pair<File, File>> = withContext(Dispatchers.IO) {
        val undoLog = mutableListOf<Pair<File, File>>()
        for (item in items) {
            val parent = item.file.parentFile ?: continue
            if (item.newName == item.file.name || item.newName.isBlank()) continue
            val target = File(parent, item.newName)
            if (target.exists()) continue
            if (item.file.renameTo(target)) {
                undoLog.add(target to item.file)
            }
        }
        undoLog
    }

    suspend fun undo(log: List<Pair<File, File>>): Int = withContext(Dispatchers.IO) {
        var restored = 0
        for ((current, original) in log.reversed()) {
            if (current.exists() && !original.exists() && current.renameTo(original)) restored++
        }
        restored
    }
}

// -----------------------------------------------------------------------------
// 2. Disk Usage Analyzer (Top folders + Top largest files)
// -----------------------------------------------------------------------------

data class FolderSizeEntry(val file: File, val sizeBytes: Long, val fileCount: Int)
data class StorageAnalysis(val totalBytes: Long, val folders: List<FolderSizeEntry>, val largestFiles: List<File>)

object StorageAnalyzer {
    suspend fun analyze(rootDir: File, maxLargest: Int = 40): StorageAnalysis = withContext(Dispatchers.IO) {
        val folders = mutableListOf<FolderSizeEntry>()
        val allFiles = mutableListOf<File>()
        var rootTotal = 0L

        val children = rootDir.listFiles().orEmpty()
        for (child in children) {
            if (child.name.startsWith('.')) continue
            if (child.isDirectory) {
                var size = 0L
                var count = 0
                runCatching {
                    child.walkTopDown()
                        .onEnter { d -> !d.absolutePath.contains("/Android/data") && !d.absolutePath.contains("/Android/obb") }
                        .forEach { f ->
                            if (f.isFile) {
                                val sz = f.length()
                                size += sz
                                count++
                                allFiles.add(f)
                            }
                        }
                }
                rootTotal += size
                if (size > 0L) folders.add(FolderSizeEntry(child, size, count))
            } else if (child.isFile) {
                val sz = child.length()
                rootTotal += sz
                allFiles.add(child)
            }
        }
        StorageAnalysis(
            totalBytes = rootTotal,
            folders = folders.sortedByDescending { it.sizeBytes },
            largestFiles = allFiles.sortedByDescending { it.length() }.take(maxLargest)
        )
    }
}

// -----------------------------------------------------------------------------
// 3. File Hash / Checksum Calculator (MD5, SHA-1, SHA-256)
// -----------------------------------------------------------------------------

data class FileHashes(val md5: String, val sha1: String, val sha256: String)

object HashCalculator {
    suspend fun compute(file: File): FileHashes = withContext(Dispatchers.IO) {
        val md5 = MessageDigest.getInstance("MD5")
        val sha1 = MessageDigest.getInstance("SHA-1")
        val sha256 = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md5.update(buf, 0, n)
                sha1.update(buf, 0, n)
                sha256.update(buf, 0, n)
            }
        }
        fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 255) }
        FileHashes(md5.digest().hex(), sha1.digest().hex(), sha256.digest().hex())
    }
}

// -----------------------------------------------------------------------------
// 4. File Splitter & Merger
// -----------------------------------------------------------------------------

object FileSplitter {
    suspend fun split(source: File, chunkSizeMb: Int): Result<List<File>> = withContext(Dispatchers.IO) {
        runCatching {
            require(source.isFile && source.length() > 0L) { "Select a valid non-empty file" }
            val chunkBytes = chunkSizeMb.coerceIn(1, 2048).toLong() * 1024L * 1024L
            val outDir = File(source.parentFile, "${source.name}_parts").apply { mkdirs() }
            val parts = mutableListOf<File>()
            val buf = ByteArray(64 * 1024)
            source.inputStream().use { input ->
                var partIndex = 1
                var done = false
                while (!done) {
                    val partFile = File(outDir, "${source.name}.part${partIndex.toString().padStart(3, '0')}")
                    var written = 0L
                    FileOutputStream(partFile).use { out ->
                        while (written < chunkBytes) {
                            val toRead = minOf(buf.size.toLong(), chunkBytes - written).toInt()
                            val n = input.read(buf, 0, toRead)
                            if (n <= 0) { done = true; break }
                            out.write(buf, 0, n)
                            written += n
                        }
                    }
                    if (written > 0L) {
                        parts.add(partFile)
                        partIndex++
                    } else {
                        partFile.delete()
                    }
                }
            }
            parts
        }
    }

    suspend fun merge(firstPart: File): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val baseName = firstPart.name.substringBeforeLast(".part")
            val dir = firstPart.parentFile ?: error("No parent folder")
            val parts = dir.listFiles()
                ?.filter { it.isFile && it.name.startsWith("$baseName.part") }
                ?.sortedBy { it.name }
                .orEmpty()
            require(parts.isNotEmpty()) { "No matching .part files found" }
            val outFile = File(dir.parentFile ?: dir, baseName)
            val buf = ByteArray(64 * 1024)
            FileOutputStream(outFile).use { out ->
                for (p in parts) {
                    p.inputStream().use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                }
            }
            outFile
        }
    }
}

// -----------------------------------------------------------------------------
// 5. Empty Folders & Junk / 0-byte Cleaner
// -----------------------------------------------------------------------------

data class JunkReport(val emptyFolders: List<File>, val junkFiles: List<File>, val zeroByteFiles: List<File>) {
    val totalJunkBytes: Long get() = junkFiles.sumOf { it.length() }
}

object JunkCleaner {
    private val JUNK_EXTS = setOf("tmp", "temp", "log", "bak", "chk", "crdownload", "part")

    suspend fun scan(rootDir: File): JunkReport = withContext(Dispatchers.IO) {
        val emptyDirs = mutableListOf<File>()
        val junk = mutableListOf<File>()
        val zero = mutableListOf<File>()
        rootDir.walkBottomUp()
            .onEnter { d -> !d.absolutePath.contains("/Android/data") && !d.absolutePath.contains("/Android/obb") }
            .forEach { f ->
                if (f == rootDir || f.name.startsWith('.')) return@forEach
                if (f.isDirectory) {
                    val kids = f.listFiles()
                    if (kids != null && kids.isEmpty()) emptyDirs.add(f)
                } else if (f.isFile) {
                    if (f.length() == 0L) zero.add(f)
                    else if (f.extension.lowercase() in JUNK_EXTS) junk.add(f)
                }
            }
        JunkReport(emptyDirs, junk, zero)
    }

    suspend fun clean(context: Context, files: List<File>): Int = withContext(Dispatchers.IO) {
        var deleted = 0
        val paths = mutableListOf<String>()
        for (f in files) {
            if (f.exists() && f.delete()) {
                deleted++
                paths.add(f.absolutePath)
            }
        }
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
        deleted
    }
}

// -----------------------------------------------------------------------------
// 6. Smart Auto-Organizer (by Type or Year/Month, with Undo!)
// -----------------------------------------------------------------------------

enum class OrganizeMode(val label: String) { BY_TYPE("By File Type"), BY_MONTH("By Year / Month") }

data class OrganizeMove(val source: File, val destination: File)

object SmartOrganizer {
    private val monthFmt = SimpleDateFormat("yyyy/MM-MMM", Locale.US)

    fun plan(dir: File, mode: OrganizeMode): List<OrganizeMove> {
        val moves = mutableListOf<OrganizeMove>()
        val files = dir.listFiles()?.filter { it.isFile && !it.name.startsWith('.') }.orEmpty()
        for (f in files) {
            val sub = when (mode) {
                OrganizeMode.BY_TYPE -> when (f.extension.lowercase()) {
                    "jpg", "jpeg", "png", "webp", "gif", "heic", "bmp" -> "Images"
                    "mp4", "mkv", "webm", "avi", "mov", "3gp" -> "Videos"
                    "mp3", "m4a", "flac", "wav", "aac", "ogg", "opus" -> "Audio"
                    "apk", "xapk", "apks" -> "APKs"
                    "zip", "7z", "rar", "tar", "gz" -> "Archives"
                    "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv" -> "Documents"
                    else -> "Others"
                }
                OrganizeMode.BY_MONTH -> monthFmt.format(Date(f.lastModified()))
            }
            moves.add(OrganizeMove(f, File(File(dir, sub), f.name)))
        }
        return moves
    }

    suspend fun execute(moves: List<OrganizeMove>): List<OrganizeMove> = withContext(Dispatchers.IO) {
        val done = mutableListOf<OrganizeMove>()
        for (m in moves) {
            m.destination.parentFile?.mkdirs()
            if (!m.destination.exists() && m.source.renameTo(m.destination)) {
                done.add(m)
            }
        }
        done
    }

    suspend fun undo(done: List<OrganizeMove>): Int = withContext(Dispatchers.IO) {
        var count = 0
        for (m in done.reversed()) {
            if (m.destination.exists() && !m.source.exists() && m.destination.renameTo(m.source)) count++
        }
        count
    }
}

// -----------------------------------------------------------------------------
// 7. Secure File Shredder (unrecoverable random overwrite + delete)
// -----------------------------------------------------------------------------

object SecureShredder {
    suspend fun shred(context: Context, file: File, passes: Int = 2): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(file.isFile) { "Only regular files can be shredded" }
            val len = file.length()
            val random = SecureRandom()
            val buf = ByteArray(64 * 1024)
            RandomAccessFile(file, "rws").use { raf ->
                repeat(passes.coerceIn(1, 3)) {
                    raf.seek(0)
                    var remaining = len
                    while (remaining > 0) {
                        random.nextBytes(buf)
                        val chunk = minOf(buf.size.toLong(), remaining).toInt()
                        raf.write(buf, 0, chunk)
                        remaining -= chunk
                    }
                    raf.fd.sync()
                }
            }
            val origPath = file.absolutePath
            check(file.delete()) { "Overwritten, but could not remove file entry" }
            MediaScannerConnection.scanFile(context, arrayOf(origPath), null, null)
        }
    }
}

// -----------------------------------------------------------------------------
// 8. Folder Diff & Compare
// -----------------------------------------------------------------------------

data class FolderDiffResult(
    val onlyInLeft: List<File>,
    val onlyInRight: List<File>,
    val modified: List<Pair<File, File>>,
    val identicalCount: Int
)

object FolderComparator {
    suspend fun compare(leftDir: File, rightDir: File): FolderDiffResult = withContext(Dispatchers.IO) {
        val leftMap = leftDir.listFiles().orEmpty().filter { it.isFile }.associateBy { it.name }
        val rightMap = rightDir.listFiles().orEmpty().filter { it.isFile }.associateBy { it.name }
        val onlyL = leftMap.filterKeys { it !in rightMap }.values.sortedBy { it.name }
        val onlyR = rightMap.filterKeys { it !in leftMap }.values.sortedBy { it.name }
        val mod = mutableListOf<Pair<File, File>>()
        var same = 0
        for ((name, lf) in leftMap) {
            val rf = rightMap[name] ?: continue
            if (lf.length() != rf.length()) mod.add(lf to rf) else same++
        }
        FolderDiffResult(onlyL, onlyR, mod, same)
    }
}

// -----------------------------------------------------------------------------
// 9. Corrupt Archive / Media Integrity Checker
// -----------------------------------------------------------------------------

data class IntegrityIssue(val file: File, val reason: String)

object IntegrityChecker {
    suspend fun scan(dir: File): Pair<Int, List<IntegrityIssue>> = withContext(Dispatchers.IO) {
        var checked = 0
        val issues = mutableListOf<IntegrityIssue>()
        dir.listFiles().orEmpty().filter { it.isFile }.forEach { f ->
            val ext = f.extension.lowercase()
            if (f.length() == 0L) {
                checked++
                issues.add(IntegrityIssue(f, "0-byte empty file"))
                return@forEach
            }
            when (ext) {
                "zip" -> {
                    checked++
                    if (!runCatching { ZipFile(f).isValidZipFile }.getOrDefault(false)) {
                        issues.add(IntegrityIssue(f, "Corrupt/truncated ZIP archive"))
                    }
                }
                "jpg", "jpeg", "png", "webp" -> {
                    checked++
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.absolutePath, opts)
                    if (opts.outWidth <= 0 || opts.outHeight <= 0) {
                        issues.add(IntegrityIssue(f, "Corrupt/unreadable image"))
                    }
                }
                "mp4", "mkv", "webm", "3gp", "mov" -> {
                    checked++
                    val ok = runCatching {
                        val mmr = MediaMetadataRetriever()
                        try {
                            mmr.setDataSource(f.absolutePath)
                            (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) > 0L
                        } finally { mmr.release() }
                    }.getOrDefault(false)
                    if (!ok) issues.add(IntegrityIssue(f, "Corrupt/unplayable video"))
                }
            }
        }
        checked to issues
    }
}

// -----------------------------------------------------------------------------
// 10. EXIF Metadata Viewer & Privacy Scrubber
// -----------------------------------------------------------------------------

object ExifPrivacyTool {
    private val SENSITIVE_TAGS = listOf(
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_SOFTWARE,
        ExifInterface.TAG_ARTIST,
        ExifInterface.TAG_COPYRIGHT
    )

    suspend fun readMetadata(file: File): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val exif = ExifInterface(file.absolutePath)
            SENSITIVE_TAGS.mapNotNull { tag ->
                exif.getAttribute(tag)?.takeIf { it.isNotBlank() }?.let { tag to it }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun stripMetadata(file: File): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val exif = ExifInterface(file.absolutePath)
            var cleared = 0
            for (tag in SENSITIVE_TAGS) {
                if (!exif.getAttribute(tag).isNullOrBlank()) {
                    exif.setAttribute(tag, null)
                    cleared++
                }
            }
            exif.saveAttributes()
            cleared
        }
    }
}

// -----------------------------------------------------------------------------
// 11. Photo Batch Compressor
// -----------------------------------------------------------------------------

object PhotoCompressor {
    suspend fun compressImage(source: File, quality: Int = 75, maxDim: Int = 1920): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(source.absolutePath, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
                val bmp = BitmapFactory.decodeFile(source.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: error("Could not decode image")
                val outDir = File(source.parentFile, "Compressed").apply { mkdirs() }
                val dst = File(outDir, "${source.nameWithoutExtension}_c.jpg")
                FileOutputStream(dst).use { out ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(25, 95), out)
                }
                bmp.recycle()
                dst
            }
        }
}

// -----------------------------------------------------------------------------
// 12. APK Inspector & Split-APK (.apks / .xapk) Installer
// -----------------------------------------------------------------------------

data class ApkDetails(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val permissions: List<String>,
    val sha256Cert: String
)

object ApkInspector {
    @Suppress("DEPRECATION")
    fun inspect(context: Context, apkFile: File): Result<ApkDetails> = runCatching {
        val pm = context.packageManager
        val flags = PackageManager.GET_PERMISSIONS or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        val info = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: error("Not a valid APK file")
        info.applicationInfo?.let {
            it.sourceDir = apkFile.absolutePath
            it.publicSourceDir = apkFile.absolutePath
        }
        val label = info.applicationInfo?.loadLabel(pm)?.toString() ?: info.packageName
        val verCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        val sigBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            info.signatures?.firstOrNull()?.toByteArray()
        }
        val sha256 = sigBytes?.let {
            MessageDigest.getInstance("SHA-256").digest(it).joinToString(":") { b -> "%02X".format(b.toInt() and 255) }
        } ?: "Unknown"
        ApkDetails(
            appName = label,
            packageName = info.packageName,
            versionName = info.versionName ?: "?",
            versionCode = verCode,
            minSdk = info.applicationInfo?.minSdkVersion ?: 0,
            targetSdk = info.applicationInfo?.targetSdkVersion ?: 0,
            permissions = info.requestedPermissions?.toList().orEmpty(),
            sha256Cert = sha256
        )
    }

    suspend fun installSplitBundle(context: Context, bundleFile: File): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val tmpDir = File(context.cacheDir, "split_apk_${System.currentTimeMillis()}").apply { mkdirs() }
            ZipFile(bundleFile).extractAll(tmpDir.absolutePath)
            val apks = tmpDir.walkTopDown().filter { it.isFile && it.extension.equals("apk", true) }.toList()
            require(apks.isNotEmpty()) { "No APK splits found inside bundle" }
            val pi = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            val sessionId = pi.createSession(params)
            val session = pi.openSession(sessionId)
            session.use { s ->
                for (apk in apks) {
                    s.openWrite(apk.name, 0, apk.length()).use { out ->
                        FileInputStream(apk).use { input -> input.copyTo(out) }
                        s.fsync(out)
                    }
                }
                val intent = android.content.Intent(context, com.glarry.filemanager.MainActivity::class.java)
                val piIntent = android.app.PendingIntent.getActivity(
                    context, sessionId, intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE
                )
                s.commit(piIntent.intentSender)
            }
            "Launched installer for ${apks.size} APK split(s)"
        }
    }
}

// -----------------------------------------------------------------------------
// 13. SQLite / CSV / JSON Structured Inspector
// -----------------------------------------------------------------------------

object StructuredDataInspector {
    suspend fun formatJson(file: File): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val text = file.readText().trim()
            if (text.startsWith("{")) JSONObject(text).toString(2)
            else if (text.startsWith("[")) JSONArray(text).toString(2)
            else text
        }
    }

    suspend fun readCsvRows(file: File, maxRows: Int = 100): Result<List<List<String>>> = withContext(Dispatchers.IO) {
        runCatching {
            file.useLines { lines ->
                lines.take(maxRows).map { line -> line.split(',').map { it.trim().trim('"') } }.toList()
            }
        }
    }

    suspend fun readSqliteTables(file: File): Result<Map<String, List<List<String>>>> = withContext(Dispatchers.IO) {
        runCatching {
            val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            val result = linkedMapOf<String, List<List<String>>>()
            db.use {
                val tables = mutableListOf<String>()
                it.rawQuery("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name", null).use { c ->
                    while (c.moveToNext()) tables.add(c.getString(0))
                }
                for (t in tables.take(15)) {
                    val rows = mutableListOf<List<String>>()
                    it.rawQuery("SELECT * FROM \"$t\" LIMIT 30", null).use { c ->
                        rows.add(c.columnNames.toList())
                        while (c.moveToNext()) {
                            rows.add((0 until c.columnCount).map { idx ->
                                runCatching { c.getString(idx) ?: "NULL" }.getOrDefault("<BLOB>")
                            })
                        }
                    }
                    result[t] = rows
                }
            }
            result
        }
    }
}
