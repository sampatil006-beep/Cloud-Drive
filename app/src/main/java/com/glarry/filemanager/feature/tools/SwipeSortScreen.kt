package com.glarry.filemanager.feature.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glarry.filemanager.core.design.*
import com.glarry.filemanager.data.screenshot.MarkOverlayManager
import com.glarry.filemanager.data.screenshot.ScreenshotAutoDeleteManager
import com.glarry.filemanager.data.screenshot.ScreenshotMetadataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class SwipeAction { DELETE, MIN_45, HOURS_2, KEEP }

private enum class SwipeFilter(val label: String) {
    ALL("All"),
    UNSORTED("Unsorted"),
    TODAY("Today"),
    WEEK("Last 7 days")
}

private enum class SwipeSortOrder(val label: String) {
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
    LARGEST("Largest first")
}

private data class UndoEntry(
    val file: File,
    val action: SwipeAction,
    val backupFile: File? = null
)

/**
 * Mark-style 4-direction Swipe & Sort screenshot cleaner:
 *  - Swipe Left  / Red Trash   = Delete (safe undo buffer until exit)
 *  - Swipe Up    / Blush Timer = Auto-delete in 45 minutes
 *  - Swipe Down  / Pink Timer  = Auto-delete in 2 hours
 *  - Swipe Right / Green Check = Keep
 */
