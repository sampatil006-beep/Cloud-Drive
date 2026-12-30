package com.glarry.filemanager.feature.category

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.media3.common.util.UnstableApi
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.design.configureEdgeToEdgeDialog
import com.glarry.filemanager.data.audio.AudioPlaybackController
import com.glarry.filemanager.data.audio.AudioRepeatMode
import com.glarry.filemanager.domain.model.StorageItem
import com.glarry.filemanager.domain.model.StorageProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class AudioTrackMeta(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val art: Bitmap? = null,
    val bitrateKbps: Int? = null
)

/**
 * Full-featured in-app music player backed by [com.glarry.filemanager.data.audio.AudioPlaybackService]
 * so audio keeps playing in the background with MediaSession notification & lock-screen controls.
 */
@OptIn(UnstableApi::class)
@Composable
fun AudioPlayerDialog(
    tracks: List<StorageItem>,
    initial: StorageItem,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val playback by AudioPlaybackController.state.collectAsState()

    var speedMenuOpen by remember { mutableStateOf(false) }
    var sleepMenuOpen by remember { mutableStateOf(false) }
    var sleepRemainingSec by remember { mutableIntStateOf(0) }
    var showQueue by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableFloatStateOf(0f) }
    var meta by remember { mutableStateOf(AudioTrackMeta()) }

    val safeTracks = remember(tracks, initial) {
        if (tracks.isEmpty()) listOf(initial) else tracks
    }

    // Start or switch the foreground playback service when opened.
    LaunchedEffect(initial.id, safeTracks) {
        val sameTrack = playback.active && playback.currentTrack?.id == initial.id
        if (!sameTrack) {
            AudioPlaybackController.playQueue(context, safeTracks, initial)
        }
    }

    val activeTracks = if (playback.tracks.isNotEmpty()) playback.tracks else safeTracks
    val currentIndex = playback.currentIndex.coerceIn(0, (activeTracks.size - 1).coerceAtLeast(0))
    val track = activeTracks.getOrNull(currentIndex) ?: initial

    // Extract album art & ID3 metadata on IO thread and push into notification MediaSession.
    LaunchedEffect(track.id) {
        meta = AudioTrackMeta()
        if (track.provider == StorageProviderType.GOOGLE_DRIVE) {
            AudioPlaybackController.updateMeta(
                track.name.substringBeforeLast('.'),
                "Google Drive",
                null
            )
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                val file = track.file
                if (file != null && file.exists()) {
                    retriever.setDataSource(file.absolutePath)
                } else if (track.uriString.startsWith("content://", ignoreCase = true)) {
                    retriever.setDataSource(context, Uri.parse(track.uriString))
                } else {
                    return@withContext AudioTrackMeta()
                }
                val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
                val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }
                val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.div(1000)
                val artBytes = retriever.embeddedPicture
                val bmp = artBytes?.let { bytes ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / sample > 768 || bounds.outHeight / sample > 768) sample *= 2
                    BitmapFactory.decodeByteArray(
                        bytes, 0, bytes.size,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                }
                AudioTrackMeta(title = title, artist = artist, album = album, art = bmp, bitrateKbps = bitrate)
            } catch (_: Exception) {
                AudioTrackMeta()
            } finally {
                runCatching { retriever.release() }
            }
        }
        meta = extracted
        AudioPlaybackController.updateMeta(
            extracted.title ?: track.name.substringBeforeLast('.'),
            extracted.artist ?: "Unknown artist",
            extracted.art
        )
    }

    // Sleep timer countdown.
    LaunchedEffect(sleepRemainingSec > 0) {
        while (sleepRemainingSec > 0) {
            delay(1000L)
            sleepRemainingSec = (sleepRemainingSec - 1).coerceAtLeast(0)
            if (sleepRemainingSec == 0) {
                AudioPlaybackController.stop(context)
            }
        }
    }

    val displayTitle = meta.title ?: track.name.substringBeforeLast('.')
    val displayArtist = buildString {
        append(meta.artist ?: if (track.provider == StorageProviderType.GOOGLE_DRIVE) "Google Drive" else "Unknown artist")
        meta.album?.let { append(" • $it") }
    }
    val formatInfo = buildString {
        append(track.extension.uppercase().ifBlank { "AUDIO" })
        meta.bitrateKbps?.takeIf { it > 0 }?.let { append(" • ${it} kbps") }
        if (track.size > 0) append(" • ${Formatters.formatFileSize(track.size)}")
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            if (window != null) {
                configureEdgeToEdgeDialog(window, view, darkIcons = false)
            }
            onDispose { }
        }

        val bgBrush = remember {
            Brush.verticalGradient(
                listOf(Color(0xFF19223B), Color(0xFF0F1423), Color(0xFF090C14))
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header (down arrow minimizes while keeping background playback active; X stops)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Minimize (keeps playing)", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "NOW PLAYING",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.65f),
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "${currentIndex + 1} of ${activeTracks.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.5f)
                    )
                }
                if (track.provider != StorageProviderType.GOOGLE_DRIVE) {
                    IconButton(onClick = { FileActions.shareItems(context, listOf(track)) }) {
                        Icon(Icons.Rounded.Share, "Share", tint = Color.White.copy(alpha = 0.85f))
                    }
                }
                IconButton(onClick = { AudioPlaybackController.stop(context); onDismiss() }) {
                    Icon(Icons.Rounded.Close, "Stop playback", tint = Color.White.copy(alpha = 0.85f))
                }
            }

            Spacer(Modifier.height(10.dp))

            if (!showQueue) {
                BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    val artSize = minOf(maxWidth * 0.78f, maxHeight * 0.92f).coerceAtLeast(120.dp)
                    Box(
                        modifier = Modifier
                            .size(artSize)
                            .clip(RoundedCornerShape(28.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF4C5FD5), Color(0xFF1F7FA8), Color(0xFF162447))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        val art = meta.art
                        if (art != null) {
                            Image(
                                bitmap = art.asImageBitmap(),
                                contentDescription = displayTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.9f),
                                modifier = Modifier.size(96.dp)
                            )
                        }
                        if (playback.isBuffering && playback.error == null) {
                            Box(
                                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
                            }
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    shape = RoundedCornerShape(24.dp),
                    color = Color.White.copy(alpha = 0.06f)
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Up Next (${activeTracks.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { showQueue = false }) {
                                Text("Hide", color = Color(0xFF8AB4F8))
                            }
                        }
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            itemsIndexed(activeTracks, key = { i, t -> "${t.id}_$i" }) { i, item ->
                                val active = i == currentIndex
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (active) Color(0xFF8AB4F8).copy(alpha = 0.18f) else Color.Transparent)
                                        .clickable { AudioPlaybackController.playIndex(i) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (active && playback.isPlaying) {
                                        PlayingBars()
                                    } else {
                                        Icon(
                                            Icons.Rounded.MusicNote, null,
                                            tint = if (active) Color(0xFF8AB4F8) else Color.White.copy(alpha = 0.5f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            item.name.substringBeforeLast('.'),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (active) Color(0xFF8AB4F8) else Color.White,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            if (item.size > 0) Formatters.formatFileSize(item.size) else item.extension.uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.55f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Track Info
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    displayTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    displayArtist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Surface(shape = RoundedCornerShape(8.dp), color = Color.White.copy(alpha = 0.1f)) {
                    Text(
                        formatInfo,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                }
            }

            AnimatedVisibility(visible = playback.error != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF4F1D1B)
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ErrorOutline, null, tint = Color(0xFFFFB4AB), modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(playback.error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = Color(0xFFFFDAD6), modifier = Modifier.weight(1f))
                        IconButton(onClick = { AudioPlaybackController.retry() }) {
                            Icon(Icons.Rounded.Refresh, "Retry", tint = Color.White)
                        }
                        if (track.provider != StorageProviderType.GOOGLE_DRIVE) {
                            IconButton(onClick = { FileActions.openItem(context, track) }) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open external", tint = Color.White)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Seek Slider
            val durationMs = playback.durationMs
            val safeDuration = durationMs.coerceAtLeast(1L).toFloat()
            val sliderValue = if (isScrubbing) scrubPosition else playback.positionMs.toFloat().coerceIn(0f, safeDuration)
            Slider(
                value = sliderValue,
                onValueChange = { isScrubbing = true; scrubPosition = it },
                onValueChangeFinished = {
                    AudioPlaybackController.seekTo(scrubPosition.toLong())
                    isScrubbing = false
                },
                valueRange = 0f..safeDuration,
                enabled = durationMs > 0L,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color(0xFF8AB4F8),
                    inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                )
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    Formatters.formatDuration(if (isScrubbing) scrubPosition.toLong() else playback.positionMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.7f)
                )
                Text(
                    Formatters.formatDuration(durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.7f)
                )
            }

            Spacer(Modifier.height(8.dp))

            // Main Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { AudioPlaybackController.toggleShuffle() }) {
                    Icon(
                        Icons.Rounded.Shuffle, "Shuffle",
                        tint = if (playback.shuffle) Color(0xFF8AB4F8) else Color.White.copy(alpha = 0.55f)
                    )
                }
                IconButton(onClick = { AudioPlaybackController.previous() }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(34.dp))
                }
                FilledIconButton(
                    onClick = { AudioPlaybackController.togglePlayPause() },
                    modifier = Modifier.size(72.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF101828)
                    )
                ) {
                    Icon(
                        if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(38.dp)
                    )
                }
                IconButton(onClick = { AudioPlaybackController.next() }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(34.dp))
                }
                IconButton(onClick = { AudioPlaybackController.cycleRepeat() }) {
                    Icon(
                        if (playback.repeat == AudioRepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        "Repeat",
                        tint = if (playback.repeat != AudioRepeatMode.OFF) Color(0xFF8AB4F8) else Color.White.copy(alpha = 0.55f)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Secondary Controls
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { AudioPlaybackController.seekBy(-10_000L) }) {
                    Icon(Icons.Rounded.Replay10, "Back 10 seconds", tint = Color.White.copy(alpha = 0.8f))
                }
                Box {
                    TextButton(onClick = { speedMenuOpen = true }) {
                        Icon(Icons.Rounded.Speed, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("${playback.speed}x", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    }
                    DropdownMenu(expanded = speedMenuOpen, onDismissRequest = { speedMenuOpen = false }) {
                        listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                            DropdownMenuItem(
                                text = { Text("${spd}x") },
                                onClick = { AudioPlaybackController.setSpeed(spd); speedMenuOpen = false }
                            )
                        }
                    }
                }
                Box {
                    TextButton(onClick = { sleepMenuOpen = true }) {
                        Icon(
                            Icons.Rounded.Bedtime, null,
                            tint = if (sleepRemainingSec > 0) Color(0xFF8AB4F8) else Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(18.dp)
                        )
                        if (sleepRemainingSec > 0) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "${sleepRemainingSec / 60}:${"%02d".format(sleepRemainingSec % 60)}",
                                color = Color(0xFF8AB4F8),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                    DropdownMenu(expanded = sleepMenuOpen, onDismissRequest = { sleepMenuOpen = false }) {
                        listOf(0 to "Off", 5 to "5 min", 15 to "15 min", 30 to "30 min", 60 to "60 min").forEach { (mins, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = { sleepRemainingSec = mins * 60; sleepMenuOpen = false }
                            )
                        }
                    }
                }
                IconButton(onClick = { AudioPlaybackController.seekBy(10_000L) }) {
                    Icon(Icons.Rounded.Forward10, "Forward 10 seconds", tint = Color.White.copy(alpha = 0.8f))
                }
                IconButton(onClick = { showQueue = !showQueue }) {
                    Icon(
                        Icons.AutoMirrored.Rounded.QueueMusic, "Queue",
                        tint = if (showQueue) Color(0xFF8AB4F8) else Color.White.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayingBars() {
    val transition = rememberInfiniteTransition(label = "eq")
    val h1 by transition.animateFloat(0.25f, 1f, infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse), label = "b1")
    val h2 by transition.animateFloat(0.9f, 0.3f, infiniteRepeatable(tween(340, easing = LinearEasing), RepeatMode.Reverse), label = "b2")
    val h3 by transition.animateFloat(0.35f, 0.95f, infiniteRepeatable(tween(500, easing = LinearEasing), RepeatMode.Reverse), label = "b3")
    Row(
        modifier = Modifier.size(20.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        listOf(h1, h2, h3).forEach { frac ->
            Box(
                Modifier
                    .width(4.dp)
                    .height((16.dp * frac).coerceAtLeast(3.dp))
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFF8AB4F8))
            )
        }
    }
}
