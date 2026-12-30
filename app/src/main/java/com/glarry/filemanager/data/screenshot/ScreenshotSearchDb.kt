package com.glarry.filemanager.data.screenshot

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.glarry.filemanager.core.common.Formatters
import java.io.File

data class ScreenshotSearchHit(
    val file: File,
    val ocrText: String,
    val labels: String,
    val noteText: String,
    val tags: String,
    val snippet: String?,
    val score: Int,
    val matchedViaAppGroup: Boolean = false
)

/**
 * Mark-style local SQLite visual + text screenshot search engine (v2).
 * Combines:
 *  1. On-device OCR text (ML Kit Text Recognition)
 *  2. On-device AI Visual Labels (ML Kit Image Labeling — finds "Toy", "Game", "Food", etc. with zero text!)
 *  3. Smart semantic category tags ("Chats", "Games", "Payments", "Bills", "Settings", "Code", ...)
 *  4. App-hash context grouping (OxygenOS/ColorOS/MIUI/Samsung filenames) so searching "Calculator"
 *     also surfaces Settings & Dashboard screenshots captured from that exact same app!
 */
class ScreenshotSearchDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_META (
                path TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                folder TEXT NOT NULL,
                app_hash TEXT NOT NULL,
                modified_ms INTEGER NOT NULL,
                size_bytes INTEGER NOT NULL,
                date_label TEXT NOT NULL,
                ocr_text TEXT NOT NULL,
                labels TEXT NOT NULL,
                note_text TEXT NOT NULL,
                tags TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_meta_modified ON $TABLE_META(modified_ms DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_meta_apphash ON $TABLE_META(app_hash)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_META")
        onCreate(db)
    }

    fun getIndexedSignatures(): Map<String, Pair<Long, Long>> {
        val map = HashMap<String, Pair<Long, Long>>()
        readableDatabase.rawQuery("SELECT path, modified_ms, size_bytes FROM $TABLE_META", null).use { c ->
            while (c.moveToNext()) {
                map[c.getString(0)] = c.getLong(1) to c.getLong(2)
            }
        }
        return map
    }

    fun countIndexed(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_META", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun upsert(
        file: File,
        ocrText: String,
        noteText: String,
        labels: String = ""
    ) {
        val cleanOcr = ocrText.trim().take(8000)
        val cleanLabels = labels.trim().take(600)
        val cleanNote = noteText.trim().take(1000)
        val appHash = extractAppHash(file.name)
        val tags = computeSmartTags(cleanOcr, cleanLabels, file.name)
        val values = ContentValues().apply {
            put("path", file.absolutePath)
            put("name", file.name)
            put("folder", file.parentFile?.name.orEmpty())
            put("app_hash", appHash)
            put("modified_ms", file.lastModified())
            put("size_bytes", file.length())
            put("date_label", Formatters.formatDate(file.lastModified()))
            put("ocr_text", cleanOcr)
            put("labels", cleanLabels)
            put("note_text", cleanNote)
            put("tags", tags)
        }
        writableDatabase.insertWithOnConflict(TABLE_META, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun updateNote(path: String, noteText: String) {
        val values = ContentValues().apply { put("note_text", noteText.trim().take(1000)) }
        writableDatabase.update(TABLE_META, values, "path = ?", arrayOf(path))
    }

    fun deletePath(path: String) {
        writableDatabase.delete(TABLE_META, "path = ?", arrayOf(path))
    }

    fun pruneMissing(existingPaths: Set<String>) {
        val db = writableDatabase
        val toDelete = mutableListOf<String>()
        db.rawQuery("SELECT path FROM $TABLE_META", null).use { c ->
            while (c.moveToNext()) {
                val p = c.getString(0)
                if (p !in existingPaths) toDelete.add(p)
            }
        }
        if (toDelete.isEmpty()) return
        db.beginTransaction()
        try {
            toDelete.forEach { db.delete(TABLE_META, "path = ?", arrayOf(it)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Returns the most common AI visual labels discovered in the user's screenshots. */
    fun getTopVisualLabels(limit: Int = 8): List<String> {
        val counts = HashMap<String, Int>()
        val skip = setOf("screenshot", "text", "font", "rectangle", "design", "line", "material property", "brand", "pattern", "parallel")
        readableDatabase.rawQuery("SELECT labels FROM $TABLE_META WHERE labels != '' LIMIT 600", null).use { c ->
            while (c.moveToNext()) {
                c.getString(0).split('|').forEach { raw ->
                    val lbl = raw.trim()
                    if (lbl.length >= 3 && lbl.lowercase() !in skip) {
                        counts[lbl] = (counts[lbl] ?: 0) + 1
                    }
                }
            }
        }
        return counts.entries.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    /**
     * Mark-style 2-stage search:
     *  Stage 1: Direct multi-token AND match across OCR text, AI visual labels, smart tags, notes, folder, name, date.
     *  Stage 2: App-hash expansion — pulls in related screenshots captured from the exact same app
     *           (e.g., searching "Calculator" also returns Settings/Dashboard from that same app!).
     */
    fun search(rawQuery: String, limit: Int = 240): List<ScreenshotSearchHit> {
        val tokens = rawQuery.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()

        val clauses = tokens.joinToString(" AND ") {
            "(LOWER(ocr_text) LIKE ? OR LOWER(labels) LIKE ? OR LOWER(note_text) LIKE ? OR LOWER(tags) LIKE ? OR LOWER(folder) LIKE ? OR LOWER(name) LIKE ? OR LOWER(date_label) LIKE ?)"
        }
        val args = ArrayList<String>(tokens.size * 7)
        tokens.forEach { t ->
            val like = "%$t%"
            repeat(7) { args.add(like) }
        }

        val hitsByPath = LinkedHashMap<String, ScreenshotSearchHit>()
        val appHashHits = HashMap<String, Int>()
        val sql = """
            SELECT path, ocr_text, labels, note_text, tags, name, folder, app_hash
            FROM $TABLE_META
            WHERE $clauses
            ORDER BY modified_ms DESC
            LIMIT 500
        """.trimIndent()

        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                val path = c.getString(0)
                val f = File(path)
                if (!f.isFile) continue
                val ocr = c.getString(1)
                val labels = c.getString(2)
                val note = c.getString(3)
                val tags = c.getString(4)
                val name = c.getString(5).lowercase()
                val folder = c.getString(6).lowercase()
                val appHash = c.getString(7)

                val ocrLow = ocr.lowercase()
                val labelsLow = labels.lowercase()
                val noteLow = note.lowercase()
                val tagsLow = tags.lowercase()

                var score = 0
                var strongTextOrLabelMatch = false
                tokens.forEach { t ->
                    if (noteLow.contains(t)) { score += 12; strongTextOrLabelMatch = true }
                    if (labelsLow.contains(t)) { score += 10; strongTextOrLabelMatch = true }
                    if (ocrLow.contains(t)) { score += 7; strongTextOrLabelMatch = true }
                    if (tagsLow.contains(t)) score += 5
                    if (folder.contains(t)) score += 3
                    if (name.contains(t)) score += 2
                }
                if (strongTextOrLabelMatch && appHash.isNotBlank()) {
                    appHashHits[appHash] = (appHashHits[appHash] ?: 0) + 1
                }
                val snippet = buildSnippet(note, labels, ocr, tokens.first())
                hitsByPath[path] = ScreenshotSearchHit(f, ocr, labels, note, tags, snippet, score, false)
            }
        }

        // Stage 2: App-hash context grouping (only for specific queries, not broad smart-tag chips)
        val isGenericCategory = tokens.size == 1 && tokens.first() in genericCategories
        if (!isGenericCategory && rawQuery.trim().length >= 3 && appHashHits.isNotEmpty()) {
            val strongHashes = appHashHits.entries
                .filter { it.value >= 1 }
                .sortedByDescending { it.value }
                .take(2)
                .map { it.key }

            if (strongHashes.isNotEmpty()) {
                val placeholders = strongHashes.joinToString(",") { "?" }
                val groupSql = """
                    SELECT path, ocr_text, labels, note_text, tags, app_hash
                    FROM $TABLE_META
                    WHERE app_hash IN ($placeholders)
                    ORDER BY modified_ms DESC
                    LIMIT 120
                """.trimIndent()
                readableDatabase.rawQuery(groupSql, strongHashes.toTypedArray()).use { c ->
                    while (c.moveToNext()) {
                        val path = c.getString(0)
                        if (path in hitsByPath) continue
                        val f = File(path)
                        if (!f.isFile) continue
                        val ocr = c.getString(1)
                        val labels = c.getString(2)
                        val note = c.getString(3)
                        val tags = c.getString(4)
                        hitsByPath[path] = ScreenshotSearchHit(
                            file = f,
                            ocrText = ocr,
                            labels = labels,
                            noteText = note,
                            tags = tags,
                            snippet = "Same app",
                            score = 1,
                            matchedViaAppGroup = true
                        )
                    }
                }
            }
        }

        return hitsByPath.values
            .sortedWith(compareByDescending<ScreenshotSearchHit> { it.score }.thenByDescending { it.file.lastModified() })
            .take(limit)
    }

    private fun buildSnippet(note: String, labels: String, ocr: String, token: String): String? {
        if (note.isNotBlank() && note.lowercase().contains(token)) {
            return "Note: ${note.replace('\n', ' ').trim().take(80)}"
        }
        if (labels.isNotBlank() && labels.lowercase().contains(token)) {
            return "AI: ${labels.split('|').take(4).joinToString(", ")}"
        }
        if (ocr.isBlank()) return null
        val low = ocr.lowercase()
        val idx = low.indexOf(token)
        if (idx < 0) return null
        val start = (idx - 22).coerceAtLeast(0)
        val end = (idx + token.length + 46).coerceAtMost(ocr.length)
        val slice = ocr.substring(start, end).replace(Regex("\\s+"), " ").trim()
        return buildString {
            if (start > 0) append("…")
            append(slice)
            if (end < ocr.length) append("…")
        }
    }

    companion object {
        private const val DB_NAME = "snap_search.db"
        private const val DB_VERSION = 2
        private const val TABLE_META = "screenshots_meta"

        private val genericCategories = setOf(
            "chats", "chat", "games", "game", "toy", "payments", "payment", "upi",
            "otp", "bills", "bill", "links", "link", "qr", "food", "settings",
            "code", "email", "phone", "shopping"
        )

        @Volatile
        private var instance: ScreenshotSearchDb? = null

        fun get(context: Context): ScreenshotSearchDb {
            return instance ?: synchronized(this) {
                instance ?: ScreenshotSearchDb(context).also { instance = it }
            }
        }

        /**
         * Extracts app identifier hash/name from common Android screenshot filenames:
         *  - ColorOS/OxygenOS: Screenshot_2026-12-30-14-51-45-00_98739e7926ca6e3d093189f3b7118eca.jpg -> 98739e79...
         *  - MIUI/HyperOS: Screenshot_2026-12-30-14-51-45_com.whatsapp.jpg -> com.whatsapp
         *  - Samsung: Screenshot_20261230_145145_WhatsApp.jpg -> whatsapp
         */
        fun extractAppHash(fileName: String): String {
            val base = fileName.substringBeforeLast('.')
            val hexMatch = Regex("_([0-9a-fA-F]{16,40})$").find(base)
            if (hexMatch != null) return hexMatch.groupValues[1].lowercase()
            val pkgMatch = Regex("_([a-zA-Z0-9]+\\.[a-zA-Z0-9._]+)$").find(base)
            if (pkgMatch != null) return pkgMatch.groupValues[1].lowercase()
            val samsungMatch = Regex("^Screenshot_\\d{8}[_-]\\d{6}_([A-Za-z][A-Za-z0-9 ]+)$").find(base)
            if (samsungMatch != null) return samsungMatch.groupValues[1].trim().lowercase()
            return ""
        }

        /** Auto-tags screenshots from OCR text + ML Kit AI visual labels for Mark-style smart search chips. */
        fun computeSmartTags(ocrText: String, labels: String, fileName: String): String {
            val low = "$ocrText $labels $fileName".lowercase()
            val tags = mutableListOf<String>()
            if (Regex("(last seen|typing|voice call|message timer|reply|delivered|online|tell me|bhai|yaar|chat|telegram|whatsapp|dm|subscribers|pinned message|leave a comment)").containsMatchIn(low)) {
                tags.add("chats chat message conversation")
            }
            if (Regex("(game|toy|cartoon|joystick|arcade|hunter|assassin|revive|tic tac toe|score|enemies|freeze|level|coins|best)").containsMatchIn(low)) {
                tags.add("games game toy play")
            }
            if (Regex("(upi|₹|rs\\.?|inr|paid|payment|transaction|utr|gpay|phonepe|paytm|credited|debited|bank|cash sales|upi sales|ledger|credit)").containsMatchIn(low)) {
                tags.add("payments payment upi money paid finance")
            }
            if (Regex("(\\botp\\b|verification code|verify|security code|one[- ]time|passcode|login code)").containsMatchIn(low)) {
                tags.add("otp code verification login")
            }
            if (Regex("(invoice|receipt|bill|total|gst|tax|order #|subtotal|amount due|rate|qty|quantity|product name|price per)").containsMatchIn(low)) {
                tags.add("bills bill receipt invoice order calculator")
            }
            if (Regex("(food|dish|meal|cuisine|drink|fast food|dessert|recipe|biryani|chicken|sugar|salt|oil|ingredients|menu|restaurant)").containsMatchIn(low)) {
                tags.add("food recipe meal menu")
            }
            if (Regex("(settings|permissions|manage roles|changelog|feedback|dark mode|storage|app & store|currency)").containsMatchIn(low)) {
                tags.add("settings app preferences")
            }
            if (Regex("(cloudflare|github|api|json|kotlin|python|403|404|forbidden|console|terminal|gradle|commit|\\.apk|android|coloros)").containsMatchIn(low)) {
                tags.add("code dev tech apk")
            }
            if (Regex("(https?://|www\\.|\\.com\\b|\\.in\\b|\\.org\\b)").containsMatchIn(low)) {
                tags.add("links link url web website")
            }
            if (Regex("(qr|barcode|scan)").containsMatchIn(low)) {
                tags.add("qr code scan")
            }
            if (Regex("@[a-z0-9.-]+\\.[a-z]{2,}").containsMatchIn(low)) {
                tags.add("email mail contact")
            }
            if (Regex("(\\+?\\d{1,3}[- ]?)?[6-9]\\d{9}").containsMatchIn(low)) {
                tags.add("phone number call contact")
            }
            if (Regex("(amazon|flipkart|cart|delivery|tracking|discount|offer|prime|shipped)").containsMatchIn(low)) {
                tags.add("shopping order delivery")
            }
            return tags.joinToString(" ")
        }
    }
}