@Composable
fun SwipeSortScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var filter by remember { mutableStateOf(SwipeFilter.ALL) }
    var sortOrder by remember { mutableStateOf(SwipeSortOrder.NEWEST) }
    var showFilterDialog by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableIntStateOf(0) }

    val queueState by ScreenshotAutoDeleteManager.queue.collectAsState()
    val pinnedState by ScreenshotMetadataStore.pinned.collectAsState()
    val timerSlots by ScreenshotAutoDeleteManager.timerSlots.collectAsState()
    val slot0 = timerSlots.getOrNull(0) ?: com.glarry.filemanager.data.screenshot.TimerSlot(45, com.glarry.filemanager.data.screenshot.TimerUnit.MINUTES)
    val slot1 = timerSlots.getOrNull(1) ?: com.glarry.filemanager.data.screenshot.TimerSlot(2, com.glarry.filemanager.data.screenshot.TimerUnit.HOURS)

    var allFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var deck by remember { mutableStateOf<List<File>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var undoStack by remember { mutableStateOf<List<UndoEntry>>(emptyList()) }

    var deletedCount by remember { mutableIntStateOf(0) }
    var scheduledCount by remember { mutableIntStateOf(0) }
    var keptCount by remember { mutableIntStateOf(0) }

    val undoDir = remember { File(context.cacheDir, "swipe_undo").apply { mkdirs() } }

    // Commit staged deletes cleanly when exiting the screen
    DisposableEffect(Unit) {
        onDispose {
            undoDir.listFiles()?.forEach { it.delete() }
        }
    }

    LaunchedEffect(reloadKey) {
        isLoading = true
        ScreenshotMetadataStore.ensureLoaded(context)
        allFiles = withContext(Dispatchers.IO) { ScreenshotAutoDeleteManager.listAllScreenshots() }
        isLoading = false
    }

    LaunchedEffect(allFiles, filter, sortOrder) {
        val now = System.currentTimeMillis()
        val scheduledPaths = queueState.map { it.path }.toSet()
        val filtered = allFiles.filter { f ->
            when (filter) {
                SwipeFilter.ALL -> true
                SwipeFilter.UNSORTED -> f.absolutePath !in scheduledPaths && f.absolutePath !in pinnedState
                SwipeFilter.TODAY -> now - f.lastModified() <= 24L * 3_600_000L
                SwipeFilter.WEEK -> now - f.lastModified() <= 7L * 24L * 3_600_000L
            }
        }
        deck = when (sortOrder) {
            SwipeSortOrder.NEWEST -> filtered.sortedByDescending { it.lastModified() }
            SwipeSortOrder.OLDEST -> filtered.sortedBy { it.lastModified() }
            SwipeSortOrder.LARGEST -> filtered.sortedByDescending { it.length() }
        }
        currentIndex = 0
        undoStack = emptyList()
        deletedCount = 0
        scheduledCount = 0
        keptCount = 0
    }

    val currentFile = deck.getOrNull(currentIndex)
    val nextFile = deck.getOrNull(currentIndex + 1)

    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(0f) }
    var isAnimatingOut by remember { mutableStateOf(false) }

    fun performAction(action: SwipeAction) {
        val file = currentFile ?: return
        if (isAnimatingOut) return
        isAnimatingOut = true
        scope.launch {
            val targetX = when (action) {
                SwipeAction.DELETE -> -1400f
                SwipeAction.KEEP -> 1400f
                else -> 0f
            }
            val targetY = when (action) {
                SwipeAction.MIN_45 -> -1600f
                SwipeAction.HOURS_2 -> 1600f
                else -> 0f
            }
            launch { offsetX.animateTo(targetX, tween(210)) }
            offsetY.animateTo(targetY, tween(210))

            val backupFile: File? = withContext(Dispatchers.IO) {
                when (action) {
                    SwipeAction.DELETE -> {
                        val bkp = File(undoDir, "${System.nanoTime()}_${file.name}")
                        val moved = runCatching {
                            file.inputStream().use { input -> bkp.outputStream().use { input.copyTo(it) } }
                            if (bkp.length() == file.length()) {
                                val deleted = file.delete()
                                if (deleted) {
                                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
                                    ScreenshotAutoDeleteManager.keep(context, file.absolutePath)
                                    bkp
                                } else {
                                    bkp.delete()
                                    null
                                }
                            } else {
                                bkp.delete()
                                null
                            }
                        }.getOrNull()
                        moved
                    }
                    SwipeAction.MIN_45 -> {
                        ScreenshotAutoDeleteManager.scheduleDelete(context, file, slot0.toMinutes())
                        null
                    }
                    SwipeAction.HOURS_2 -> {
                        ScreenshotAutoDeleteManager.scheduleDelete(context, file, slot1.toMinutes())
                        null
                    }
                    SwipeAction.KEEP -> {
                        ScreenshotAutoDeleteManager.keep(context, file.absolutePath)
                        null
                    }
                }
            }

            when (action) {
                SwipeAction.DELETE -> deletedCount++
                SwipeAction.MIN_45, SwipeAction.HOURS_2 -> scheduledCount++
                SwipeAction.KEEP -> keptCount++
            }
            undoStack = undoStack + UndoEntry(file, action, backupFile)
            currentIndex++
            offsetX.snapTo(0f)
            offsetY.snapTo(0f)
            isAnimatingOut = false
        }
    }

    fun undoLast() {
        val last = undoStack.lastOrNull() ?: return
        if (isAnimatingOut) return
        scope.launch {
            withContext(Dispatchers.IO) {
                when (last.action) {
                    SwipeAction.DELETE -> {
                        val bkp = last.backupFile
                        if (bkp != null && bkp.isFile) {
                            runCatching {
                                last.file.parentFile?.mkdirs()
                                bkp.inputStream().use { input -> last.file.outputStream().use { input.copyTo(it) } }
                                bkp.delete()
                                MediaScannerConnection.scanFile(context, arrayOf(last.file.absolutePath), null, null)
                            }
                        }
                    }
                    SwipeAction.MIN_45, SwipeAction.HOURS_2 -> {
                        ScreenshotAutoDeleteManager.keep(context, last.file.absolutePath)
                    }
                    SwipeAction.KEEP -> Unit
                }
            }
            when (last.action) {
                SwipeAction.DELETE -> deletedCount = (deletedCount - 1).coerceAtLeast(0)
                SwipeAction.MIN_45, SwipeAction.HOURS_2 -> scheduledCount = (scheduledCount - 1).coerceAtLeast(0)
                SwipeAction.KEEP -> keptCount = (keptCount - 1).coerceAtLeast(0)
            }
            undoStack = undoStack.dropLast(1)
            currentIndex = (currentIndex - 1).coerceAtLeast(0)
            offsetX.snapTo(0f)
            offsetY.snapTo(0f)
            Toast.makeText(context, "Undone", Toast.LENGTH_SHORT).show()
        }
    }

    // Active drag indicator
    val dragX = offsetX.value
    val dragY = offsetY.value
    val activeHint = remember(dragX, dragY) {
        when {
            abs(dragX) > abs(dragY) && dragX < -100f -> SwipeAction.DELETE
            abs(dragX) > abs(dragY) && dragX > 100f -> SwipeAction.KEEP
            abs(dragY) > abs(dragX) && dragY < -100f -> SwipeAction.MIN_45
            abs(dragY) > abs(dragX) && dragY > 100f -> SwipeAction.HOURS_2
            else -> null
        }
    }

    // Tactile pastel colors matching the reference Swipe & Sort screenshot
    val redAction = Color(0xFFF3C6C6)
    val redIcon = Color(0xFF7D1B18)
    val blushAction = Color(0xFF534540)
    val blushIcon = Color(0xFFF6E7E2)
    val pinkAction = Color(0xFFFCC8DE)
    val pinkIcon = Color(0xFF4A2538)
    val greenAction = Color(0xFF7EE09B)
    val greenIcon = Color(0xFF103A1D)

    Scaffold(
        containerColor = PureWhite,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Text(
                    text = "Swipe & Sort",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { undoLast() },
                    enabled = undoStack.isNotEmpty()
                ) {
                    Icon(
                        Icons.Rounded.Undo,
                        contentDescription = "Undo",
                        tint = if (undoStack.isNotEmpty()) TextPrimary else TextTertiary
                    )
                }
                IconButton(onClick = { showFilterDialog = true }) {
                    Icon(Icons.Rounded.Tune, contentDescription = "Filter & Sort", tint = TextPrimary)
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Progress bar + counter
            val total = deck.size
            val shownIdx = if (total == 0) 0 else (currentIndex + 1).coerceAtMost(total)
            val progress = if (total == 0) 0f else (currentIndex.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(10.dp)
                ) {
                    drawRoundRect(
                        color = Color(0x285A4540),
                        topLeft = Offset(0f, size.height * 0.2f),
                        size = Size(size.width, size.height * 0.6f),
                        cornerRadius = CornerRadius(8f, 8f)
                    )
                    val filledW = (size.width * progress).coerceAtLeast(size.height)
                    drawRoundRect(
                        color = Color(0xFF5A4540),
                        topLeft = Offset(0f, size.height * 0.2f),
                        size = Size(filledW, size.height * 0.6f),
                        cornerRadius = CornerRadius(8f, 8f)
                    )
                    drawCircle(
                        color = Color(0xFF5A4540),
                        radius = size.height * 0.45f,
                        center = Offset(filledW.coerceIn(size.height * 0.45f, size.width - size.height * 0.45f), size.height / 2f)
                    )
                }
                Text(
                    text = "$shownIdx of $total",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(Modifier.height(10.dp))

            // Main draggable card area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isLoading -> {
                        CircularProgressIndicator(color = AccentBlue)
                    }
                    currentFile == null -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircleOutline,
                                contentDescription = null,
                                tint = greenAction,
                                modifier = Modifier.size(64.dp)
                            )
                            Text(
                                text = if (deck.isEmpty()) "No screenshots found" else "All caught up!",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            if (deck.isNotEmpty()) {
                                Text(
                                    text = "Kept: $keptCount • Scheduled: $scheduledCount • Deleted: $deletedCount",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = { reloadKey++ }) {
                                    Text("Refresh")
                                }
                                Button(
                                    onClick = onBack,
                                    colors = glarryPrimaryButtonColors()
                                ) {
                                    Text("Done")
                                }
                            }
                        }
                    }
                    else -> {
                        // Next card peeking softly underneath
                        if (nextFile != null) {
                            ScreenshotDeckCard(
                                file = nextFile,
                                modifier = Modifier
                                    .fillMaxHeight(0.96f)
                                    .fillMaxWidth(0.80f)
                                    .graphicsLayer {
                                        scaleX = 0.94f
                                        scaleY = 0.94f
                                        alpha = 0.55f
                                    },
                                activeHint = null
                            )
                        }

                        // Active draggable card
                        ScreenshotDeckCard(
                            file = currentFile,
                            modifier = Modifier
                                .fillMaxHeight(0.96f)
                                .fillMaxWidth(0.82f)
                                .offset {
                                    IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt())
                                }
                                .rotate((offsetX.value / 42f).coerceIn(-16f, 16f))
                                .clickable {
                                    // Tap card to open full Mark popup!
                                    MarkOverlayManager.show(context, currentFile)
                                }
                                .pointerInput(currentFile.absolutePath) {
                                    detectDragGestures(
                                        onDragEnd = {
                                            val x = offsetX.value
                                            val y = offsetY.value
                                            val thresholdX = 180f
                                            val thresholdY = 180f
                                            when {
                                                abs(x) > abs(y) && x < -thresholdX -> performAction(SwipeAction.DELETE)
                                                abs(x) > abs(y) && x > thresholdX -> performAction(SwipeAction.KEEP)
                                                abs(y) > abs(x) && y < -thresholdY -> performAction(SwipeAction.MIN_45)
                                                abs(y) > abs(x) && y > thresholdY -> performAction(SwipeAction.HOURS_2)
                                                else -> scope.launch {
                                                    launch { offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMedium)) }
                                                    offsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            scope.launch {
                                                launch { offsetX.animateTo(0f, spring()) }
                                                offsetY.animateTo(0f, spring())
                                            }
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            scope.launch {
                                                offsetX.snapTo(offsetX.value + dragAmount.x)
                                                offsetY.snapTo(offsetY.value + dragAmount.y)
                                            }
                                        }
                                    )
                                },
                            activeHint = activeHint
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Bottom 4 Mark-style action buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Top
            ) {
                SwipeActionButton(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete",
                    hint = "← Swipe",
                    bg = redAction,
                    fg = redIcon,
                    enabled = currentFile != null
                ) { performAction(SwipeAction.DELETE) }

                SwipeActionButton(
                    icon = Icons.Rounded.Timer,
                    label = slot0.fullLabel(),
                    hint = "↑ Swipe",
                    bg = blushAction,
                    fg = blushIcon,
                    enabled = currentFile != null
                ) { performAction(SwipeAction.MIN_45) }

                SwipeActionButton(
                    icon = Icons.Rounded.Timer,
                    label = slot1.fullLabel(),
                    hint = "↓ Swipe",
                    bg = pinkAction,
                    fg = pinkIcon,
                    enabled = currentFile != null
                ) { performAction(SwipeAction.HOURS_2) }

                SwipeActionButton(
                    icon = Icons.Rounded.Check,
                    label = "Keep",
                    hint = "Swipe →",
                    bg = greenAction,
                    fg = greenIcon,
                    enabled = currentFile != null
                ) { performAction(SwipeAction.KEEP) }
            }
        }
    }

    if (showFilterDialog) {
        AlertDialog(
            onDismissRequest = { showFilterDialog = false },
            title = { Text("Filter & Sort Screenshots") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Filter", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    SwipeFilter.entries.forEach { f ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { filter = f }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = filter == f, onClick = { filter = f }, colors = glarryRadioColors())
                            Text(f.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    HorizontalDivider(color = BorderSubtle)
                    Text("Sort order", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    SwipeSortOrder.entries.forEach { s ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { sortOrder = s }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = sortOrder == s, onClick = { sortOrder = s }, colors = glarryRadioColors())
                            Text(s.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showFilterDialog = false },
                    colors = glarryPrimaryButtonColors()
                ) { Text("Done") }
            }
        )
    }
}

