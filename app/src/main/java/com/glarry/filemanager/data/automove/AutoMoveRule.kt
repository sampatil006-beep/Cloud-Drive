package com.glarry.filemanager.data.automove

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.util.UUID

enum class AutoMoveCategory(val id: String, val label: String, val extensions: Set<String>) {
    ALL("ALL", "All Files", emptySet()),
    APK("APK", "APK", setOf("apk", "xapk", "apks", "aab")),
    AUDIO("AUDIO", "Audio (MP3…)", setOf("mp3", "m4a", "flac", "wav", "aac", "ogg", "opus", "wma", "amr", "m4b")),
    VIDEO("VIDEO", "Videos", setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "flv", "m4v")),
    IMAGE("IMAGE", "Images", setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "dng", "raw")),
    DOC("DOC", "Docs / PDF", setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "rtf", "epub", "md")),
    ARCHIVE("ARCHIVE", "ZIP / Archives", setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz"));

    companion object {
        fun fromId(id: String): AutoMoveCategory? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

data class AutoMoveRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val enabled: Boolean = true,
    val sourcePaths: List<String>,
    val categories: Set<String> = setOf(AutoMoveCategory.ALL.id),
    val customExtensions: Set<String> = emptySet(),
    val destinationEmail: String,
    val destinationFolderId: String = "root",
    val destinationFolderName: String = "My Drive",
    val deleteAfterVerify: Boolean = true,
    val includeSubfolders: Boolean = false,
    val wifiOnly: Boolean = false,
    val lastRunAt: Long = 0L,
    val lastSummary: String? = null
) {
    fun fileTypesSummary(): String {
        val parts = mutableListOf<String>()
        if (AutoMoveCategory.ALL.id in categories) {
            parts += "All files"
        } else {
            categories.mapNotNull { AutoMoveCategory.fromId(it)?.label }.forEach { parts += it }
        }
        customExtensions.sorted().forEach { parts += ".$it" }
        return if (parts.isEmpty()) "None" else parts.joinToString(", ")
    }
}

object AutoMoveMatcher {
    private val IN_PROGRESS_EXTENSIONS = setOf(
        "crdownload", "part", "tmp", "opdownload", "download", "aria2", "ut", "partial"
    )
    private const val MIN_SETTLE_MS = 10_000L

    fun isProtectedPath(file: File): Boolean {
        val norm = file.absolutePath.replace('\\', '/').lowercase()
        return norm.contains("/android/data/") ||
            norm.contains("/android/obb/") ||
            norm.contains("/android/obj/") ||
            norm.endsWith("/android/data") ||
            norm.endsWith("/android/obb") ||
            norm.contains("/lost.dir/")
    }

    fun normalizeExtensions(raw: String): Set<String> =
        raw.split(',', ';', ' ', '\n')
            .map { it.trim().trimStart('.').lowercase() }
            .filter { it.isNotEmpty() && it.matches(Regex("[a-z0-9]{1,12}")) }
            .toSet()

    fun matchesFile(file: File, rule: AutoMoveRule, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!file.isFile || file.name.startsWith('.')) return false
        if (runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)) return false
        if (isProtectedPath(file)) return false
        if (file.length() <= 0L) return false
        // Skip files still being downloaded or copied.
        if (nowMs - file.lastModified() in 0 until MIN_SETTLE_MS) return false

        val ext = file.extension.lowercase()
        if (ext in IN_PROGRESS_EXTENSIONS) return false
        if (AutoMoveCategory.ALL.id in rule.categories) return true
        if (ext.isNotEmpty() && ext in rule.customExtensions) return true

        for (catId in rule.categories) {
            val cat = AutoMoveCategory.fromId(catId) ?: continue
            if (ext in cat.extensions) return true
        }
        return false
    }

    fun collectMatchingFiles(rule: AutoMoveRule): List<File> {
        val seen = HashSet<String>()
        val result = mutableListOf<File>()
        val now = System.currentTimeMillis()
        for (rawPath in rule.sourcePaths) {
            val dir = File(rawPath)
            if (!dir.isDirectory || isProtectedPath(dir)) continue
            val walker: Sequence<File> = if (rule.includeSubfolders) {
                dir.walkTopDown().onEnter { sub ->
                    sub == dir || (!sub.name.startsWith('.') && !isProtectedPath(sub))
                }
            } else {
                dir.listFiles().orEmpty().asSequence()
            }
            for (candidate in walker) {
                if (matchesFile(candidate, rule, now)) {
                    val key = runCatching { candidate.canonicalPath }.getOrDefault(candidate.absolutePath)
                    if (seen.add(key)) {
                        result.add(candidate)
                    }
                }
            }
        }
        return result.sortedBy { it.lastModified() }
    }
}

class AutoMoveStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("auto_move_rules", Context.MODE_PRIVATE)
    private val _rules = MutableStateFlow(readAll())
    val rules: StateFlow<List<AutoMoveRule>> = _rules.asStateFlow()

    fun getAll(): List<AutoMoveRule> = readAll()

    fun upsert(rule: AutoMoveRule) {
        val list = readAll().toMutableList()
        val idx = list.indexOfFirst { it.id == rule.id }
        if (idx >= 0) list[idx] = rule else list.add(rule)
        saveAll(list)
    }

    fun delete(ruleId: String) {
        saveAll(readAll().filterNot { it.id == ruleId })
    }

    fun setEnabled(ruleId: String, enabled: Boolean) {
        saveAll(readAll().map { if (it.id == ruleId) it.copy(enabled = enabled) else it })
    }

    fun updateStatus(ruleId: String, summary: String, runAt: Long = System.currentTimeMillis()) {
        saveAll(readAll().map {
            if (it.id == ruleId) it.copy(lastRunAt = runAt, lastSummary = summary) else it
        })
    }

    private fun readAll(): List<AutoMoveRule> {
        val raw = prefs.getString(KEY_RULES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val sources = o.optJSONArray("sourcePaths").toStringList()
                    val cats = o.optJSONArray("categories").toStringList().toSet()
                    val custom = o.optJSONArray("customExtensions").toStringList().toSet()
                    add(
                        AutoMoveRule(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            enabled = o.optBoolean("enabled", true),
                            sourcePaths = sources,
                            categories = if (cats.isEmpty() && custom.isEmpty()) setOf(AutoMoveCategory.ALL.id) else cats,
                            customExtensions = custom,
                            destinationEmail = o.getString("destinationEmail"),
                            destinationFolderId = o.optString("destinationFolderId", "root"),
                            destinationFolderName = o.optString("destinationFolderName", "My Drive"),
                            deleteAfterVerify = o.optBoolean("deleteAfterVerify", true),
                            includeSubfolders = o.optBoolean("includeSubfolders", false),
                            wifiOnly = o.optBoolean("wifiOnly", false),
                            lastRunAt = o.optLong("lastRunAt", 0L),
                            lastSummary = o.optString("lastSummary", "").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveAll(list: List<AutoMoveRule>) {
        val arr = JSONArray()
        for (rule in list) {
            arr.put(
                JSONObject().apply {
                    put("id", rule.id)
                    put("name", rule.name)
                    put("enabled", rule.enabled)
                    put("sourcePaths", JSONArray(rule.sourcePaths))
                    put("categories", JSONArray(rule.categories.toList()))
                    put("customExtensions", JSONArray(rule.customExtensions.toList()))
                    put("destinationEmail", rule.destinationEmail)
                    put("destinationFolderId", rule.destinationFolderId)
                    put("destinationFolderName", rule.destinationFolderName)
                    put("deleteAfterVerify", rule.deleteAfterVerify)
                    put("includeSubfolders", rule.includeSubfolders)
                    put("wifiOnly", rule.wifiOnly)
                    put("lastRunAt", rule.lastRunAt)
                    put("lastSummary", rule.lastSummary ?: "")
                }
            )
        }
        prefs.edit().putString(KEY_RULES, arr.toString()).apply()
        _rules.value = list
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) {
                val s = optString(i)
                if (s.isNotBlank()) add(s)
            }
        }
    }

    companion object {
        private const val KEY_RULES = "rules_json_v1"
    }
}
