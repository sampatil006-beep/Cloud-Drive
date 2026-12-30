package com.glarry.filemanager.feature.preview

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.util.Rational
import androidx.annotation.OptIn
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.media3.common.PlaybackParameters
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.design.AccentBlue
import com.glarry.filemanager.core.design.DangerRed
import com.glarry.filemanager.core.design.DetailLine
import com.glarry.filemanager.core.design.ItemActionsSheet
import com.glarry.filemanager.core.design.SheetAction
import com.glarry.filemanager.core.design.configureEdgeToEdgeDialog
import com.glarry.filemanager.data.drive.GoogleDriveProvider
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.domain.model.MediaEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Full-screen viewer for photos and videos (local + Google Drive).
 *  - swipe left / right moves to the next / previous item (images AND videos)
 *  - pinch, pan and double-tap zoom with bounds
 *  - tap toggles the chrome, hold opens the options sheet
 *  - Share / Details / Delete (or Download / Trash for Drive items)
 */
@OptIn(UnstableApi::class)
@Composable
fun MediaViewer(
    items: List<MediaEntry>,
    startIndex: Int,
    onClose: () -> Unit,
    onDeleted: (MediaEntry) -> Unit = {}
) {
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val container = remember { (context.applicationContext as GlarryApp).container }
    val repository = container.repository

    var list by remember { mutableStateOf(items) }
    val pagerState = rememberPagerState(initialPage = startIndex.coerceIn(0, items.lastIndex)) { list.size }
    var chromeVisible by remember { mutableStateOf(true) }
    var showOptions by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    var driveToken by remember { mutableStateOf<String?>(null) }
    var playbackSpeed by remember { mutableStateOf(1.0f) }
    var speedMenuOpen by remember { mutableStateOf(false) }

    val current: MediaEntry? = list.getOrNull(pagerState.currentPage)
    val settled: MediaEntry? = list.getOrNull(pagerState.settledPage)

    // Drive items need a bearer token for thumbnails, full images and video streaming.
    LaunchedEffect(current?.driveAccount) {
        val email = current?.driveAccount
        driveToken = if (email != null) repository.driveProvider.accessToken(email) else null
    }

    // One player for the whole viewer; it follows whichever video page is active.
    val httpFactory = remember { DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true) }
    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context)
                    .setDataSourceFactory(DefaultDataSource.Factory(context, httpFactory))
            )
            .build()
            .apply { repeatMode = Player.REPEAT_MODE_OFF }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
        player.pause()
    }

    LaunchedEffect(playbackSpeed) {
        player.playbackParameters = PlaybackParameters(playbackSpeed)
    }

    LaunchedEffect(settled?.id, driveToken) {
        val entry = settled
        if (entry == null || !entry.isVideo) {
            player.stop()
            player.clearMediaItems()
        } else {
            val uri: Uri? = when {
                entry.localUri != null -> Uri.parse(entry.localUri)
                entry.localPath != null -> Uri.fromFile(File(entry.localPath))
                entry.driveFileId != null && driveToken != null -> {
                    httpFactory.setDefaultRequestProperties(mapOf("Authorization" to "Bearer $driveToken"))
                    Uri.parse(GoogleDriveProvider.mediaUrl(entry.driveFileId))
                }
                else -> null
            }
            if (uri != null) {
                player.setMediaItem(MediaItem.fromUri(uri))
                player.prepare()
                player.playWhenReady = true
            }
        }
    }

    fun deleteCurrent() {
        val entry = current ?: return
        scope.launch {
            var permanentlyDeleted = false
            val ok = withContext(Dispatchers.IO) {
                if (entry.localPath != null) {
                    container.trashManager.trash(File(entry.localPath)).isSuccess
                } else if (entry.localUri != null) {
                    val uri = Uri.parse(entry.localUri)
                    if (container.trashManager.trashMediaUri(uri, name = entry.name).isSuccess) {
                        true
                    } else {
                        val deleted = container.repository.safProvider.delete(uri).getOrDefault(false)
                        if (deleted) permanentlyDeleted = true
                        deleted
                    }
                } else if (entry.driveFileId != null && entry.driveAccount != null) {
                    repository.driveProvider.trash(entry.driveAccount, entry.driveFileId).isSuccess
                } else false
            }
            if (ok) {
                onDeleted(entry)
                val remaining = list.filterNot { it.id == entry.id }
                if (remaining.isEmpty()) onClose() else list = remaining
                FileActions.toast(context, when {
                    entry.isDrive -> "Moved to Drive trash"
                    permanentlyDeleted -> "Deleted permanently"
                    else -> "Moved to Trash"
                })
            } else {
                FileActions.toast(context, "Couldn't delete. Check storage permission.")
            }
        }
    }

    fun downloadCurrent() {
        val entry = current ?: return
        val email = entry.driveAccount ?: return
        val id = entry.driveFileId ?: return
        val mime = if (entry.isVideo) "video/*" else "image/*"
        container.transferManager.enqueueDownload(email, id, entry.name, entry.size, mime)
        FileActions.toast(context, "Download queued – see Transfer Center")
    }

    fun shareCurrent() {
        val entry = current ?: return
        when {
            entry.localUri != null -> FileActions.shareUris(context, listOf(Uri.parse(entry.localUri)), listOf(context.contentResolver.getType(Uri.parse(entry.localUri)) ?: "*/*"))
            entry.localPath != null -> FileActions.share(context, listOf(File(entry.localPath)))
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false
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

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AnimatedVisibility(
                visibleState = remember { MutableTransitionState(false).apply { targetState = true } },
                enter = fadeIn(tween(220)) + scaleIn(tween(280), initialScale = 0.92f)
            ) {
                Box(Modifier.fillMaxSize()) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        beyondViewportPageCount = 1,
                        pageSpacing = 16.dp,
                        key = { index -> list.getOrNull(index)?.id ?: index }
                    ) { page ->
                        val entry = list.getOrNull(page)
                        if (entry != null) {
                            if (entry.isVideo) {
                                VideoPage(
                                    entry = entry,
                                    active = pagerState.settledPage == page,
                                    player = player,
                                    driveToken = driveToken,
                                    onLongPress = { showOptions = true }
                                )
                            } else {
                                ImagePage(
                                    entry = entry,
                                    driveToken = driveToken,
                                    onTap = { chromeVisible = !chromeVisible },
                                    onLongPress = { showOptions = true }
                                )
                            }
                        }
                    }

                    val showChrome = chromeVisible || current?.isVideo == true

                    AnimatedVisibility(
                        visible = showChrome,
                        modifier = Modifier.align(Alignment.TopCenter),
                        enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it / 2 },
                        exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { -it / 2 }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
                                .windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                                )
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = onClose) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    current?.name ?: "",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${pagerState.currentPage + 1} of ${list.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.7f)
                                )
                            }
                            if (current?.isVideo == true) {
                                Box {
                                    TextButton(onClick = { speedMenuOpen = true }) {
                                        Icon(Icons.Rounded.Speed, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("${playbackSpeed}x", color = Color.White, style = MaterialTheme.typography.labelLarge)
                                    }
                                    DropdownMenu(expanded = speedMenuOpen, onDismissRequest = { speedMenuOpen = false }) {
                                        listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                                            DropdownMenuItem(
                                                text = { Text("${spd}x") },
                                                onClick = { playbackSpeed = spd; speedMenuOpen = false }
                                            )
                                        }
                                    }
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    IconButton(onClick = {
                                        val act = context as? Activity ?: return@IconButton
                                        runCatching {
                                            act.enterPictureInPictureMode(
                                                PictureInPictureParams.Builder()
                                                    .setAspectRatio(Rational(16, 9))
                                                    .build()
                                            )
                                        }
                                    }) {
                                        Icon(Icons.Rounded.PictureInPictureAlt, "Picture in Picture", tint = Color.White)
                                    }
                                }
                            }
                            IconButton(onClick = { showOptions = true }) {
                                Icon(Icons.Rounded.MoreVert, "Options", tint = Color.White)
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = showChrome,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
                        exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it / 2 }
                    ) {
                        val isDrive = current?.isDrive == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                                .windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            if (isDrive) {
                                ViewerAction(Icons.Rounded.Download, "Download") { downloadCurrent() }
                            } else {
                                ViewerAction(Icons.Rounded.Share, "Share") { shareCurrent() }
                            }
                            ViewerAction(Icons.Rounded.Info, "Details") { showDetails = true }
                            ViewerAction(Icons.Rounded.Delete, if (isDrive) "Trash" else "Delete", tint = Color(0xFFFF8A80)) {
                                confirmDelete = true
                            }
                        }
                    }
                }
            }
        }

        if (showOptions && current != null) {
            val entry = current
            val actions = buildList {
                if (entry.isDrive) {
                    add(SheetAction("Download to phone", Icons.Rounded.Download) { downloadCurrent() })
                } else {
                    add(SheetAction("Share", Icons.Rounded.Share) { shareCurrent() })
                    add(SheetAction("Open with…", Icons.AutoMirrored.Rounded.OpenInNew) {
                        when {
                            entry.localUri != null -> FileActions.openUri(context, Uri.parse(entry.localUri), context.contentResolver.getType(Uri.parse(entry.localUri)) ?: "*/*", entry.name)
                            entry.localPath != null -> FileActions.open(context, File(entry.localPath))
                        }
                    })
                }
                add(SheetAction("Details", Icons.Rounded.Info) { showDetails = true })
                add(SheetAction(if (entry.isDrive) "Move to Drive trash" else "Delete", Icons.Rounded.Delete, destructive = true) {
                    confirmDelete = true
                })
            }
            ItemActionsSheet(
                title = entry.name,
                subtitle = Formatters.formatFileSize(entry.size),
                actions = actions,
                onDismiss = { showOptions = false }
            )
        }

        if (confirmDelete && current != null) {
            val isDrive = current.isDrive
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text(if (isDrive) "Move to Drive trash?" else "Move to Trash?") },
                text = {
                    Text(
                        if (isDrive) "\"${current.name}\" will be moved to your Google Drive trash."
                        else "\"${current.name}\" will be moved to Trash so you can restore it within 30 days."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { confirmDelete = false; deleteCurrent() },
                        colors = com.glarry.filemanager.core.design.glarryDangerButtonColors()
                    ) { Text("Move to trash") }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
            )
        }

        if (showDetails && current != null) {
            AlertDialog(
                onDismissRequest = { showDetails = false },
                title = { Text("Details") },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DetailLine("Name", current.name)
                        DetailLine(
                            "Location",
                            com.glarry.filemanager.core.common.PathFormatters.compactPath(
                                current.localPath ?: "Google Drive (${current.driveAccount})",
                                maxSegments = 4
                            )
                        )
                        if (current.size > 0) DetailLine("Size", Formatters.formatFileSize(current.size))
                        if (current.modifiedAt > 0) DetailLine("Modified", Formatters.formatDate(current.modifiedAt))
                        DetailLine("Type", if (current.isVideo) "Video" else "Photo")
                    }
                },
                confirmButton = { TextButton(onClick = { showDetails = false }) { Text("Close", color = AccentBlue) } }
            )
        }
    }
}