@Composable
private fun ScreenshotDeckCard(
    file: File,
    modifier: Modifier = Modifier,
    activeHint: SwipeAction?
) {
    var bitmap by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }
    val dateLabel = remember(file.lastModified()) {
        SimpleDateFormat("d MMM, h:mm a", Locale.getDefault())
            .format(Date(file.lastModified()))
            .replace("AM", "am")
            .replace("PM", "pm")
    }

    LaunchedEffect(file.absolutePath) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 1080 || bounds.outHeight / sample > 1920) sample *= 2
                BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier
            .shadow(14.dp, RoundedCornerShape(28.dp))
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0xFFFAF4F2))
    ) {
        // Inner white border frame like Mark screenshot
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF2B2523)),
            contentAlignment = Alignment.Center
        ) {
            bitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = file.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } ?: Icon(
                Icons.Rounded.Image,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.35f),
                modifier = Modifier.size(48.dp)
            )
        }

        // Timestamp pill in bottom-left
        Surface(
            color = Color(0xFFEFE6E2).copy(alpha = 0.94f),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 18.dp, bottom = 18.dp)
        ) {
            Text(
                text = dateLabel,
                style = MaterialTheme.typography.titleSmall,
                color = Color(0xFF3A312E),
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }

        // Drag direction status badge overlay
        if (activeHint != null) {
            val (badgeText, badgeColor) = when (activeHint) {
                SwipeAction.DELETE -> "DELETE" to Color(0xFFA71915)
                SwipeAction.MIN_45 -> "45 MIN" to Color(0xFF5A4540)
                SwipeAction.HOURS_2 -> "2 HOURS" to Color(0xFF9C3B63)
                SwipeAction.KEEP -> "KEEP" to Color(0xFF176524)
            }
            Surface(
                color = badgeColor.copy(alpha = 0.9f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(
                    text = badgeText,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun SwipeActionButton(
    icon: ImageVector,
    label: String,
    hint: String,
    bg: Color,
    fg: Color,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.45f)
            .widthIn(min = 74.dp)
    ) {
        Box(
            modifier = Modifier
                .size(62.dp)
                .clip(CircleShape)
                .background(bg)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TextPrimary,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
        Text(
            text = hint,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}
