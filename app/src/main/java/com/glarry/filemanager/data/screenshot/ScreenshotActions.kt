package com.glarry.filemanager.data.screenshot

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.media.MediaScannerConnection
import android.os.Environment
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Persistent metadata store for Mark-style screenshot actions:
 * Pinned screenshots, attached notes, and user-created collections.
 */
object ScreenshotMetadataStore {
    private const val PREFS = "screenshot_metadata_prefs"
    private const val KEY_PINNED = "pinned_paths"
    private const val KEY_NOTES = "notes_json"
    private const val KEY_COLLECTIONS = "collections_json"
    private const val KEY_OCR = "ocr_index_json"

    private val defaultCollections = listOf("Receipts", "Chats", "Work", "IDs", "Memes")

    private val _pinned = MutableStateFlow<Set<String>>(emptySet())
    val pinned: StateFlow<Set<String>> = _pinned.asStateFlow()

    private val _notes = MutableStateFlow<Map<String, String>>(emptyMap())
    val notes: StateFlow<Map<String, String>> = _notes.asStateFlow()

    private val _ocrIndex = MutableStateFlow<Map<String, String>>(emptyMap())
    val ocrIndex: StateFlow<Map<String, String>> = _ocrIndex.asStateFlow()

    private val _collections = MutableStateFlow(defaultCollections)
    val collections: StateFlow<List<String>> = _collections.asStateFlow()

    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _pinned.value = prefs.getStringSet(KEY_PINNED, emptySet())?.toSet().orEmpty()
            _notes.value = runCatching {
                val obj = JSONObject(prefs.getString(KEY_NOTES, "{}") ?: "{}")
                buildMap {
                    obj.keys().forEach { k ->
                        val v = obj.optString(k, "")
                        if (v.isNotBlank()) put(k, v)
                    }
                }
            }.getOrDefault(emptyMap())
            _ocrIndex.value = runCatching {
                val obj = JSONObject(prefs.getString(KEY_OCR, "{}") ?: "{}")
                buildMap {
                    obj.keys().forEach { k ->
                        put(k, obj.optString(k, ""))
                    }
                }
            }.getOrDefault(emptyMap())
            _collections.value = runCatching {
                val raw = prefs.getString(KEY_COLLECTIONS, null)
                if (raw.isNullOrBlank()) defaultCollections
                else {
                    val arr = JSONArray(raw)
                    val list = buildList {
                        for (i in 0 until arr.length()) {
                            val name = arr.optString(i, "").trim()
                            if (name.isNotEmpty()) add(name)
                        }
                    }
                    if (list.isEmpty()) defaultCollections else list
                }
            }.getOrDefault(defaultCollections)
            loaded = true
        }
    }

    fun isPinned(context: Context, path: String): Boolean {
        ensureLoaded(context)
        return path in _pinned.value
    }

    /** Toggles pin state and returns the new pinned status. */
    fun togglePin(context: Context, path: String): Boolean {
        ensureLoaded(context)
        val current = _pinned.value.toMutableSet()
        val nowPinned = if (path in current) {
            current.remove(path)
            false
        } else {
            current.add(path)
            true
        }
        _pinned.value = current
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_PINNED, current).apply()
        if (nowPinned) {
            ScreenshotAutoDeleteManager.keep(context, path)
        }
        return nowPinned
    }

    fun getNote(context: Context, path: String): String {
        ensureLoaded(context)
        return _notes.value[path].orEmpty()
    }

    fun setNote(context: Context, path: String, note: String) {
        ensureLoaded(context)
        val clean = note.trim()
        val updated = _notes.value.toMutableMap()
        if (clean.isEmpty()) updated.remove(path) else updated[path] = clean
        _notes.value = updated
        val obj = JSONObject()
        updated.forEach { (k, v) -> obj.put(k, v) }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_NOTES, obj.toString()).apply()
        runCatching {
            val db = ScreenshotSearchDb.get(context)
            db.updateNote(path, clean)
            val f = File(path)
            if (f.isFile && path !in db.getIndexedSignatures()) {
                db.upsert(f, _ocrIndex.value[path].orEmpty(), clean)
            }
        }
    }

    /** Stores extracted OCR text into SQLite FTS DB and in-memory cache. */
    fun setOcrText(context: Context, path: String, extracted: String) {
        ensureLoaded(context)
        val clean = extracted.trim().take(8000)
        val f = File(path)
        runCatching {
            if (f.isFile) {
                ScreenshotSearchDb.get(context).upsert(f, clean, _notes.value[path].orEmpty())
            }
        }
        val updated = _ocrIndex.value.toMutableMap()
        updated[path] = clean.take(1200)
        _ocrIndex.value = updated
    }

    fun createCollection(context: Context, rawName: String): String? {
        ensureLoaded(context)
        val clean = rawName.trim().replace(Regex("[/\\\\:*?\"<>|]"), "").take(32)
        if (clean.isEmpty()) return null
        val updated = (_collections.value + clean).distinctBy { it.lowercase() }
        _collections.value = updated
        val arr = JSONArray()
        updated.forEach { arr.put(it) }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_COLLECTIONS, arr.toString()).apply()
        return clean
    }

    fun collectionsRoot(): File {
        val pic = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        return File(pic, "Screenshots/Collections")
    }

    fun moveToCollection(context: Context, file: File, collectionName: String): Result<File> = runCatching {
        val safeName = createCollection(context, collectionName) ?: error("Invalid collection name")
        val targetDir = File(collectionsRoot(), safeName).apply { mkdirs() }
        var dest = File(targetDir, file.name)
        if (dest.exists()) {
            val base = file.nameWithoutExtension
            val ext = file.extension
            dest = File(targetDir, "${base}_${System.currentTimeMillis()}.$ext")
        }
        val moved = file.renameTo(dest)
        if (!moved) {
            file.inputStream().use { input -> dest.outputStream().use { input.copyTo(it) } }
            if (dest.length() == file.length()) file.delete()
        }
        // Carry over pin/note metadata to new path
        ensureLoaded(context)
        val oldPath = file.absolutePath
        val newPath = dest.absolutePath
        if (oldPath in _pinned.value) {
            val p = _pinned.value.toMutableSet().apply { remove(oldPath); add(newPath) }
            _pinned.value = p
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(KEY_PINNED, p).apply()
        }
        _notes.value[oldPath]?.let { existingNote ->
            setNote(context, oldPath, "")
            setNote(context, newPath, existingNote)
        }
        _ocrIndex.value[oldPath]?.let { existingOcr ->
            setOcrText(context, newPath, existingOcr)
        }
        ScreenshotAutoDeleteManager.keep(context, oldPath)
        MediaScannerConnection.scanFile(context, arrayOf(oldPath, newPath), null, null)
        dest
    }
}