@Composable
private fun ViewerAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ImagePage(
    entry: MediaEntry,
    driveToken: String?,
    onTap: () -> Unit,
    onLongPress: () -> Unit
) {
    val context = LocalContext.current

    ZoomableBox(onTap = onTap, onLongPress = onLongPress) {
        // Drive: show the cached thumbnail instantly while the full picture streams in.
        if (entry.isDrive && entry.thumbnailUrl != null && driveToken != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(entry.thumbnailUrl)
                    .addHeader("Authorization", "Bearer $driveToken")
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }

        val request = remember(entry.id, driveToken) {
            when {
                entry.localPath != null -> ImageRequest.Builder(context)
                    .data(File(entry.localPath))
                    .size(3072)
                    .crossfade(true)
                    .build()
                entry.localUri != null -> ImageRequest.Builder(context)
                    .data(Uri.parse(entry.localUri))
                    .size(3072)
                    .crossfade(true)
                    .build()
                entry.driveFileId != null && driveToken != null -> ImageRequest.Builder(context)
                    .data(GoogleDriveProvider.mediaUrl(entry.driveFileId))
                    .addHeader("Authorization", "Bearer $driveToken")
                    .memoryCacheKey("drive_full_${entry.driveFileId}")
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .size(3072)
                    .crossfade(true)
                    .build()
                else -> null
            }
        }
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = entry.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoPage(
    entry: MediaEntry,
    active: Boolean,
    player: ExoPlayer,
    driveToken: String?,
    onLongPress: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var gestureLabel by remember { mutableStateOf<String?>(null) }
    var gestureIsVolume by remember { mutableStateOf(false) }
    var seekBadge by remember { mutableStateOf<String?>(null) }
    var seekToken by remember { mutableStateOf(0) }
    var gestureToken by remember { mutableStateOf(0) }

    LaunchedEffect(seekToken) {
        if (seekBadge != null) {
            kotlinx.coroutines.delay(700L)
            seekBadge = null
        }
    }
    LaunchedEffect(gestureToken) {
        if (gestureLabel != null) {
            kotlinx.coroutines.delay(900L)
            gestureLabel = null
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val poster = remember(entry.id, driveToken) {
            when {
                entry.localPath != null -> ImageRequest.Builder(context).data(File(entry.localPath)).build()
                entry.localUri != null -> ImageRequest.Builder(context).data(Uri.parse(entry.localUri)).build()
                entry.thumbnailUrl != null && driveToken != null -> ImageRequest.Builder(context)
                    .data(entry.thumbnailUrl)
                    .addHeader("Authorization", "Bearer $driveToken")
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .build()
                else -> null
            }
        }
        if (poster != null) {
            AsyncImage(
                model = poster,
                contentDescription = entry.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (active) {
            var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = true
                        controllerShowTimeoutMs = 2500
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        playerViewRef = this
                    }
                },
                onRelease = { it.player = null },
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    )
                    .padding(bottom = 76.dp)
            )

            // Gesture layer covering video area above ExoPlayer seekbar:
            // double-tap left/right = -10s/+10s, vertical drag left = brightness, right = volume.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 80.dp, bottom = 150.dp)
                    .pointerInput(player) {
                        detectTapGestures(
                            onTap = {
                                playerViewRef?.let { pv ->
                                    if (pv.isControllerFullyVisible) pv.hideController() else pv.showController()
                                }
                            },
                            onDoubleTap = { offset ->
                                val forward = offset.x > size.width / 2f
                                val delta = if (forward) 10_000L else -10_000L
                                val maxDur = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                                player.seekTo((player.currentPosition + delta).coerceIn(0L, maxDur))
                                seekBadge = if (forward) "+10s »" else "« -10s"
                                seekToken++
                            },
                            onLongPress = { onLongPress() }
                        )
                    }
                    .pointerInput(activity) {
                        var brightness = activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        var volAcc = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                        var isRightSide = false
                        detectVerticalDragGestures(
                            onDragStart = { start ->
                                isRightSide = start.x > size.width / 2f
                                brightness = activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
                                volAcc = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                            },
                            onVerticalDrag = { _, dragAmount ->
                                val frac = -dragAmount / size.height.coerceAtLeast(1).toFloat()
                                if (isRightSide) {
                                    volAcc = (volAcc + frac * maxVol * 1.4f).coerceIn(0f, maxVol.toFloat())
                                    val newVol = volAcc.toInt()
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                                    gestureIsVolume = true
                                    gestureLabel = "${((newVol * 100f) / maxVol).toInt()}%"
                                } else if (activity != null) {
                                    brightness = (brightness + frac * 1.4f).coerceIn(0.02f, 1f)
                                    activity.window.attributes = activity.window.attributes.apply {
                                        screenBrightness = brightness
                                    }
                                    gestureIsVolume = false
                                    gestureLabel = "${(brightness * 100f).toInt()}%"
                                }
                                gestureToken++
                            }
                        )
                    }
            )

            seekBadge?.let { txt ->
                Box(
                    Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Text(txt, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }

            gestureLabel?.let { txt ->
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 100.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black.copy(alpha = 0.75f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (gestureIsVolume) Icons.Rounded.VolumeUp else Icons.Rounded.Brightness6,
                        null, tint = Color.White, modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(txt, color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Box(
                Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Video", tint = Color.White, modifier = Modifier.size(40.dp))
            }
        }
    }
}
