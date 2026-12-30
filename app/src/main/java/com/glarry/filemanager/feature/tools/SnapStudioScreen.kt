package com.glarry.filemanager.feature.tools

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.design.*
import com.glarry.filemanager.core.security.FastVault
import com.glarry.filemanager.data.screenshot.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

private enum class SnapSubPage { HOME, GALLERY, SCHEDULED, SEARCH }

@Composable
fun SnapStudioScreen(
    canOverlay: Boolean,
    snackbar: SnackbarHostState,
    onOpenSwipeSort: () -> Unit,
    onOpenFolder: (File) -> Unit,
    onOpenMoreTools: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var page by remember { mutableStateOf(SnapSubPage.HOME) }
    var showPopupSettingsDialog by remember { mutableStateOf(false) }
    var editingTimerIndex by remember { mutableStateOf<Int?>(null) }
    var showNewCollectionDialog by remember { mutableStateOf(false) }
    var rescheduleTarget by remember { mutableStateOf<ScheduledScreenshot?>(null) }

    val enabled by ScreenshotAutoDeleteManager.enabled.collectAsState()
    val queue by ScreenshotAutoDeleteManager.queue.collectAsState()
    val timerSlots by ScreenshotAutoDeleteManager.timerSlots.collectAsState()
    val deletedCount by ScreenshotAutoDeleteManager.deletedCount.collectAsState()
    val freedBytes by ScreenshotAutoDeleteManager.freedBytes.collectAsState()
    val recentSearches by ScreenshotAutoDeleteManager.recentSearches.collectAsState()

    val pinned by ScreenshotMetadataStore.pinned.collectAsState()
    val notes by ScreenshotMetadataStore.notes.collectAsState()
    val collections by ScreenshotMetadataStore.collections.collectAsState()

    val isIndexing by ScreenshotOcrIndexer.isIndexing.collectAsState()
    val indexDone by ScreenshotOcrIndexer.doneCount.collectAsState()
    val indexTotal by ScreenshotOcrIndexer.totalCount.collectAsState()
    val indexedCount by ScreenshotOcrIndexer.indexedCount.collectAsState()
    val indexError by ScreenshotOcrIndexer.lastError.collectAsState()
    val topLabels by ScreenshotOcrIndexer.topLabels.collectAsState()

    val searchDb = remember { ScreenshotSearchDb.get(context) }

    var refreshTick by remember { mutableIntStateOf(0) }
    val allScreenshots = remember(queue.size, pinned.size, notes.size, deletedCount, refreshTick) {
        ScreenshotAutoDeleteManager.listAllScreenshots(includeCollections = true)
    }
    val totalCount = allScreenshots.size
    val queueByPath = remember(queue) { queue.associateBy { it.path } }

    // Auto-index screenshots smoothly in background on first open
    LaunchedEffect(totalCount) {
        withContext(Dispatchers.IO) {
            ScreenshotOcrIndexer.refreshIndexedCount(context)
            if (allScreenshots.isNotEmpty() && !ScreenshotOcrIndexer.isIndexing.value) {
                ScreenshotOcrIndexer.indexAllPending(context, allScreenshots)
            }
        }
    }

    fun openPopupFor(file: File) {
        if (!MarkOverlayManager.show(context, file)) {
            context.startActivity(
                Intent(context, ScreenshotPopupActivity::class.java)
                    .putExtra(ScreenshotPopupActivity.EXTRA_PATH, file.absolutePath)
            )
        }
    }

    // Shared Multi-Select state (for both GALLERY and SEARCH grids)
    var selectionMode by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }
    var showCollectionSelectedDialog by remember { mutableStateOf(false) }

    fun clearSelection() {
        selectedPaths = emptySet()
        selectionMode = false
    }

    fun toggleSelected(path: String) {
        val next = if (path in selectedPaths) selectedPaths - path else selectedPaths + path
        selectedPaths = next
        if (next.isEmpty()) selectionMode = false
    }

    LaunchedEffect(page) { clearSelection() }

    val slot0 = timerSlots.getOrNull(0) ?: TimerSlot(45, TimerUnit.MINUTES)
    val slot1 = timerSlots.getOrNull(1) ?: TimerSlot(2, TimerUnit.HOURS)
    val slot2 = timerSlots.getOrNull(2) ?: TimerSlot(3, TimerUnit.DAYS)

    // Search state
    var searchQuery by remember { mutableStateOf("") }
    var searchHits by remember { mutableStateOf<List<ScreenshotSearchHit>>(emptyList()) }
    val qTrim = searchQuery.trim()
    LaunchedEffect(qTrim, indexedCount, notes.size, refreshTick) {
        if (qTrim.isEmpty()) {
            searchHits = emptyList()
        } else {
            searchHits = withContext(Dispatchers.IO) {
                searchDb.search(qTrim, limit = 180)
            }
            if (qTrim.length >= 2) {
                ScreenshotAutoDeleteManager.addRecentSearch(context, qTrim)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(PureWhite)) {
        when (page) {
            SnapSubPage.HOME -> {
                val sortedQueue = remember(queue) { queue.sortedBy { it.deleteAtMs } }
                val nextMins = remember(sortedQueue) {
                    sortedQueue.firstOrNull()?.let {
                        ((it.deleteAtMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L)
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Header
                    item(key = "home_header") {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = onBack, modifier = Modifier.offset(x = (-8).dp)) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
                            }
                            Text(
                                "Snap",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                onClick = { showPopupSettingsDialog = true },
                                shape = CircleShape,
                                color = SurfaceVariant,
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Settings, "Popup settings", tint = TextPrimary, modifier = Modifier.size(21.dp))
                                }
                            }
                        }
                    }

                    // Main "Delete screenshots after" editable timer card
                    item(key = "timer_card") {
                        Card(
                            shape = RoundedCornerShape(26.dp),
                            colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        "Delete screenshots after",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary
                                    )
                                    Text(
                                        "Your popup & swipe cleaner use these times. Tap any tile to edit it.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(PureWhite.copy(alpha = 0.45f))
                                        .padding(6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(slot0, slot1, slot2).forEachIndexed { idx, slot ->
                                        val isPrimary = idx == 0
                                        Surface(
                                            onClick = { editingTimerIndex = idx },
                                            shape = RoundedCornerShape(18.dp),
                                            color = if (isPrimary) AccentBlueSoft else SurfaceVariant,
                                            border = BorderStroke(1.dp, BorderSubtle),
                                            modifier = Modifier.weight(1f).aspectRatio(0.95f)
                                        ) {
                                            Box(Modifier.fillMaxSize().padding(10.dp)) {
                                                Icon(
                                                    Icons.Rounded.Edit,
                                                    contentDescription = "Edit timer",
                                                    tint = if (isPrimary) AccentBlue else TextSecondary,
                                                    modifier = Modifier.size(15.dp).align(Alignment.TopEnd)
                                                )
                                                Column(
                                                    modifier = Modifier.align(Alignment.Center),
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    Text(
                                                        text = slot.value.toString(),
                                                        fontSize = 32.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (isPrimary) AccentBlue else TextPrimary
                                                    )
                                                    Text(
                                                        text = if (slot.value == 1) slot.unit.singular else slot.unit.label,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = if (isPrimary) AccentBlue else TextSecondary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Instant Popup Status row right inside the hero card
                                HorizontalDivider(color = BorderSubtle)
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        Modifier.size(40.dp).clip(CircleShape).background(AccentBlueSoft),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, null, tint = AccentBlue, modifier = Modifier.size(20.dp))
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Instant Snap Popup",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextPrimary
                                        )
                                        Text(
                                            if (!enabled) "Watcher paused"
                                            else if (canOverlay) "Active over all apps"
                                            else "Allow \"Display over other apps\"",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (enabled && canOverlay) SuccessGreen else TextSecondary
                                        )
                                    }
                                    Switch(
                                        checked = enabled,
                                        onCheckedChange = { ScreenshotAutoDeleteManager.setEnabled(context, it) },
                                        colors = glarrySwitchColors()
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!canOverlay) {
                                        Button(
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(
                                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                            Uri.parse("package:${context.packageName}")
                                                        )
                                                    )
                                                }
                                            },
                                            colors = glarryPrimaryButtonColors()
                                        ) { Text("Allow popup") }
                                    }
                                    OutlinedButton(onClick = {
                                        val sample = allScreenshots.firstOrNull()
                                        if (sample != null) openPopupFor(sample)
                                        else Toast.makeText(context, "No screenshot found yet", Toast.LENGTH_SHORT).show()
                                    }) { Text("Test Popup") }
                                }
                            }
                        }
                    }

                    // 2-Column Stats Cards (Waiting & Deleted)
                    item(key = "stats_row") {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Waiting Card
                            Card(
                                onClick = { page = SnapSubPage.SCHEDULED },
                                shape = RoundedCornerShape(24.dp),
                                colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.weight(1f).height(142.dp)
                            ) {
                                Column(
                                    Modifier.fillMaxSize().padding(16.dp),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Icon(Icons.Rounded.HourglassEmpty, null, tint = TextSecondary, modifier = Modifier.size(22.dp))
                                        Icon(Icons.Rounded.ChevronRight, null, tint = TextTertiary, modifier = Modifier.size(20.dp))
                                    }
                                    Column {
                                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text(
                                                "${queue.size}",
                                                fontSize = 30.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = TextPrimary
                                            )
                                            Text(
                                                "waiting",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = TextSecondary,
                                                modifier = Modifier.padding(bottom = 5.dp)
                                            )
                                        }
                                        Text(
                                            if (nextMins != null) "Next in ${formatCountdown(nextMins)}" else "Nothing queued",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }

                            // Deleted Card
                            Card(
                                onClick = { page = SnapSubPage.GALLERY },
                                shape = RoundedCornerShape(24.dp),
                                colors = CardDefaults.cardColors(containerColor = AccentBlueSoft),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.weight(1f).height(142.dp)
                            ) {
                                Column(
                                    Modifier.fillMaxSize().padding(16.dp),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Icon(Icons.Rounded.CleaningServices, null, tint = AccentBlue, modifier = Modifier.size(22.dp))
                                    Column {
                                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text(
                                                "$deletedCount",
                                                fontSize = 30.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AccentBlue
                                            )
                                            Text(
                                                "deleted",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = AccentBlue.copy(alpha = 0.8f),
                                                modifier = Modifier.padding(bottom = 5.dp)
                                            )
                                        }
                                        Text(
                                            "${Formatters.formatFileSize(freedBytes)} freed",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = AccentBlue.copy(alpha = 0.8f),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // All Screenshots quick link & More features
                    item(key = "more_features_row") {
                        Surface(
                            onClick = onOpenMoreTools,
                            shape = RoundedCornerShape(20.dp),
                            color = SurfaceVariant,
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = AccentBlue, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    "More features (File & Drive Tools)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(Icons.Rounded.ChevronRight, null, tint = TextTertiary, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }

            SnapSubPage.SCHEDULED -> {
                val sortedQueue = remember(queue) { queue.sortedBy { it.deleteAtMs } }
                val nextMins = remember(sortedQueue) {
                    sortedQueue.firstOrNull()?.let {
                        ((it.deleteAtMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L)
                    }
                }
                val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "sched_header") {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { page = SnapSubPage.HOME }, modifier = Modifier.offset(x = (-8).dp)) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
                                }
                                Text(
                                    "Scheduled",
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                            }
                            Text(
                                "${sortedQueue.size} screenshot${if (sortedQueue.size == 1) "" else "s"} will delete themselves",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                    }

                    if (nextMins != null) {
                        item(key = "sched_banner") {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = AccentBlueSoft,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    Modifier.padding(18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Box(
                                        Modifier.size(50.dp).clip(CircleShape).background(PureWhite.copy(alpha = 0.55f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.HourglassEmpty, null, tint = AccentBlue, modifier = Modifier.size(24.dp))
                                    }
                                    Column {
                                        Text("Next deletion in", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                        Text(
                                            formatCountdown(nextMins),
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (sortedQueue.isEmpty()) {
                        item(key = "sched_empty") {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.CheckCircleOutline, null, tint = SuccessGreen, modifier = Modifier.size(52.dp))
                                Text("Nothing scheduled!", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("All screenshots are safe until you set a timer.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                    }

                    items(sortedQueue, key = { "sq_${it.path}" }) { item ->
                        val f = File(item.path)
                        val now = System.currentTimeMillis()
                        val minsLeft = ((item.deleteAtMs - now) / 60_000L).coerceAtLeast(0L)
                        val totalMins = item.totalDurationMins.coerceAtLeast(1)
                        val progress = (minsLeft.toFloat() / totalMins.toFloat()).coerceIn(0.03f, 1f)
                        val deleteTimeStr = timeFmt.format(Date(item.deleteAtMs)).lowercase()
                        var menuOpen by remember { mutableStateOf(false) }

                        Card(
                            onClick = { if (f.isFile) openPopupFor(f) },
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                AsyncImage(
                                    model = f,
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(width = 60.dp, height = 82.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(BorderSubtle)
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "${formatCountdown(minsLeft)} left",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary
                                    )
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
                                        color = AccentBlue,
                                        trackColor = BorderSubtle
                                    )
                                    Text(
                                        "Set for ${formatDurationLabel(totalMins)} • deletes $deleteTimeStr",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box {
                                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Rounded.MoreVert, "Options", tint = TextSecondary)
                                        }
                                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                            DropdownMenuItem(
                                                text = { Text("Keep (cancel timer)") },
                                                onClick = {
                                                    menuOpen = false
                                                    ScreenshotAutoDeleteManager.keep(context, item.path)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Change timer") },
                                                onClick = {
                                                    menuOpen = false
                                                    rescheduleTarget = item
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Delete now", color = DangerRed) },
                                                onClick = {
                                                    menuOpen = false
                                                    ScreenshotAutoDeleteManager.deleteNow(context, item.path)
                                                    searchDb.deletePath(item.path)
                                                }
                                            )
                                        }
                                    }
                                    IconButton(onClick = { rescheduleTarget = item }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Rounded.History, "Reschedule", tint = TextPrimary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SnapSubPage.GALLERY -> {
                var galleryFilter by remember { mutableStateOf("All") } // "All", "Scheduled", "Pinned", "Notes"
                val collapsedGroups = remember { mutableStateMapOf<String, Boolean>() }

                val filteredList = remember(allScreenshots, galleryFilter, queueByPath, pinned, notes) {
                    when (galleryFilter) {
                        "Scheduled" -> allScreenshots.filter { it.absolutePath in queueByPath }
                        "Pinned" -> allScreenshots.filter { it.absolutePath in pinned }
                        "Notes" -> allScreenshots.filter { !notes[it.absolutePath].isNullOrBlank() }
                        else -> allScreenshots
                    }
                }
                val groupedByDate = remember(filteredList) {
                    groupScreenshotsByDate(filteredList)
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "gal_header") {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Screenshots",
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                Text(
                                    "$totalCount screenshots • ${queue.size} scheduled",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            IconButton(onClick = onOpenSwipeSort) {
                                Icon(Icons.Rounded.SwapHoriz, "Swipe & Sort", tint = TextPrimary)
                            }
                            IconButton(onClick = { page = SnapSubPage.SCHEDULED }) {
                                Icon(Icons.Rounded.HourglassEmpty, "Scheduled", tint = TextPrimary)
                            }
                            IconButton(onClick = {
                                if (selectionMode) clearSelection() else selectionMode = true
                            }) {
                                Icon(
                                    if (selectionMode) Icons.Rounded.Close else Icons.Rounded.Checklist,
                                    "Select",
                                    tint = if (selectionMode) AccentBlue else TextPrimary
                                )
                            }
                        }
                    }

                    // Collections Horizontal Strip (with dashed "+ New" card!)
                    item(key = "gal_collections") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Collections", style = MaterialTheme.typography.titleSmall, color = TextSecondary, fontWeight = FontWeight.Medium)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(collections, key = { "gcol_$it" }) { name ->
                                    val dir = File(ScreenshotMetadataStore.collectionsRoot(), name)
                                    val count = dir.listFiles()?.count { it.isFile } ?: 0
                                    Surface(
                                        onClick = {
                                            dir.mkdirs()
                                            onOpenFolder(dir)
                                        },
                                        shape = RoundedCornerShape(18.dp),
                                        color = SurfaceVariant,
                                        border = BorderStroke(1.dp, BorderSubtle),
                                        modifier = Modifier.width(116.dp).height(112.dp)
                                    ) {
                                        Column(
                                            Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Box(
                                                Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp)).background(AccentBlueSoft),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.CollectionsBookmark, null, tint = AccentBlue, modifier = Modifier.size(22.dp))
                                            }
                                            Column {
                                                Text(name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("$count item${if (count == 1) "" else "s"}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                            }
                                        }
                                    }
                                }
                                item(key = "gcol_new") {
                                    val borderColor = TextTertiary
                                    Box(
                                        modifier = Modifier
                                            .width(116.dp)
                                            .height(112.dp)
                                            .clip(RoundedCornerShape(18.dp))
                                            .drawBehind {
                                                drawRoundRect(
                                                    color = borderColor,
                                                    style = Stroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))),
                                                    cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx())
                                                )
                                            }
                                            .clickable { showNewCollectionDialog = true },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Box(
                                                Modifier.size(36.dp).clip(CircleShape).background(SurfaceVariant),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.Add, null, tint = TextPrimary)
                                            }
                                            Text("New", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Filter chips (All | Scheduled | Pinned | Notes)
                    item(key = "gal_filters") {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple("All", Icons.Rounded.GridView, totalCount),
                                Triple("Scheduled", Icons.Rounded.Timer, queue.size),
                                Triple("Pinned", Icons.Rounded.PushPin, pinned.size),
                                Triple("Notes", Icons.Rounded.EditNote, notes.size)
                            ).forEach { (label, icon, cnt) ->
                                val selected = galleryFilter == label
                                FilterChip(
                                    selected = selected,
                                    onClick = { galleryFilter = label },
                                    leadingIcon = { Icon(icon, null, modifier = Modifier.size(16.dp)) },
                                    label = { Text(if (cnt > 0 && label != "All") "$label ($cnt)" else label) }
                                )
                            }
                        }
                    }

                    // Multi-select action bar when active
                    if (selectionMode) {
                        item(key = "gal_sel_bar") {
                            MultiSelectActionBar(
                                selectedCount = selectedPaths.size,
                                allFiles = filteredList,
                                selectedPaths = selectedPaths,
                                slots = listOf(slot0, slot1, slot2),
                                onSelectAll = {
                                    selectedPaths = if (selectedPaths.size == filteredList.size) emptySet()
                                    else filteredList.map { it.absolutePath }.toSet()
                                },
                                onClear = { clearSelection() },
                                onShare = {
                                    FileActions.share(context, filteredList.filter { it.absolutePath in selectedPaths })
                                },
                                onVault = {
                                    val files = filteredList.filter { it.absolutePath in selectedPaths }
                                    scope.launch {
                                        var ok = 0
                                        withContext(Dispatchers.IO) {
                                            files.forEach { f ->
                                                if (FastVault.moveToVault(context, f).isSuccess) {
                                                    searchDb.deletePath(f.absolutePath)
                                                    ScreenshotAutoDeleteManager.keep(context, f.absolutePath)
                                                    ok++
                                                }
                                            }
                                        }
                                        clearSelection()
                                        refreshTick++
                                        snackbar.showSnackbar("Moved $ok screenshot(s) to Vault!")
                                    }
                                },
                                onAlbum = { if (selectedPaths.isNotEmpty()) showCollectionSelectedDialog = true },
                                onPin = {
                                    var pinnedNow = 0
                                    selectedPaths.forEach { p ->
                                        if (!ScreenshotMetadataStore.isPinned(context, p)) {
                                            ScreenshotMetadataStore.togglePin(context, p)
                                            pinnedNow++
                                        }
                                    }
                                    clearSelection()
                                    scope.launch { snackbar.showSnackbar(if (pinnedNow > 0) "Pinned $pinnedNow!" else "Already pinned") }
                                },
                                onTimer = { slot ->
                                    val files = filteredList.filter { it.absolutePath in selectedPaths }
                                    files.forEach { ScreenshotAutoDeleteManager.scheduleDelete(context, it, slot.toMinutes()) }
                                    clearSelection()
                                    scope.launch { snackbar.showSnackbar("${files.size} scheduled for ${slot.fullLabel()}") }
                                },
                                onDelete = { if (selectedPaths.isNotEmpty()) showDeleteSelectedDialog = true }
                            )
                        }
                    }

                    if (groupedByDate.isEmpty()) {
                        item(key = "gal_empty") {
                            Text(
                                "No screenshots in \"$galleryFilter\" yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                modifier = Modifier.padding(vertical = 24.dp)
                            )
                        }
                    }

                    // Date-grouped 3-column photo grid with countdown timer badges!
                    groupedByDate.forEach { (dateHeader, files) ->
                        val isCollapsed = collapsedGroups[dateHeader] == true
                        item(key = "hdr_$dateHeader") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { collapsedGroups[dateHeader] = !isCollapsed }
                                    .padding(vertical = 6.dp, horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    dateHeader,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "${files.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    if (isCollapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                                    null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (!isCollapsed) {
                            val rows = files.chunked(3)
                            items(
                                count = rows.size,
                                key = { rIdx -> "grp_${dateHeader}_${rIdx}_${rows[rIdx].firstOrNull()?.absolutePath}" }
                            ) { rIdx ->
                                val rowItems = rows[rIdx]
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    rowItems.forEach { f ->
                                        val sched = queueByPath[f.absolutePath]
                                        val badgeText = sched?.let {
                                            val mins = ((it.deleteAtMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L)
                                            formatCompactTimer(mins)
                                        }
                                        ScreenshotGridTile(
                                            file = f,
                                            isPinned = f.absolutePath in pinned,
                                            timerBadge = badgeText,
                                            selectionMode = selectionMode,
                                            isSelected = f.absolutePath in selectedPaths,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                if (selectionMode) toggleSelected(f.absolutePath)
                                                else openPopupFor(f)
                                            },
                                            onLongClick = {
                                                if (!selectionMode) selectionMode = true
                                                toggleSelected(f.absolutePath)
                                            }
                                        )
                                    }
                                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            }

            SnapSubPage.SEARCH -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "srch_bar") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search your screenshots") },
                                leadingIcon = {
                                    IconButton(onClick = {
                                        if (searchQuery.isNotEmpty()) searchQuery = "" else page = SnapSubPage.HOME
                                    }) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
                                    }
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Rounded.Close, "Clear", tint = TextSecondary)
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(28.dp),
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (isIndexing) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "Indexing your screenshots ($indexedCount/$totalCount)…",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary
                                        )
                                        TextButton(
                                            onClick = { ScreenshotOcrIndexer.stop() },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                        ) { Text("Stop", style = MaterialTheme.typography.labelSmall) }
                                    }
                                    LinearProgressIndicator(
                                        progress = { if (indexTotal == 0) 0f else indexDone.toFloat() / indexTotal.toFloat() },
                                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp))
                                    )
                                }
                            } else if (!indexError.isNullOrBlank()) {
                                Text("OCR note: $indexError", style = MaterialTheme.typography.labelSmall, color = DangerRed)
                            }
                        }
                    }

                    if (qTrim.isEmpty()) {
                        // Recent searches section
                        if (recentSearches.isNotEmpty()) {
                            item(key = "srch_recent") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("Recent", style = MaterialTheme.typography.titleSmall, color = TextSecondary, fontWeight = FontWeight.Medium)
                                        TextButton(onClick = { ScreenshotAutoDeleteManager.clearRecentSearches(context) }) {
                                            Text("Clear")
                                        }
                                    }
                                    Row(
                                        Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        recentSearches.forEach { term ->
                                            AssistChip(
                                                onClick = { searchQuery = term },
                                                leadingIcon = { Icon(Icons.Rounded.History, null, modifier = Modifier.size(16.dp)) },
                                                label = { Text(term) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Smart AI chips
                        item(key = "srch_ai_chips") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Smart Categories", style = MaterialTheme.typography.titleSmall, color = TextSecondary, fontWeight = FontWeight.Medium)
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
                                val merged = smartChips + topLabels
                                    .filter { lbl -> smartChips.none { it.first.equals(lbl, true) } }
                                    .map { it to it.lowercase() }
                                merged.chunked(3).forEach { row ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        row.forEach { (label, query) ->
                                            FilterChip(
                                                selected = false,
                                                onClick = { searchQuery = query },
                                                leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(14.dp)) },
                                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }

                        item(key = "srch_empty_hint") {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    Modifier.size(64.dp).clip(CircleShape).background(SurfaceVariant),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Description, null, tint = AccentBlue, modifier = Modifier.size(30.dp))
                                }
                                Text(
                                    "Find a screenshot by its text or objects",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    "$indexedCount / $totalCount indexed offline (OCR + AI Labels)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    } else {
                        item(key = "srch_count") {
                            if (selectionMode) {
                                val hitFiles = searchHits.map { it.file }
                                MultiSelectActionBar(
                                    selectedCount = selectedPaths.size,
                                    allFiles = hitFiles,
                                    selectedPaths = selectedPaths,
                                    slots = listOf(slot0, slot1, slot2),
                                    onSelectAll = {
                                        selectedPaths = if (selectedPaths.size == hitFiles.size) emptySet()
                                        else hitFiles.map { it.absolutePath }.toSet()
                                    },
                                    onClear = { clearSelection() },
                                    onShare = { FileActions.share(context, hitFiles.filter { it.absolutePath in selectedPaths }) },
                                    onVault = {
                                        val files = hitFiles.filter { it.absolutePath in selectedPaths }
                                        scope.launch {
                                            var ok = 0
                                            withContext(Dispatchers.IO) {
                                                files.forEach { f ->
                                                    if (FastVault.moveToVault(context, f).isSuccess) {
                                                        searchDb.deletePath(f.absolutePath)
                                                        ScreenshotAutoDeleteManager.keep(context, f.absolutePath)
                                                        ok++
                                                    }
                                                }
                                            }
                                            searchHits = searchHits.filterNot { it.file.absolutePath in selectedPaths }
                                            clearSelection()
                                            refreshTick++
                                            snackbar.showSnackbar("Moved $ok to Vault!")
                                        }
                                    },
                                    onAlbum = { if (selectedPaths.isNotEmpty()) showCollectionSelectedDialog = true },
                                    onPin = {
                                        var pinnedNow = 0
                                        selectedPaths.forEach { p ->
                                            if (!ScreenshotMetadataStore.isPinned(context, p)) {
                                                ScreenshotMetadataStore.togglePin(context, p)
                                                pinnedNow++
                                            }
                                        }
                                        clearSelection()
                                        scope.launch { snackbar.showSnackbar(if (pinnedNow > 0) "Pinned $pinnedNow!" else "Already pinned") }
                                    },
                                    onTimer = { slot ->
                                        val files = hitFiles.filter { it.absolutePath in selectedPaths }
                                        files.forEach { ScreenshotAutoDeleteManager.scheduleDelete(context, it, slot.toMinutes()) }
                                        clearSelection()
                                        scope.launch { snackbar.showSnackbar("${files.size} scheduled for ${slot.fullLabel()}") }
                                    },
                                    onDelete = { if (selectedPaths.isNotEmpty()) showDeleteSelectedDialog = true }
                                )
                            } else {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${searchHits.size} screenshot${if (searchHits.size == 1) "" else "s"}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextSecondary
                                    )
                                    if (searchHits.isNotEmpty()) {
                                        TextButton(onClick = { selectionMode = true }) {
                                            Icon(Icons.Rounded.Checklist, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Select")
                                        }
                                    }
                                }
                            }
                        }

                        if (searchHits.isEmpty()) {
                            item(key = "srch_no_hits") {
                                Text(
                                    if (isIndexing) "Still scanning… matching results will appear live!"
                                    else "No screenshots matched \"$qTrim\".",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(vertical = 18.dp)
                                )
                            }
                        }

                        val rows = searchHits.chunked(3)
                        items(
                            count = rows.size,
                            key = { rIdx -> "srch_row_${rIdx}_${rows[rIdx].firstOrNull()?.file?.absolutePath}" }
                        ) { rIdx ->
                            val rowItems = rows[rIdx]
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                rowItems.forEach { hit ->
                                    val f = hit.file
                                    val sched = queueByPath[f.absolutePath]
                                    val badgeText = sched?.let {
                                        formatCompactTimer(((it.deleteAtMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L))
                                    }
                                    ScreenshotGridTile(
                                        file = f,
                                        isPinned = f.absolutePath in pinned,
                                        timerBadge = badgeText,
                                        selectionMode = selectionMode,
                                        isSelected = f.absolutePath in selectedPaths,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            if (selectionMode) toggleSelected(f.absolutePath)
                                            else openPopupFor(f)
                                        },
                                        onLongClick = {
                                            if (!selectionMode) selectionMode = true
                                            toggleSelected(f.absolutePath)
                                        }
                                    )
                                }
                                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }

        // ---- Floating Snap Sub-Bar (Home | Screenshots  +  Search  +  Swipe & Sort) ----
        if (page != SnapSubPage.SEARCH) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = SurfaceVariant.copy(alpha = 0.96f),
                    shadowElevation = 8.dp,
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SnapBarPill(
                            icon = Icons.Rounded.RadioButtonUnchecked,
                            label = "Home",
                            selected = page == SnapSubPage.HOME || page == SnapSubPage.SCHEDULED
                        ) { page = SnapSubPage.HOME }
                        SnapBarPill(
                            icon = Icons.Rounded.CropSquare,
                            label = "Screenshots",
                            selected = page == SnapSubPage.GALLERY
                        ) { page = SnapSubPage.GALLERY }
                    }
                }
                Surface(
                    onClick = { page = SnapSubPage.SEARCH },
                    shape = CircleShape,
                    color = SurfaceVariant.copy(alpha = 0.96f),
                    shadowElevation = 8.dp,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.size(50.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Search, "Search screenshots", tint = TextPrimary, modifier = Modifier.size(22.dp))
                    }
                }
                Surface(
                    onClick = onOpenSwipeSort,
                    shape = CircleShape,
                    color = SurfaceVariant.copy(alpha = 0.96f),
                    shadowElevation = 8.dp,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.size(50.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Style, "Swipe & Sort", tint = TextPrimary, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    }

    // ---- Dialog: Edit Timer Slot ----
    editingTimerIndex?.let { idx ->
        val currentSlot = timerSlots.getOrNull(idx) ?: TimerSlot(45, TimerUnit.MINUTES)
        var valueStr by remember(idx) { mutableStateOf(currentSlot.value.toString()) }
        var unit by remember(idx) { mutableStateOf(currentSlot.unit) }
        AlertDialog(
            onDismissRequest = { editingTimerIndex = null },
            title = { Text("Edit Timer ${idx + 1}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = valueStr,
                        onValueChange = { valueStr = it.filter { c -> c.isDigit() }.take(3) },
                        label = { Text("Duration") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TimerUnit.entries.forEach { u ->
                            FilterChip(
                                selected = unit == u,
                                onClick = { unit = u },
                                label = { Text(u.label, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val v = valueStr.toIntOrNull()?.coerceIn(1, 999) ?: currentSlot.value
                        ScreenshotAutoDeleteManager.setTimerSlot(context, idx, v, unit)
                        editingTimerIndex = null
                    },
                    colors = glarryPrimaryButtonColors()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingTimerIndex = null }) { Text("Cancel") }
            }
        )
    }

    // ---- Dialog: Popup Settings ----
    if (showPopupSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showPopupSettingsDialog = false },
            title = { Text("Snap Popup Settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Instant popup", style = MaterialTheme.typography.titleSmall)
                            Text("Show Snap card right after a screenshot", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = { ScreenshotAutoDeleteManager.setEnabled(context, it) },
                            colors = glarrySwitchColors()
                        )
                    }
                    Text(
                        if (canOverlay) "Overlay permission: Active" else "Overlay permission: OFF",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (canOverlay) SuccessGreen else DangerRed
                    )
                    if (!canOverlay) {
                        Button(
                            onClick = {
                                showPopupSettingsDialog = false
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                                    )
                                }
                            },
                            colors = glarryPrimaryButtonColors(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Allow Display over other apps") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPopupSettingsDialog = false }) { Text("Done") }
            }
        )
    }

    // ---- Dialog: Reschedule single scheduled screenshot ----
    rescheduleTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { rescheduleTarget = null },
            title = { Text("Reschedule Auto-Delete") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(slot0, slot1, slot2).forEach { slot ->
                        OutlinedButton(
                            onClick = {
                                ScreenshotAutoDeleteManager.scheduleDelete(context, File(target.path), slot.toMinutes())
                                rescheduleTarget = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Delete in ${slot.fullLabel()}") }
                    }
                    OutlinedButton(
                        onClick = {
                            ScreenshotAutoDeleteManager.keep(context, target.path)
                            rescheduleTarget = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Keep (remove timer)") }
                }
            },
            confirmButton = { TextButton(onClick = { rescheduleTarget = null }) { Text("Close") } }
        )
    }

    // ---- Dialog: New Collection ----
    if (showNewCollectionDialog) {
        var colName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewCollectionDialog = false },
            title = { Text("New Collection") },
            text = {
                OutlinedTextField(
                    value = colName,
                    onValueChange = { colName = it },
                    label = { Text("Collection name (e.g. Bills, Travel)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val created = ScreenshotMetadataStore.createCollection(context, colName)
                        showNewCollectionDialog = false
                        if (created != null) scope.launch { snackbar.showSnackbar("Created \"$created\"") }
                    },
                    colors = glarryPrimaryButtonColors()
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewCollectionDialog = false }) { Text("Cancel") } }
        )
    }

    // ---- Dialog: Delete Selected ----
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
                            refreshTick++
                            ScreenshotOcrIndexer.refreshIndexedCount(context)
                            snackbar.showSnackbar("Deleted $deleted screenshot(s)")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed)
                ) { Text("Delete", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { showDeleteSelectedDialog = false }) { Text("Cancel") } }
        )
    }

    // ---- Dialog: Move Selected to Collection ----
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
                                val files = allScreenshots.filter { it.absolutePath in selectedPaths }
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
                                    refreshTick++
                                    snackbar.showSnackbar("Moved $movedCount screenshot(s) to \"$colName\"")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(colName) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCollectionSelectedDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SnapBarPill(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) AccentBlueSoft else Color.Transparent
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (selected) AccentBlue else TextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) AccentBlue else TextSecondary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ScreenshotGridTile(
    file: File,
    isPinned: Boolean,
    timerBadge: String?,
    selectionMode: Boolean,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Box(
        modifier = modifier
            .aspectRatio(0.68f)
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceVariant)
            .then(
                if (isSelected) Modifier.border(2.5.dp, AccentBlue, RoundedCornerShape(12.dp))
                else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        AsyncImage(
            model = file,
            contentDescription = file.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        if (isSelected) {
            Box(Modifier.fillMaxSize().background(AccentBlue.copy(alpha = 0.22f)))
        }
        // Scheduled countdown pill badge in top-right (just like Mark!)
        if (!timerBadge.isNullOrBlank() && !selectionMode) {
            Surface(
                color = PureWhite.copy(alpha = 0.90f),
                shape = CircleShape,
                modifier = Modifier.align(Alignment.TopEnd).padding(5.dp)
            ) {
                Row(
                    Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(Icons.Rounded.Timer, null, tint = TextPrimary, modifier = Modifier.size(11.dp))
                    Text(timerBadge, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                }
            }
        } else if (isPinned && !selectionMode) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(PureWhite.copy(alpha = 0.88f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PushPin, null, tint = AccentBlue, modifier = Modifier.size(12.dp))
            }
        }
        if (selectionMode) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) AccentBlue else Color.Black.copy(alpha = 0.42f))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun MultiSelectActionBar(
    selectedCount: Int,
    allFiles: List<File>,
    selectedPaths: Set<String>,
    slots: List<TimerSlot>,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onShare: () -> Unit,
    onVault: () -> Unit,
    onAlbum: () -> Unit,
    onPin: () -> Unit,
    onTimer: (TimerSlot) -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, "Cancel", tint = TextPrimary)
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    "$selectedCount selected",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                val allSelected = allFiles.isNotEmpty() && selectedPaths.size == allFiles.size
                TextButton(onClick = onSelectAll) {
                    Text(if (allSelected) "Deselect" else "Select All")
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SnapMultiAction(Icons.Rounded.Share, "Share", Modifier.weight(1f), onClick = onShare)
                SnapMultiAction(Icons.Rounded.Lock, "Vault", Modifier.weight(1f), onClick = onVault)
                SnapMultiAction(Icons.Rounded.CollectionsBookmark, "Album", Modifier.weight(1f), onClick = onAlbum)
                SnapMultiAction(Icons.Rounded.PushPin, "Pin", Modifier.weight(1f), onClick = onPin)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                slots.take(3).forEach { slot ->
                    SnapMultiAction(Icons.Rounded.Timer, slot.shortLabel(), Modifier.weight(1f)) { onTimer(slot) }
                }
                SnapMultiAction(Icons.Rounded.Delete, "Delete", Modifier.weight(1f), danger = true, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun SnapMultiAction(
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
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (danger) DangerRed.copy(alpha = 0.35f) else BorderSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = fg, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

private fun formatCountdown(mins: Long): String = when {
    mins < 1 -> "< 1 min"
    mins < 60 -> "$mins min${if (mins == 1L) "" else "s"}"
    mins < 1440 -> {
        val h = mins / 60
        val m = mins % 60
        if (m == 0L) "$h hr${if (h == 1L) "" else "s"}" else "${h}h ${m}m"
    }
    else -> {
        val d = mins / 1440
        "$d day${if (d == 1L) "" else "s"}"
    }
}

private fun formatCompactTimer(mins: Long): String = when {
    mins < 1 -> "1m"
    mins < 60 -> "${mins}m"
    mins < 1440 -> "${mins / 60}h"
    else -> "${mins / 1440}d"
}

private fun formatDurationLabel(mins: Int): String = when {
    mins % 1440 == 0 -> "${mins / 1440} day${if (mins == 1440) "" else "s"}"
    mins % 60 == 0 -> "${mins / 60} hour${if (mins == 60) "" else "s"}"
    else -> "$mins minute${if (mins == 1) "" else "s"}"
}

private fun groupScreenshotsByDate(files: List<File>): List<Pair<String, List<File>>> {
    val todayCal = Calendar.getInstance()
    val yestCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    val fmt = SimpleDateFormat("d MMM", Locale.getDefault())
    val map = LinkedHashMap<String, MutableList<File>>()
    val c = Calendar.getInstance()
    files.forEach { f ->
        c.timeInMillis = f.lastModified()
        val header = when {
            c.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR) &&
                c.get(Calendar.DAY_OF_YEAR) == todayCal.get(Calendar.DAY_OF_YEAR) -> "Today"
            c.get(Calendar.YEAR) == yestCal.get(Calendar.YEAR) &&
                c.get(Calendar.DAY_OF_YEAR) == yestCal.get(Calendar.DAY_OF_YEAR) -> "Yesterday"
            else -> fmt.format(Date(f.lastModified()))
        }
        map.getOrPut(header) { mutableListOf() }.add(f)
    }
    return map.entries.map { it.key to it.value }
}