/**
 * Pure utility functions powering Mark-style screenshot actions:
 * OCR (Copy text), QR/Barcode Scan, and single-page PDF Export.
 */
object ScreenshotTools {

    fun copyToClipboard(context: Context, label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun decodeForProcessing(file: File, maxDimension: Int = 1800): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()

    /** Real offline QR & barcode scan using ZXing pure Java decoder. */
    fun scanQrCode(file: File): Result<String> = runCatching {
        val bmp = decodeForProcessing(file, 1600) ?: error("Could not read screenshot")
        try {
            val w = bmp.width
            val h = bmp.height
            val pixels = IntArray(w * h)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)
            val source = RGBLuminanceSource(w, h, pixels)
            val hints = mapOf(DecodeHintType.TRY_HARDER to true)
            val reader = MultiFormatReader()
            val result = runCatching {
                reader.decode(BinaryBitmap(HybridBinarizer(source)), hints)
            }.recoverCatching {
                reader.decode(BinaryBitmap(HybridBinarizer(source.invert())), hints)
            }.getOrElse {
                error("No QR code or barcode found")
            }
            result.text
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    /** Real on-device OCR using unbundled Play Services ML Kit Text Recognition. */
    fun extractTextOcr(file: File, onResult: (Result<String>) -> Unit) {
        val bmp = decodeForProcessing(file, 2000)
        if (bmp == null) {
            onResult(Result.failure(IllegalStateException("Could not read screenshot")))
            return
        }
        runCatching {
            val image = InputImage.fromBitmap(bmp, 0)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val text = visionText.text.trim()
                    if (!bmp.isRecycled) bmp.recycle()
                    if (text.isEmpty()) {
                        onResult(Result.failure(NoSuchElementException("No readable text found")))
                    } else {
                        onResult(Result.success(text))
                    }
                }
                .addOnFailureListener { err ->
                    if (!bmp.isRecycled) bmp.recycle()
                    onResult(Result.failure(err))
                }
        }.onFailure { err ->
            if (!bmp.isRecycled) bmp.recycle()
            onResult(Result.failure(err))
        }
    }

    /** Exports a screenshot to a clean PDF in Documents/CLOUD_PDFs using built-in PdfDocument. */
    fun exportToPdf(context: Context, file: File): Result<File> = runCatching {
        val bmp = decodeForProcessing(file, 2200) ?: error("Could not read screenshot")
        val doc = PdfDocument()
        try {
            val pageW = 595 // A4 width in PostScript points (72 dpi)
            val scale = pageW.toFloat() / bmp.width.toFloat()
            val pageH = (bmp.height * scale).toInt().coerceAtLeast(100)
            val info = PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()
            val page = doc.startPage(info)
            val canvas: Canvas = page.canvas
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(bmp, null, Rect(0, 0, pageW, pageH), Paint(Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(page)

            val outDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                "CLOUD_PDFs"
            ).apply { mkdirs() }
            val safeBase = file.nameWithoutExtension.take(64).ifBlank { "screenshot" }
            var outFile = File(outDir, "$safeBase.pdf")
            if (outFile.exists()) {
                outFile = File(outDir, "${safeBase}_${System.currentTimeMillis()}.pdf")
            }
            FileOutputStream(outFile).use { doc.writeTo(it) }
            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf("application/pdf"), null)
            outFile
        } finally {
            doc.close()
            if (!bmp.isRecycled) bmp.recycle()
        }
    }
}

/**
 * Background OCR indexer that extracts text from ALL screenshots using bundled on-device ML Kit
 * and saves it into [ScreenshotSearchDb] (SQLite) so Snap Search is instant (<5ms) & 100% offline.
 */
object ScreenshotOcrIndexer {
    private val _isIndexing = MutableStateFlow(false)
    val isIndexing: StateFlow<Boolean> = _isIndexing.asStateFlow()

