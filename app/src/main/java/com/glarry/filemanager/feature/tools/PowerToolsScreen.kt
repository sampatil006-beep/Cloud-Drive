package com.glarry.filemanager.feature.tools

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.design.*
import com.glarry.filemanager.core.security.FastVault
import com.glarry.filemanager.core.tools.*
import com.glarry.filemanager.data.drive.ScheduledTrashPurgeWorker
import com.glarry.filemanager.data.screenshot.MarkOverlayManager
import com.glarry.filemanager.data.screenshot.ScreenshotAutoDeleteManager
import com.glarry.filemanager.data.screenshot.ScreenshotMetadataStore
import com.glarry.filemanager.data.screenshot.ScreenshotOcrIndexer
import com.glarry.filemanager.data.screenshot.ScreenshotSearchDb
import com.glarry.filemanager.data.screenshot.ScreenshotSearchHit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class ToolsTab(val label: String) {
    FILES("File Tools"),
    DRIVE("Drive Tools"),
    MARK("Snap")
}

@Composable
fun PowerToolsScreen(
    onBack: () -> Unit,
    onOpenFolder: (File) -> Unit = {}
) {
    val context = LocalContext.current
    val container = remember { (context.applicationContext as GlarryApp).container }
    val driveTools = container.drivePowerTools
    val accounts by container.repository.getDriveAccounts().collectAsState(initial = emptyList())
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var tab by remember { mutableStateOf(ToolsTab.FILES) }
    var showSwipeSort by remember { mutableStateOf(false) }
    var showNewCollectionDialog by remember { mutableStateOf(false) }
    var canOverlay by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(context)) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        canOverlay = android.provider.Settings.canDrawOverlays(context)
    }
    LaunchedEffect(Unit) { ScreenshotMetadataStore.ensureLoaded(context) }

    if (showSwipeSort) {
        SwipeSortScreen(onBack = { showSwipeSort = false })
        return
    }
    var busy by remember { mutableStateOf(false) }
    var resultTitle by remember { mutableStateOf<String?>(null) }
    var resultBody by remember { mutableStateOf("") }

    // Input dialog states
    var showPublicLinkDialog by remember { mutableStateOf(false) }
    var showFullTextDialog by remember { mutableStateOf(false) }
    var showSplitDialog by remember { mutableStateOf(false) }
    var showTrashPurgeDialog by remember { mutableStateOf(false) }
    var showBatchRenameDialog by remember { mutableStateOf(false) }
    var showOrganizerDialog by remember { mutableStateOf(false) }
    var showDiffDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }

    fun showResult(title: String, body: String) {
        resultTitle = title
        resultBody = body
    }

    fun resolveLocalPath(uri: Uri): File? = runCatching {
        val docId = DocumentsContract.getDocumentId(uri)
        val parts = docId.split(":", limit = 2)
        if (parts[0].equals("primary", true) && parts.size == 2) {
            File(Environment.getExternalStorageDirectory(), parts[1]).takeIf { it.exists() }
        } else null
    }.getOrNull()

    fun copyUriToTemp(uri: Uri): File? = runCatching {
        val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "picked_${System.currentTimeMillis()}"
        val dst = File(context.cacheDir, "tool_in/$name").apply { parentFile?.mkdirs() }
        context.contentResolver.openInputStream(uri)?.use { inp -> dst.outputStream().use { out -> inp.copyTo(out) } }
        dst
    }.getOrNull()

    var pendingFileAction by remember { mutableStateOf<String?>(null) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val action = pendingFileAction ?: return@rememberLauncherForActivityResult
        pendingFileAction = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            val f = withContext(Dispatchers.IO) { resolveLocalPath(uri) ?: copyUriToTemp(uri) }
            if (f == null) {
                busy = false
                snackbar.showSnackbar("Could not read selected file")
                return@launch
            }
            when (action) {
                "hash" -> {
                    val h = HashCalculator.compute(f)
                    showResult("Hashes: ${f.name}", "MD5:\n${h.md5}\n\nSHA-1:\n${h.sha1}\n\nSHA-256:\n${h.sha256}")
                }
                "exif_strip" -> {
                    val before = ExifPrivacyTool.readMetadata(f)
                    val stripped = ExifPrivacyTool.stripMetadata(f)
                    showResult(
                        "EXIF Scrubber: ${f.name}",
                        "Found ${before.size} metadata tag(s):\n" +
                            before.joinToString("\n") { "• ${it.first}: ${it.second}" } +
                            "\n\nResult: " + stripped.fold({ "Cleared $it tag(s)!" }, { "Error: ${it.message}" })
                    )
                }
                "photo_compress" -> {
                    val origSz = f.length()
                    val res = PhotoCompressor.compressImage(f, quality = 72, maxDim = 1920)
                    showResult(
                        "Photo Compressor",
                        res.fold(
                            { out -> "Original: ${Formatters.formatFileSize(origSz)}\nCompressed: ${Formatters.formatFileSize(out.length())}\nSaved to: ${out.absolutePath}" },
                            { "Failed: ${it.message}" }
                        )
                    )
                }
                "apk_inspect" -> {
                    val res = ApkInspector.inspect(context, f)
                    showResult(
                        "APK Inspector",
                        res.fold(
                            { d -> "App: ${d.appName}\nPackage: ${d.packageName}\nVersion: ${d.versionName} (${d.versionCode})\nSDK: min ${d.minSdk} / target ${d.targetSdk}\n\nSHA-256 Cert:\n${d.sha256Cert}\n\nPermissions (${d.permissions.size}):\n" + d.permissions.take(25).joinToString("\n") { "• ${it.substringAfterLast('.')}" } },
                            { "Failed: ${it.message}" }
                        )
                    )
                }
                "split_apk" -> {
                    val res = ApkInspector.installSplitBundle(context, f)
                    snackbar.showSnackbar(res.fold({ it }, { "Failed: ${it.message}" }))
                }
                "shred" -> {
                    val localOrig = resolveLocalPath(uri)
                    if (localOrig == null) {
                        snackbar.showSnackbar("Pick a direct file inside Internal Storage to shred")
                    } else {
                        val res = SecureShredder.shred(context, localOrig, passes = 2)
                        snackbar.showSnackbar(res.fold({ "Permanently shredded ${localOrig.name}" }, { "Failed: ${it.message}" }))
                    }
                }
                "merge" -> {
                    val localPart = resolveLocalPath(uri) ?: f
                    val res = FileSplitter.merge(localPart)
                    showResult("File Merger", res.fold({ "Merged into:\n${it.absolutePath}\n(${Formatters.formatFileSize(it.length())})" }, { "Failed: ${it.message}" }))
                }
                "inspect_data" -> {
                    val ext = f.extension.lowercase()
                    val text = when {
                        ext == "json" -> StructuredDataInspector.formatJson(f).getOrElse { "Invalid JSON: ${it.message}" }
                        ext == "csv" -> StructuredDataInspector.readCsvRows(f).fold(
                            { rows -> rows.joinToString("\n") { it.joinToString(" | ") } },
                            { "CSV error: ${it.message}" }
                        )
                        ext in setOf("db", "sqlite", "sqlite3") -> StructuredDataInspector.readSqliteTables(f).fold(
                            { tables ->
                                tables.entries.joinToString("\n\n") { (t, rows) ->
                                    "=== $t (${rows.size - 1} rows shown) ===\n" +
                                        rows.joinToString("\n") { it.joinToString(" | ") }
                                }
                            },
                            { "SQLite error: ${it.message}" }
                        )
                        else -> f.readText().take(8000)
                    }
                    showResult("Inspector: ${f.name}", text.take(12_000))
                }
            }
            busy = false
        }
    }

    Scaffold(
        topBar = {
            Surface(Modifier.fillMaxWidth(), color = PureWhite) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                        Column(Modifier.weight(1f)) {
                            Text("Power Tools", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("Files • Drive • Snap", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = AccentBlue, strokeWidth = 2.dp)
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ToolsTab.entries.forEach { t ->
                            FilterChip(
                                selected = tab == t,
                                onClick = { tab = t },
                                label = { Text(t.label) },
                                colors = glarryFilterChipColors(),
                                border = glarryFilterChipBorder(tab == t)
                            )
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = PureWhite
    ) { padding ->
        when (tab) {
            ToolsTab.FILES -> LazyColumn(
                Modifier.fillMaxSize().background(PureWhite).padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    ToolActionCard(Icons.Rounded.PieChart, "Storage Space Analyzer", "Top space-eating folders & largest files") {
                        scope.launch {
                            busy = true
                            val analysis = StorageAnalyzer.analyze(Environment.getExternalStorageDirectory())
                            busy = false
                            val body = buildString {
                                append("Total scanned: ${Formatters.formatFileSize(analysis.totalBytes)}\n\n")
                                append("Top Folders:\n")
                                analysis.folders.take(15).forEach {
                                    append("• ${it.file.name}: ${Formatters.formatFileSize(it.sizeBytes)} (${it.fileCount} files)\n")
                                }
                                append("\nLargest Files:\n")
                                analysis.largestFiles.take(15).forEach {
                                    append("• ${it.name}: ${Formatters.formatFileSize(it.length())}\n")
                                }
                            }
                            showResult("Storage Analyzer", body)
                        }
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.DriveFileRenameOutline, "Batch Rename (Downloads)", "Prefix, suffix, regex replace, numbering + Undo") {
                        showBatchRenameDialog = true
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.AutoAwesome, "Smart Auto-Organizer", "Sort Downloads by File Type or Year/Month + Undo") {
                        showOrganizerDialog = true
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.CleaningServices, "Empty Folders & Junk Cleaner", "Scan empty dirs, .tmp/.log/.chk & 0-byte files") {
                        scope.launch {
                            busy = true
                            val report = JunkCleaner.scan(Environment.getExternalStorageDirectory())
                            val removed = JunkCleaner.clean(context, report.junkFiles + report.zeroByteFiles + report.emptyFolders)
                            busy = false
                            showResult(
                                "Junk Cleaner",
                                "Found:\n• ${report.emptyFolders.size} empty folders\n• ${report.junkFiles.size} junk files (${Formatters.formatFileSize(report.totalJunkBytes)})\n• ${report.zeroByteFiles.size} zero-byte files\n\nCleaned $removed items safely."
                            )
                        }
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.VerifiedUser, "Hash / Checksum Calculator", "Compute MD5, SHA-1 & SHA-256 of any file") {
                        pendingFileAction = "hash"; filePicker.launch(arrayOf("*/*"))
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.CallSplit, "Split Large File", "Split any file into smaller MB parts (e.g. 500 MB)") {
                        showSplitDialog = true
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.CallMerge, "Merge Split Parts (.part001)", "Pick the first .part file to rebuild original") {
                        pendingFileAction = "merge"; filePicker.launch(arrayOf("*/*"))
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.DeleteForever, "Secure File Shredder", "Overwrite with random bytes before deleting") {
                        pendingFileAction = "shred"; filePicker.launch(arrayOf("*/*"))
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.CompareArrows, "Folder Diff & Compare", "Compare two phone folders for missing/changed files") {
                        showDiffDialog = true
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.HealthAndSafety, "Integrity Checker (Downloads)", "Detect corrupt ZIP, JPG/PNG, MP4 & 0-byte files") {
                        scope.launch {
                            busy = true
                            val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                            val (checked, issues) = IntegrityChecker.scan(dl)
                            busy = false
                            val body = if (issues.isEmpty()) "Scanned $checked files in Downloads.\nAll files passed integrity check!"
                            else "Scanned $checked files, found ${issues.size} issue(s):\n" + issues.joinToString("\n") { "• ${it.file.name}: ${it.reason}" }
                            showResult("Integrity Check", body)
                        }
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.PrivacyTip, "EXIF Metadata Scrubber", "View & strip GPS/camera tags from photos") {
                        pendingFileAction = "exif_strip"; filePicker.launch(arrayOf("image/*"))
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.Compress, "Photo Compressor", "Shrink JPEG size while keeping crisp quality") {
                        pendingFileAction = "photo_compress"; filePicker.launch(arrayOf("image/*"))
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.Android, "APK Inspector", "View permissions, SDK & SHA-256 cert before install") {
                        pendingFileAction = "apk_inspect"; filePicker.launch(arrayOf("*/*"))
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.InstallMobile, "Split-APK Installer (.apks/.xapk)", "Install multi-APK app bundles directly") {
                        pendingFileAction = "split_apk"; filePicker.launch(arrayOf("*/*"))
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.TableChart, "SQLite / CSV / JSON Viewer", "Inspect .db, .csv & .json right on phone") {
                        pendingFileAction = "inspect_data"; filePicker.launch(arrayOf("*/*"))
                    }
                }
                item {
                    ToolActionCard(Icons.Rounded.PushPin, "Pinned Folders & Home Shortcut", "Pin favorite folders to Home screen launcher") {
                        showPinDialog = true
                    }
                }
            }

            ToolsTab.DRIVE -> LazyColumn(
                Modifier.fillMaxSize().background(PureWhite).padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (accounts.isEmpty()) {
                    item {
                        Text("Connect a Google Drive account in the Drives tab to use Drive Power Tools.", color = TextSecondary)
                    }
                } else {
                    item {
                        val totalUsed = accounts.sumOf { it.usedStorageBytes }
                        val totalQuota = accounts.sumOf { it.totalStorageBytes }
                        ToolActionCard(
                            Icons.Rounded.CloudQueue,
                            "Pooled Drive Overview (${accounts.size} account${if (accounts.size == 1) "" else "s"})",
                            "${Formatters.formatFileSize(totalUsed)} / ${Formatters.formatFileSize(totalQuota)} combined"
                        ) {
                            val body = accounts.joinToString("\n\n") { a ->
                                "${a.email}\nUsed: ${Formatters.formatFileSize(a.usedStorageBytes)} / ${Formatters.formatFileSize(a.totalStorageBytes)}"
                            }
                            showResult("Pooled Storage Summary", body)
                        }
                    }
                    item {
                        ToolActionCard(Icons.Rounded.Link, "Save Public Drive Link → My Drive", "0 MB phone data server-side copy from URL") {
                            showPublicLinkDialog = true
                        }
                    }
                    item {
                        ToolActionCard(Icons.Rounded.FileCopy, "Cross-Drive Duplicate Finder", "Find identical MD5 files across ALL Gmail Drives") {
                            scope.launch {
                                busy = true
                                val groups = driveTools.findDuplicatesAcrossAccounts(accounts.map { it.email })
                                busy = false
                                val wasted = groups.sumOf { it.sizeBytes * (it.files.size - 1) }
                                val body = if (groups.isEmpty()) "No duplicate files found across connected Drives!"
                                else "Found ${groups.size} duplicate group(s)\nWasted space: ${Formatters.formatFileSize(wasted)}\n\n" +
                                    groups.take(20).joinToString("\n\n") { g ->
                                        "• ${Formatters.formatFileSize(g.sizeBytes)} × ${g.files.size}:\n" +
                                            g.files.joinToString("\n") { "  - ${it.name} (${it.accountEmail.substringBefore('@')})" }
                                    }
                                showResult("Cross-Drive Duplicates", body)
                            }
                        }
                    }
                    item {
                        ToolActionCard(Icons.Rounded.Shield, "Permissions & Privacy Audit", "See every publicly/externally shared Drive file") {
                            val email = accounts.first().email
                            scope.launch {
                                busy = true
                                val res = driveTools.auditSharedFiles(email)
                                busy = false
                                showResult(
                                    "Shared Files ($email)",
                                    res.fold(
                                        { list ->
                                            if (list.isEmpty()) "No externally shared files found!"
                                            else list.joinToString("\n") { "• ${it.fileName} — ${it.type}/${it.role}${it.targetEmail?.let { e -> " ($e)" } ?: ""}" }
                                        },
                                        { "Error: ${it.message}" }
                                    )
                                )
                            }
                        }
                    }
                    item {
                        ToolActionCard(Icons.Rounded.PieChart, "Drive Storage Breakdown", "See Videos / Photos / APKs / Docs usage") {
                            val email = accounts.first().email
                            scope.launch {
                                busy = true
                                val res = driveTools.storageBreakdown(email)
                                busy = false
                                showResult(
                                    "Breakdown ($email)",
                                    res.fold(
                                        { list -> list.joinToString("\n") { "• ${it.label}: ${Formatters.formatFileSize(it.bytes)} (${it.count} files)" } },
                                        { "Error: ${it.message}" }
                                    )
                                )
                            }
                        }
                    }
                    item {
                        ToolActionCard(Icons.Rounded.Search, "Full-Text Content Search", "Search inside PDFs, Docs & Sheets text") {
                            showFullTextDialog = true
                        }
                    }
                    item {
                        ToolActionCard(Icons.Rounded.FindInPage, "Orphaned Files Rescue", "Find unparented Drive files eating quota") {
                            val email = accounts.first().email
                            scope.launch {
                                busy = true
                                val res = driveTools.findOrphanedFiles(email)
                                busy = false
                                res.onSuccess { orphans ->
                                    if (orphans.isEmpty()) showResult("Orphan Rescue", "No orphaned files found!")
                                    else {
                                        val rescued = driveTools.rescueOrphansToFolder(email, orphans.map { it.first })
                                        showResult("Orphan Rescue", "Found ${orphans.size} unparented file(s).\nMoved ${rescued.getOrDefault(0)} into \"Recovered\" folder.")
                                    }
                                }.onFailure { showResult("Orphan Rescue", "Error: ${it.message}") }
                            }
                        }
                    }
                    item {
                        ToolActionCard(Icons.Rounded.GroupWork, "Shared Drives (Team Drives)", "List all accessible Shared Drives") {
                            val email = accounts.first().email
                            scope.launch {
                                busy = true
                                val res = driveTools.listSharedDrives(email)
                                busy = false
                                showResult(
                                    "Shared Drives",
                                    res.fold(
                                        { list -> if (list.isEmpty()) "No Shared Drives on $email" else list.joinToString("\n") { "• ${it.name}" } },
                                        { "Error: ${it.message}" }
                                    )
                                )
                            }
                        }
                    }
                    item {
                        ToolActionCard(Icons.Rounded.AutoDelete, "Scheduled Drive Trash Purge", "Auto-empty Drive Trash older than X days (Wi-Fi)") {
                            showTrashPurgeDialog = true
                        }
                    }
                }
            }

            ToolsTab.MARK -> {
                val enabled by ScreenshotAutoDeleteManager.enabled.collectAsState()
                val queue by ScreenshotAutoDeleteManager.queue.collectAsState()
                val pinned by ScreenshotMetadataStore.pinned.collectAsState()
                val notes by ScreenshotMetadataStore.notes.collectAsState()
                val collections by ScreenshotMetadataStore.collections.collectAsState()
                val isIndexing by ScreenshotOcrIndexer.isIndexing.collectAsState()
                val indexDone by ScreenshotOcrIndexer.doneCount.collectAsState()
                val indexTotal by ScreenshotOcrIndexer.totalCount.collectAsState()
                val indexedCount by ScreenshotOcrIndexer.indexedCount.collectAsState()
                val indexError by ScreenshotOcrIndexer.lastError.collectAsState()
                val topLabels by ScreenshotOcrIndexer.topLabels.collectAsState()

                var markFilter by remember { mutableStateOf("Overview") } // "Overview", "Pinned", "Notes", "Collections"
                var searchQuery by remember { mutableStateOf("") }
                var searchHits by remember { mutableStateOf<List<ScreenshotSearchHit>>(emptyList()) }
                var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
                var selectionMode by remember { mutableStateOf(false) }
                var showDeleteSelectedDialog by remember { mutableStateOf(false) }
                var showCollectionSelectedDialog by remember { mutableStateOf(false) }
                val searchDb = remember { ScreenshotSearchDb.get(context) }

                LaunchedEffect(searchQuery) {
                    if (selectedPaths.isNotEmpty() || selectionMode) {
                        selectedPaths = emptySet()
                        selectionMode = false
                    }
                }

                fun clearSelection() {
                    selectedPaths = emptySet()
                    selectionMode = false
                }

                fun toggleSelected(path: String) {
                    val next = if (path in selectedPaths) selectedPaths - path else selectedPaths + path
                    selectedPaths = next
                    if (next.isEmpty()) selectionMode = false
                }

                val allScreenshots = remember(queue.size, pinned.size, notes.size) {
                    ScreenshotAutoDeleteManager.listAllScreenshots(includeCollections = true)
                }
                val totalCount = allScreenshots.size
                val remainingCount = (totalCount - indexedCount).coerceAtLeast(0)
                val qTrim = searchQuery.trim()

                // Keep indexed count synced and auto-index screenshots in background as soon as Snap opens
                LaunchedEffect(totalCount) {
                    withContext(Dispatchers.IO) {
                        ScreenshotOcrIndexer.refreshIndexedCount(context)
                        if (allScreenshots.isNotEmpty() && !ScreenshotOcrIndexer.isIndexing.value) {
                            ScreenshotOcrIndexer.indexAllPending(context, allScreenshots)
                        }
                    }
                }

                // Instant SQLite search whenever query or newly indexed screenshots update
                LaunchedEffect(qTrim, indexedCount, notes.size) {
                    if (qTrim.isEmpty()) {
                        searchHits = emptyList()
                    } else {
                        searchHits = withContext(Dispatchers.IO) {
                            searchDb.search(qTrim, limit = 120)
                        }
                    }
                }

                val filteredMetaFiles = remember(allScreenshots, markFilter, pinned, notes) {
                    when (markFilter) {
                        "Pinned" -> allScreenshots.filter { it.absolutePath in pinned }
                        "Notes" -> allScreenshots.filter { !notes[it.absolutePath].isNullOrBlank() }
                        else -> emptyList()
                    }
                }

                LazyColumn(
                    Modifier.fillMaxSize().background(PureWhite).padding(padding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "snap_search_bar") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search text in screenshots, UPI, OTP, notes…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextSecondary) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Rounded.Close, "Clear search", tint = TextSecondary)
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            )

                            // Smart AI + Category quick-search chips (just like Mark!)
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val smartChips = listOf(
                                    "Chats" to "chats",
                                    "Games" to "games",
                                    "Payments" to "upi",
                                    "Bills" to "bill",
                                    "Food" to "food",
                                    "OTP" to "otp",
                                    "Settings" to "settings",
                                    "Code" to "code",
                                    "Links" to "link",
                                    "QR" to "qr"
                                )
                                val mergedChips = (smartChips + topLabels
                                    .filter { lbl -> smartChips.none { it.first.equals(lbl, true) } }
                                    .map { it to it.lowercase() })
                                mergedChips.forEach { (label, query) ->
                                    val selected = qTrim.equals(query, true)
                                    FilterChip(
                                        selected = selected,
                                        onClick = { searchQuery = if (selected) "" else query },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(15.dp))
                                        },
                                        label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                                    )
                                }
                            }

                            // Live OCR Index status bar
                            if (isIndexing) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    LinearProgressIndicator(
                                        progress = { if (indexTotal == 0) 0f else indexDone.toFloat() / indexTotal.toFloat() },
                                        modifier = Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(4.dp))
                                    )
                                    Text(
                                        "Indexing $indexedCount/$totalCount",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                    TextButton(
                                        onClick = { ScreenshotOcrIndexer.stop() },
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) { Text("Stop", style = MaterialTheme.typography.labelSmall) }
                                }
                            } else {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        if (remainingCount == 0 && totalCount > 0) "All $totalCount screenshots indexed offline"
                                        else "$indexedCount / $totalCount screenshots indexed offline",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (remainingCount == 0 && totalCount > 0) SuccessGreen else TextSecondary
                                    )
                                    if (remainingCount > 0) {
                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    withContext(Dispatchers.IO) {
                                                        ScreenshotOcrIndexer.indexAllPending(context, allScreenshots)
                                                    }
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Icon(Icons.Rounded.DocumentScanner, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Index All", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                            if (!indexError.isNullOrBlank()) {
                                Text(
                                    "OCR note: $indexError",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DangerRed,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                        }
                    }

                    // ---- SEARCH RESULTS MODE (Mark-style clean 3-column visual grid + Multi-Select!) ----
                    if (qTrim.isNotEmpty()) {
                        item(key = "header_search_results") {
                            if (selectionMode) {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
                                    border = BorderStroke(1.dp, BorderSubtle),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(onClick = { clearSelection() }, modifier = Modifier.size(32.dp)) {
                                                Icon(Icons.Rounded.Close, "Cancel selection", tint = TextPrimary)
                                            }
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                "${selectedPaths.size} selected",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.weight(1f)
                                            )
                                            val allSelected = searchHits.isNotEmpty() && selectedPaths.size == searchHits.size
                                            TextButton(
                                                onClick = {
                                                    selectedPaths = if (allSelected) emptySet()
                                                    else searchHits.map { it.file.absolutePath }.toSet()
                                                    if (allSelected) selectionMode = false
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                            ) {
                                                Text(if (allSelected) "Deselect" else "Select All")
                                            }
                                        }
                                        // Row 1: Share | Vault | Collection | Pin
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            MultiActionChip(Icons.Rounded.Share, "Share", Modifier.weight(1f)) {
                                                val files = searchHits.filter { it.file.absolutePath in selectedPaths }.map { it.file }
                                                FileActions.share(context, files)
                                            }
                                            MultiActionChip(Icons.Rounded.Lock, "Vault", Modifier.weight(1f)) {
                                                val files = searchHits.filter { it.file.absolutePath in selectedPaths }.map { it.file }
                                                scope.launch {
                                                    var okCount = 0
                                                    withContext(Dispatchers.IO) {
                                                        files.forEach { f ->
                                                            if (FastVault.moveToVault(context, f).isSuccess) {
                                                                searchDb.deletePath(f.absolutePath)
                                                                ScreenshotAutoDeleteManager.keep(context, f.absolutePath)
                                                                okCount++
                                                            }
                                                        }
                                                    }
                                                    searchHits = searchHits.filterNot { it.file.absolutePath in selectedPaths }
                                                    clearSelection()
                                                    ScreenshotOcrIndexer.refreshIndexedCount(context)
                                                    snackbar.showSnackbar("Moved $okCount screenshot(s) to Vault!")
                                                }
                                            }
                                            MultiActionChip(Icons.Rounded.CollectionsBookmark, "Album", Modifier.weight(1f)) {
                                                if (selectedPaths.isNotEmpty()) showCollectionSelectedDialog = true
                                            }
                                            MultiActionChip(Icons.Rounded.PushPin, "Pin", Modifier.weight(1f)) {
                                                val paths = selectedPaths.toList()
                                                var pinnedNow = 0
                                                paths.forEach { p ->
                                                    if (!ScreenshotMetadataStore.isPinned(context, p)) {
                                                        ScreenshotMetadataStore.togglePin(context, p)
                                                        pinnedNow++
                                                    }
                                                }
                                                clearSelection()
                                                scope.launch {
                                                    snackbar.showSnackbar(
                                                        if (pinnedNow > 0) "Pinned $pinnedNow screenshot(s)!"
                                                        else "Already pinned"
                                                    )
                                                }
                                            }
                                        }
                                        // Row 2: 45m | 2h | 3d | Delete
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            MultiActionChip(Icons.Rounded.Timer, "45m", Modifier.weight(1f)) {
                                                val files = searchHits.filter { it.file.absolutePath in selectedPaths }.map { it.file }
                                                files.forEach { ScreenshotAutoDeleteManager.scheduleDelete(context, it, 45) }
                                                clearSelection()
                                                scope.launch { snackbar.showSnackbar("${files.size} scheduled to delete in 45m") }
                                            }
                                            MultiActionChip(Icons.Rounded.Timer, "2h", Modifier.weight(1f)) {
                                                val files = searchHits.filter { it.file.absolutePath in selectedPaths }.map { it.file }
                                                files.forEach { ScreenshotAutoDeleteManager.scheduleDelete(context, it, 120) }
                                                clearSelection()
                                                scope.launch { snackbar.showSnackbar("${files.size} scheduled to delete in 2h") }
                                            }
                                            MultiActionChip(Icons.Rounded.Timer, "3d", Modifier.weight(1f)) {
                                                val files = searchHits.filter { it.file.absolutePath in selectedPaths }.map { it.file }
                                                files.forEach { ScreenshotAutoDeleteManager.scheduleDelete(context, it, 4320) }
                                                clearSelection()
                                                scope.launch { snackbar.showSnackbar("${files.size} scheduled to delete in 3d") }
                                            }
                                            MultiActionChip(Icons.Rounded.Delete, "Delete", Modifier.weight(1f), danger = true) {
                                                if (selectedPaths.isNotEmpty()) showDeleteSelectedDialog = true
                                            }
                                        }
                                    }
                                }
                            } else {
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            "${searchHits.size} screenshot${if (searchHits.size == 1) "" else "s"}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = TextSecondary,
                                            fontWeight = FontWeight.Medium
                                        )
                                        val appGroupedCount = searchHits.count { it.matchedViaAppGroup }
                                        if (appGroupedCount > 0) {
                                            Text(
                                                "• $appGroupedCount same app",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextTertiary
                                            )
                                        }
                                    }
                                    if (searchHits.isNotEmpty()) {
                                        TextButton(
                                            onClick = { selectionMode = true },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                        ) {
                                            Icon(Icons.Rounded.Checklist, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Select", style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                        }
                        if (searchHits.isEmpty()) {
                            item(key = "empty_search_hits") {
                                Text(
                                    if (isIndexing) "Still scanning your screenshots ($indexedCount/$totalCount)… matching results will appear live!"
                                    else "No screenshots matched \"$qTrim\".",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(vertical = 14.dp)
                                )
                            }
                        }
                        val chunkedHits = searchHits.chunked(3)
                        items(
                            count = chunkedHits.size,
                            key = { rowIdx -> "grid_${rowIdx}_${chunkedHits[rowIdx].firstOrNull()?.file?.absolutePath}" }
                        ) { rowIdx ->
                            val rowItems = chunkedHits[rowIdx]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                rowItems.forEach { hit ->
                                    val f = hit.file
                                    val isSelected = f.absolutePath in selectedPaths
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(0.68f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(SurfaceVariant)
                                            .then(
                                                if (isSelected) Modifier.border(2.5.dp, AccentBlue, RoundedCornerShape(10.dp))
                                                else Modifier
                                            )
                                            .combinedClickable(
                                                onClick = {
                                                    if (selectionMode) {
                                                        toggleSelected(f.absolutePath)
                                                    } else if (!MarkOverlayManager.show(context, f)) {
                                                        context.startActivity(
                                                            android.content.Intent(context, ScreenshotPopupActivity::class.java)
                                                                .putExtra(ScreenshotPopupActivity.EXTRA_PATH, f.absolutePath)
                                                        )
                                                    }
                                                },
                                                onLongClick = {
                                                    if (!selectionMode) selectionMode = true
                                                    toggleSelected(f.absolutePath)
                                                }
                                            )
                                    ) {
                                        AsyncImage(
                                            model = f,
                                            contentDescription = f.name,
                                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        if (isSelected) {
                                            Box(
                                                Modifier
                                                    .fillMaxSize()
                                                    .background(AccentBlue.copy(alpha = 0.22f))
                                            )
                                        }
                                        if (selectionMode) {
                                            Box(
                                                Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(6.dp)
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isSelected) AccentBlue
                                                        else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.42f)
                                                    )
                                                    .border(1.5.dp, androidx.compose.ui.graphics.Color.White, CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isSelected) {
                                                    Icon(
                                                        Icons.Rounded.Check,
                                                        null,
                                                        tint = androidx.compose.ui.graphics.Color.White,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                            }
                                        }
                                        if (f.absolutePath in pinned) {
                                            Box(
                                                Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(5.dp)
                                                    .size(20.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(PureWhite.copy(alpha = 0.85f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.PushPin, null, tint = AccentBlue, modifier = Modifier.size(12.dp))
                                            }
                                        }
                                    }
                                }
                                repeat(3 - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        // ---- CLEAN OVERVIEW MODE (NO "Recent Screenshots" clutter!) ----
                        item(key = "swipe_sort_card") {
                            Card(
                                Modifier.fillMaxWidth().clickable { showSwipeSort = true },
                                colors = CardDefaults.cardColors(containerColor = AccentBlueSoft),
                                border = BorderStroke(1.dp, BorderSubtle),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Row(
                                    Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(AccentBlue),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Swipe, null, tint = PureWhite, modifier = Modifier.size(24.dp))
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Swipe & Sort",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "4-way swipe cleaner across $totalCount screenshot(s) — Delete, 45m, 2h, Keep + Undo",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                    }
                                    Icon(Icons.Rounded.ChevronRight, null, tint = AccentBlue)
                                }
                            }
                        }
                        item(key = "overlay_status_card") {
                            Card(
                                Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
                                border = BorderStroke(1.dp, BorderSubtle),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("Instant Snap Popup", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "Real-time watcher opens the full Snap card (OCR, QR, PDF, Pin, Note, Collection, Vault).",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary
                                            )
                                        }
                                        Switch(
                                            checked = enabled,
                                            onCheckedChange = { ScreenshotAutoDeleteManager.setEnabled(context, it) },
                                            colors = glarrySwitchColors()
                                        )
                                    }
                                    Text(
                                        if (canOverlay) "Popup status: Active (Display over other apps ON)"
                                        else "Popup status: OFF — Tap \"Allow popup\" to enable floating card",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (canOverlay) SuccessGreen else DangerRed,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (!canOverlay) {
                                            Button(
                                                onClick = {
                                                    runCatching {
                                                        context.startActivity(
                                                            android.content.Intent(
                                                                android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                                Uri.parse("package:${context.packageName}")
                                                            )
                                                        )
                                                    }
                                                },
                                                colors = glarryPrimaryButtonColors()
                                            ) { Text("Allow popup") }
                                        }
                                        OutlinedButton(onClick = {
                                            val sample = ScreenshotAutoDeleteManager.listRecentScreenshots(1).firstOrNull()
                                            if (sample != null && MarkOverlayManager.show(context, sample)) {
                                                // Real TYPE_APPLICATION_OVERLAY popup opened!
                                            } else {
                                                context.startActivity(
                                                    android.content.Intent(context, ScreenshotPopupActivity::class.java)
                                                )
                                            }
                                        }) { Text("Test Popup") }
                                    }
                                }
                            }
                        }

                        if (queue.isNotEmpty()) {
                            item(key = "header_queue") { Text("Scheduled for Auto-Delete (${queue.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
                            items(queue, key = { "q_${it.path}" }) { item ->
                                val minsLeft = ((item.deleteAtMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L)
                                Card(
                                    Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                            Text("Deletes in ~${minsLeft} min", style = MaterialTheme.typography.labelSmall, color = DangerRed)
                                        }
                                        TextButton(onClick = { ScreenshotAutoDeleteManager.keep(context, item.path) }) { Text("Keep") }
                                        IconButton(onClick = { ScreenshotAutoDeleteManager.deleteNow(context, item.path) }) {
                                            Icon(Icons.Rounded.Delete, "Delete now", tint = DangerRed)
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "mark_filter_chips") {
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("Collections", "Pinned", "Notes").forEach { chip ->
                                    val countSuffix = when (chip) {
                                        "Pinned" -> if (pinned.isNotEmpty()) " (${pinned.size})" else ""
                                        "Notes" -> if (notes.isNotEmpty()) " (${notes.size})" else ""
                                        "Collections" -> " (${collections.size})"
                                        else -> ""
                                    }
                                    FilterChip(
                                        selected = markFilter == chip,
                                        onClick = { markFilter = if (markFilter == chip) "Overview" else chip },
                                        label = { Text("$chip$countSuffix") }
                                    )
                                }
                            }
                        }

                        if (markFilter == "Collections") {
                            item(key = "new_collection_btn") {
                                OutlinedButton(
                                    onClick = { showNewCollectionDialog = true },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("New Collection")
                                }
                            }
                            items(collections, key = { "col_$it" }) { name ->
                                val dir = File(ScreenshotMetadataStore.collectionsRoot(), name)
                                val count = dir.listFiles()?.count { it.isFile } ?: 0
                                ToolActionCard(
                                    icon = Icons.Rounded.CollectionsBookmark,
                                    title = name,
                                    subtitle = "$count screenshot(s) • Pictures/Screenshots/Collections/$name"
                                ) {
                                    dir.mkdirs()
                                    onOpenFolder(dir)
                                }
                            }
                        } else if (markFilter == "Pinned" || markFilter == "Notes") {
                            if (filteredMetaFiles.isEmpty()) {
                                item(key = "empty_meta") {
                                    Text(
                                        "No screenshots in \"$markFilter\" yet.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    )
                                }
                            }
                            items(filteredMetaFiles, key = { "m_${it.absolutePath}" }) { f ->
                                val note = notes[f.absolutePath]
                                Card(
                                    Modifier.fillMaxWidth().clickable {
                                        if (!MarkOverlayManager.show(context, f)) {
                                            context.startActivity(
                                                android.content.Intent(context, ScreenshotPopupActivity::class.java)
                                                    .putExtra(ScreenshotPopupActivity.EXTRA_PATH, f.absolutePath)
                                            )
                                        }
                                    },
                                    colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        AsyncImage(
                                            model = f,
                                            contentDescription = f.name,
                                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                            modifier = Modifier.size(width = 52.dp, height = 68.dp).clip(RoundedCornerShape(8.dp)).background(BorderSubtle)
                                        )
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(Formatters.formatDate(f.lastModified()), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                            if (!note.isNullOrBlank()) {
                                                Text("Note: $note", style = MaterialTheme.typography.bodySmall, color = AccentBlue, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (showDeleteSelectedDialog) {
                    val count = selectedPaths.size
                    AlertDialog(
                        onDismissRequest = { showDeleteSelectedDialog = false },
                        title = { Text("Delete $count screenshot${if (count == 1) "" else "s"}?") },
                        text = { Text("Selected screenshots will be permanently deleted from your phone.") },
                        confirmButton = {
                            Button(
                                onClick = {
                                    showDeleteSelectedDialog = false
                                    val toDelete = selectedPaths.toList()
                                    scope.launch {
                                        var deleted = 0
                                        withContext(Dispatchers.IO) {
                                            toDelete.forEach { p ->
                                                if (ScreenshotAutoDeleteManager.deleteNow(context, p)) {
                                                    searchDb.deletePath(p)
                                                    deleted++
                                                }
                                            }
                                        }
                                        val deletedSet = toDelete.toSet()
                                        searchHits = searchHits.filterNot { it.file.absolutePath in deletedSet }
                                        clearSelection()
                                        ScreenshotOcrIndexer.refreshIndexedCount(context)
                                        snackbar.showSnackbar("Deleted $deleted screenshot(s)")
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = DangerRed)
                            ) { Text("Delete", color = androidx.compose.ui.graphics.Color.White) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showDeleteSelectedDialog = false }) { Text("Cancel") }
                        }
                    )
                }

                if (showCollectionSelectedDialog) {
                    AlertDialog(
                        onDismissRequest = { showCollectionSelectedDialog = false },
                        title = { Text("Move ${selectedPaths.size} to Collection") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                collections.forEach { colName ->
                                    OutlinedButton(
                                        onClick = {
                                            showCollectionSelectedDialog = false
                                            val files = searchHits.filter { it.file.absolutePath in selectedPaths }.map { it.file }
                                            scope.launch {
                                                var movedCount = 0
                                                withContext(Dispatchers.IO) {
                                                    files.forEach { f ->
                                                        val res = ScreenshotMetadataStore.moveToCollection(context, f, colName)
                                                        if (res.isSuccess) {
                                                            searchDb.deletePath(f.absolutePath)
                                                            movedCount++
                                                        }
                                                    }
                                                }
                                                clearSelection()
                                                searchHits = withContext(Dispatchers.IO) { searchDb.search(qTrim, limit = 120) }
                                                snackbar.showSnackbar("Moved $movedCount screenshot(s) to \"$colName\"")
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text(colName) }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showCollectionSelectedDialog = false }) { Text("Cancel") }
                        }
                    )
                }
            }
        }
    }

    // ---- Shared Result Dialog ----
    resultTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { resultTitle = null },
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Text(
                    resultBody,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(onClick = { resultTitle = null }) { Text("Close") }
            },
            dismissButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(resultBody))
                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                }) { Text("Copy") }
            }
        )
    }

    if (showPublicLinkDialog && accounts.isNotEmpty()) {
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPublicLinkDialog = false },
            title = { Text("Save Public Drive Link") },
            text = {
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    label = { Text("Paste Drive link or file ID") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val u = url; showPublicLinkDialog = false
                    scope.launch {
                        busy = true
                        val res = driveTools.savePublicLinkToDrive(accounts.first().email, u)
                        busy = false
                        snackbar.showSnackbar(res.fold({ "Saved \"$it\" to your Drive (0 MB data)!" }, { "Failed: ${it.message}" }))
                    }
                }) { Text("Save to Drive") }
            },
            dismissButton = { TextButton(onClick = { showPublicLinkDialog = false }) { Text("Cancel") } }
        )
    }

    if (showFullTextDialog && accounts.isNotEmpty()) {
        var q by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showFullTextDialog = false },
            title = { Text("Search Inside Drive Docs & PDFs") },
            text = {
                OutlinedTextField(value = q, onValueChange = { q = it }, label = { Text("Keyword") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(onClick = {
                    val kw = q.trim(); showFullTextDialog = false
                    if (kw.isNotEmpty()) scope.launch {
                        busy = true
                        val res = driveTools.fullTextSearch(accounts.first().email, kw)
                        busy = false
                        showResult(
                            "Full-Text: \"$kw\"",
                            res.fold(
                                { list -> if (list.isEmpty()) "No matches found" else list.joinToString("\n") { "• ${it.second}" } },
                                { "Error: ${it.message}" }
                            )
                        )
                    }
                }) { Text("Search") }
            },
            dismissButton = { TextButton(onClick = { showFullTextDialog = false }) { Text("Cancel") } }
        )
    }

    if (showSplitDialog) {
        var mb by remember { mutableStateOf("500") }
        AlertDialog(
            onDismissRequest = { showSplitDialog = false },
            title = { Text("Split File Size (MB)") },
            text = { OutlinedTextField(value = mb, onValueChange = { mb = it.filter { c -> c.isDigit() } }, label = { Text("Chunk size in MB") }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    showSplitDialog = false
                    val chunkMb = mb.toIntOrNull() ?: 500
                    scope.launch {
                        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        val biggest = dl.listFiles()?.filter { it.isFile }?.maxByOrNull { it.length() }
                        if (biggest == null) {
                            snackbar.showSnackbar("No files found in Downloads")
                        } else {
                            busy = true
                            val res = FileSplitter.split(biggest, chunkMb)
                            busy = false
                            showResult("Split ${biggest.name}", res.fold({ "Created ${it.size} part(s) in:\n${it.firstOrNull()?.parent}" }, { "Failed: ${it.message}" }))
                        }
                    }
                }) { Text("Split largest in Downloads") }
            },
            dismissButton = { TextButton(onClick = { showSplitDialog = false }) { Text("Cancel") } }
        )
    }

    if (showTrashPurgeDialog && accounts.isNotEmpty()) {
        var days by remember { mutableStateOf("15") }
        AlertDialog(
            onDismissRequest = { showTrashPurgeDialog = false },
            title = { Text("Auto-Empty Drive Trash") },
            text = { OutlinedTextField(value = days, onValueChange = { days = it.filter { c -> c.isDigit() } }, label = { Text("Delete trashed files older than (days, 0 = off)") }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    val d = days.toIntOrNull() ?: 0
                    ScheduledTrashPurgeWorker.schedule(context, d, accounts.map { it.email }.toSet())
                    showTrashPurgeDialog = false
                    scope.launch { snackbar.showSnackbar(if (d > 0) "Scheduled purge after $d days" else "Auto-purge disabled") }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showTrashPurgeDialog = false }) { Text("Cancel") } }
        )
    }

    if (showBatchRenameDialog) {
        var prefix by remember { mutableStateOf("") }
        var find by remember { mutableStateOf("") }
        var replace by remember { mutableStateOf("") }
        var numbering by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showBatchRenameDialog = false },
            title = { Text("Batch Rename (Downloads files)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = prefix, onValueChange = { prefix = it }, label = { Text("Prefix (optional)") }, singleLine = true)
                    OutlinedTextField(value = find, onValueChange = { find = it }, label = { Text("Find text (optional)") }, singleLine = true)
                    OutlinedTextField(value = replace, onValueChange = { replace = it }, label = { Text("Replace with") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = numbering, onCheckedChange = { numbering = it })
                        Text("Add sequence numbers (_001, _002…)")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showBatchRenameDialog = false
                    scope.launch {
                        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        val files = dl.listFiles()?.filter { it.isFile && !it.name.startsWith('.') }?.sortedBy { it.name }.orEmpty()
                        val plan = BatchRenamer.preview(files, BatchRenameOptions(prefix = prefix, find = find, replace = replace, addNumbering = numbering))
                        val done = BatchRenamer.apply(plan)
                        showResult("Batch Rename", "Renamed ${done.size} file(s) in Downloads.")
                    }
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { showBatchRenameDialog = false }) { Text("Cancel") } }
        )
    }

    if (showOrganizerDialog) {
        AlertDialog(
            onDismissRequest = { showOrganizerDialog = false },
            title = { Text("Auto-Organize Downloads") },
            text = { Text("Sort loose files inside Downloads into clean subfolders:") },
            confirmButton = {
                Button(onClick = {
                    showOrganizerDialog = false
                    scope.launch {
                        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        val done = SmartOrganizer.execute(SmartOrganizer.plan(dl, OrganizeMode.BY_TYPE))
                        snackbar.showSnackbar("Organized ${done.size} files by type!")
                    }
                }) { Text("By Type") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showOrganizerDialog = false
                    scope.launch {
                        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        val done = SmartOrganizer.execute(SmartOrganizer.plan(dl, OrganizeMode.BY_MONTH))
                        snackbar.showSnackbar("Organized ${done.size} files by Month!")
                    }
                }) { Text("By Month") }
            }
        )
    }

    if (showDiffDialog) {
        AlertDialog(
            onDismissRequest = { showDiffDialog = false },
            title = { Text("Compare Downloads vs Documents") },
            text = { Text("Scan top-level files to detect missing or modified copies between folders.") },
            confirmButton = {
                Button(onClick = {
                    showDiffDialog = false
                    scope.launch {
                        val left = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        val right = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                        val diff = FolderComparator.compare(left, right)
                        showResult(
                            "Folder Diff",
                            "Identical: ${diff.identicalCount}\nOnly in Downloads: ${diff.onlyInLeft.size}\nOnly in Documents: ${diff.onlyInRight.size}\nSize mismatch: ${diff.modified.size}"
                        )
                    }
                }) { Text("Compare") }
            },
            dismissButton = { TextButton(onClick = { showDiffDialog = false }) { Text("Cancel") } }
        )
    }

    if (showNewCollectionDialog) {
        var colName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewCollectionDialog = false },
            title = { Text("New Screenshot Collection") },
            text = {
                OutlinedTextField(
                    value = colName,
                    onValueChange = { colName = it },
                    label = { Text("Collection name (e.g., Bills, Travel)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val created = ScreenshotMetadataStore.createCollection(context, colName)
                    showNewCollectionDialog = false
                    if (created != null) {
                        scope.launch { snackbar.showSnackbar("Created collection \"$created\"") }
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewCollectionDialog = false }) { Text("Cancel") } }
        )
    }

    if (showPinDialog) {
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dcim = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Add Home Screen Shortcut") },
            text = { Text("Pin a 1-tap shortcut directly to your phone's launcher:") },
            confirmButton = {
                Button(onClick = {
                    val ok = PinnedFoldersStore.pinToHomeScreen(context, "Downloads", dl.absolutePath)
                    showPinDialog = false
                    scope.launch { snackbar.showSnackbar(if (ok) "Pinned Downloads shortcut!" else "Launcher does not support pinning") }
                }) { Text("Pin Downloads") }
            },
            dismissButton = {
                TextButton(onClick = {
                    val ok = PinnedFoldersStore.pinToHomeScreen(context, "DCIM", dcim.absolutePath)
                    showPinDialog = false
                    scope.launch { snackbar.showSnackbar(if (ok) "Pinned DCIM shortcut!" else "Launcher does not support pinning") }
                }) { Text("Pin DCIM") }
            }
        )
    }
}

@Composable
private fun MultiActionChip(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val bg = if (danger) DangerRed.copy(alpha = 0.14f) else PureWhite
    val fg = if (danger) DangerRed else TextPrimary
    Surface(
        onClick = onClick,
        color = bg,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (danger) DangerRed.copy(alpha = 0.35f) else BorderSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(18.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ToolActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(AccentBlueSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = AccentBlue, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = TextTertiary, modifier = Modifier.size(18.dp))
        }
    }
}