    private val _doneCount = MutableStateFlow(0)
    val doneCount: StateFlow<Int> = _doneCount.asStateFlow()

    private val _totalCount = MutableStateFlow(0)
    val totalCount: StateFlow<Int> = _totalCount.asStateFlow()

    private val _indexedCount = MutableStateFlow(0)
    val indexedCount: StateFlow<Int> = _indexedCount.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _topLabels = MutableStateFlow<List<String>>(emptyList())
    val topLabels: StateFlow<List<String>> = _topLabels.asStateFlow()

    @Volatile
    private var cancelRequested = false

    fun stop() {
        cancelRequested = true
    }

    fun refreshIndexedCount(context: Context) {
        runCatching {
            val db = ScreenshotSearchDb.get(context)
            _indexedCount.value = db.countIndexed()
            _topLabels.value = db.getTopVisualLabels(8)
        }
    }

    /** Immediately indexes one newly captured screenshot with BOTH OCR text + AI visual labels. */
    fun indexSingle(context: Context, file: File) {
        if (!file.isFile) return
        val app = context.applicationContext
        ScreenshotMetadataStore.ensureLoaded(app)
        val bmp = ScreenshotTools.decodeForProcessing(file, 1400) ?: return
        val image = InputImage.fromBitmap(bmp, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val labeler = ImageLabeling.getClient(
            ImageLabelerOptions.Builder().setConfidenceThreshold(0.45f).build()
        )
        var ocrDone = false
        var labelDone = false
        var ocrText = ""
        var labelText = ""
        fun finishIfReady() {
            if (!ocrDone || !labelDone) return
            if (!bmp.isRecycled) bmp.recycle()
            runCatching { recognizer.close() }
            runCatching { labeler.close() }
            runCatching {
                val db = ScreenshotSearchDb.get(app)
                db.upsert(file, ocrText, ScreenshotMetadataStore.getNote(app, file.absolutePath), labelText)
                _indexedCount.value = db.countIndexed()
            }
        }
        recognizer.process(image)
            .addOnSuccessListener { ocrText = it.text.orEmpty() }
            .addOnCompleteListener { ocrDone = true; finishIfReady() }
        labeler.process(image)
            .addOnSuccessListener { labels -> labelText = labels.joinToString("|") { it.text } }
            .addOnCompleteListener { labelDone = true; finishIfReady() }
    }

    suspend fun indexAllPending(context: Context, files: List<File>) {
        if (_isIndexing.value) return
        val app = context.applicationContext
        ScreenshotMetadataStore.ensureLoaded(app)
        val db = ScreenshotSearchDb.get(app)

        // Cleanup deleted screenshots from index
        val existingSet = files.mapTo(HashSet(files.size)) { it.absolutePath }
        runCatching { db.pruneMissing(existingSet) }

        val sigs = runCatching { db.getIndexedSignatures() }.getOrDefault(emptyMap())
        val pending = files.filter { f ->
            if (!f.isFile) return@filter false
            val sig = sigs[f.absolutePath]
            sig == null || sig.first != f.lastModified() || sig.second != f.length()
        }
        _indexedCount.value = runCatching { db.countIndexed() }.getOrDefault(0)
        _topLabels.value = runCatching { db.getTopVisualLabels(8) }.getOrDefault(emptyList())
        if (pending.isEmpty()) return

        cancelRequested = false
        _lastError.value = null
        _isIndexing.value = true
        _doneCount.value = 0
        _totalCount.value = pending.size

        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val labeler = ImageLabeling.getClient(
            ImageLabelerOptions.Builder().setConfidenceThreshold(0.45f).build()
        )
        try {
            val notesSnapshot = ScreenshotMetadataStore.notes.value
            for ((idx, file) in pending.withIndex()) {
                if (cancelRequested) break
                val bmp = ScreenshotTools.decodeForProcessing(file, 1400)
                var ocrText: String? = ""
                var labelText = ""
                var errMsg: String? = null
                if (bmp != null) {
                    try {
                        val image = InputImage.fromBitmap(bmp, 0)
                        val ocrPair = kotlinx.coroutines.suspendCancellableCoroutine<Pair<String?, String?>> { cont ->
                            recognizer.process(image)
                                .addOnSuccessListener { res ->
                                    if (cont.isActive) cont.resume(res.text.orEmpty() to null) {}
                                }
                                .addOnFailureListener { err ->
                                    if (cont.isActive) cont.resume(null to (err.message ?: "OCR error")) {}
                                }
                        }
                        ocrText = ocrPair.first
                        errMsg = ocrPair.second
                        labelText = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                            labeler.process(image)
                                .addOnSuccessListener { labels ->
                                    val joined = labels.joinToString("|") { it.text }
                                    if (cont.isActive) cont.resume(joined) {}
                                }
                                .addOnFailureListener {
                                    if (cont.isActive) cont.resume("") {}
                                }
                        }
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                }

                if (ocrText != null || labelText.isNotEmpty()) {
                    runCatching {
                        db.upsert(file, ocrText.orEmpty(), notesSnapshot[file.absolutePath].orEmpty(), labelText)
                    }
                    _indexedCount.value = runCatching { db.countIndexed() }.getOrDefault(_indexedCount.value)
                    if (idx % 12 == 0) {
                        _topLabels.value = runCatching { db.getTopVisualLabels(8) }.getOrDefault(_topLabels.value)
                    }
                } else if (errMsg != null) {
                    _lastError.value = errMsg
                }
                _doneCount.value = idx + 1
            }
        } finally {
            runCatching { recognizer.close() }
            runCatching { labeler.close() }
            _indexedCount.value = runCatching { db.countIndexed() }.getOrDefault(_indexedCount.value)
            _topLabels.value = runCatching { db.getTopVisualLabels(8) }.getOrDefault(_topLabels.value)
            _isIndexing.value = false
        }
    }
}
