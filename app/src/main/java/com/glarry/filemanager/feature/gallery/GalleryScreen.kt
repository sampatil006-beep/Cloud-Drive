package com.glarry.filemanager.feature.gallery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.Coil
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.glarry.filemanager.data.drive.OfflinePreviews
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.design.AccentBlue
import com.glarry.filemanager.core.design.AccentBlueSoft
import com.glarry.filemanager.core.design.ConfirmDeleteDialog
import com.glarry.filemanager.core.design.DragScrollTarget
import com.glarry.filemanager.core.design.EmptyStateView
import com.glarry.filemanager.core.design.PureWhite
import com.glarry.filemanager.core.design.SkeletonGrid
import com.glarry.filemanager.core.design.SurfaceVariant
import com.glarry.filemanager.core.design.TextPrimary
import com.glarry.filemanager.core.design.TextSecondary
import com.glarry.filemanager.core.design.bounceClick
import com.glarry.filemanager.core.design.dragSelectItem
import com.glarry.filemanager.core.design.rememberDragSelectState
import com.glarry.filemanager.domain.model.FileCategory
import com.glarry.filemanager.domain.model.StorageItem

data class GalleryRequest(val tab: Int = TAB_ALL, val nonce: Int = 0)

@Composable
fun GalleryScreen(
    viewModel: GalleryViewModel,
    request: GalleryRequest,
    onOpenMedia: (items: List<StorageItem>, index: Int) -> Unit,
    onOpenDrives: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val state by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val gridState = rememberLazyGridState()
    var confirmDelete by remember { mutableStateOf(false) }
    val tabs = listOf("All", "Photos", "Videos", "Drive")
    val gridBounds = remember { mutableStateOf<Rect?>(null) }
    val dragSelect = rememberDragSelectState(
        scrollTarget = DragScrollTarget.Grid(gridState),
        viewport = { gridBounds.value },
        hitTest = hitTest@{ position ->
            val bounds = gridBounds.value ?: return@hitTest null
            val local = position - bounds.topLeft
            gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                local.x >= info.offset.x && local.x <= info.offset.x + info.size.width &&
                    local.y >= info.offset.y && local.y <= info.offset.y + info.size.height
            }?.key as? String
        },
        onItemHit = { id ->
            if (state.visibleItems.any { it.id == id }) viewModel.select(id)
        }
    )

    LaunchedEffect(Unit) { viewModel.ensureLoaded() }
    LaunchedEffect(request) { viewModel.setTab(request.tab) }
    LaunchedEffect(state.selectedTab) { gridState.scrollToItem(0) }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); viewModel.consumeMessage() }
    }

    BackHandler(enabled = state.isSelectionMode) { viewModel.clearSelection() }

    // Infinite scroll for the Drive tab.
    val nearEnd by remember {
        derivedStateOf {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            state.selectedTab == TAB_DRIVE && info.totalItemsCount > 0 && last >= info.totalItemsCount - 18
        }
    }
    LaunchedEffect(nearEnd) {
        if (nearEnd && state.drive.nextToken != null) viewModel.loadDrive()
    }

    Scaffold(
        topBar = {
            Surface(modifier = Modifier.fillMaxWidth(), color = PureWhite) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (state.isSelectionMode) 8.dp else 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.isSelectionMode) {
                            IconButton(onClick = { viewModel.clearSelection() }) {
                                Icon(Icons.Rounded.Close, "Cancel selection")
                            }
                            Text(
                                "${state.selectedIds.size} selected",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { viewModel.selectAll() }) { Icon(Icons.Rounded.SelectAll, "Select all") }
                            if (state.selectedTab != TAB_DRIVE) {
                                IconButton(onClick = { FileActions.shareItems(context, viewModel.selectedItems()) }) {
                                    Icon(Icons.Rounded.Share, "Share")
                                }
                            }
                            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.Delete, "Delete") }
                        } else {
                            Text(
                                "Gallery",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                    }

                    TabRow(
                        selectedTabIndex = state.selectedTab,
                        containerColor = PureWhite,
                        contentColor = AccentBlue,
                        indicator = { positions ->
                            TabRowDefaults.SecondaryIndicator(
                                Modifier.tabIndicatorOffset(positions[state.selectedTab]),
                                color = AccentBlue,
                                height = 3.dp
                            )
                        }
                    ) {
                        tabs.forEachIndexed { index, title ->
                            val selected = state.selectedTab == index
                            Tab(
                                selected = selected,
                                onClick = { viewModel.setTab(index) },
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (index == TAB_DRIVE) {
                                            Icon(Icons.Rounded.Cloud, null, modifier = Modifier.size(16.dp), tint = if (selected) AccentBlue else TextSecondary)
                                            Box(Modifier.size(4.dp))
                                        }
                                        Text(
                                            title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) AccentBlue else TextSecondary
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = PureWhite
    ) { padding ->
        Box(Modifier.fillMaxSize().background(PureWhite).padding(padding)) {
            val driveTab = state.selectedTab == TAB_DRIVE
            val items = state.visibleItems

            when {
                !driveTab && state.isLoading -> SkeletonGrid()

                !driveTab && items.isEmpty() && state.localError != null -> EmptyStateView(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = "Couldn't read local media",
                    message = state.localError ?: "Storage query failed",
                    actionLabel = "Try again",
                    onActionClick = { viewModel.loadLocal() }
                )

                !driveTab && items.isEmpty() -> EmptyStateView(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = "No media found",
                    message = "Photos and videos on your device will show up here.",
                    actionLabel = "Refresh",
                    onActionClick = { viewModel.loadLocal() }
                )

                driveTab && state.drive.email == null -> EmptyStateView(
                    icon = Icons.Rounded.Cloud,
                    title = "See your Drive photos here",
                    message = "Sign in with Google once and every photo and video in your Drive appears in this tab.",
                    actionLabel = "Connect Google Drive",
                    onActionClick = onOpenDrives
                )

                driveTab && state.drive.items.isEmpty() && state.drive.isLoading -> SkeletonGrid()

                driveTab && state.drive.items.isEmpty() && state.drive.error != null -> EmptyStateView(
                    icon = Icons.Rounded.Cloud,
                    title = if (state.drive.needsReconnect) "Reconnect Google Drive" else "Couldn't load Drive",
                    message = state.drive.error ?: "",
                    actionLabel = if (state.drive.needsReconnect) "Open Drive" else "Try again",
                    onActionClick = if (state.drive.needsReconnect) onOpenDrives else ({ viewModel.loadDrive(reset = true) })
                )

                driveTab && state.drive.items.isEmpty() -> EmptyStateView(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = if (!state.drive.isOnline) "No saved Drive photos yet" else "No photos or videos in Drive",
                    message = if (!state.drive.isOnline) {
                        "Connect to internet and tap Sync now. Saved items show here even offline."
                    } else "Nothing to show yet.",
                    actionLabel = if (!state.drive.isOnline) "Sync now" else "Refresh",
                    onActionClick = if (!state.drive.isOnline) {
                        { viewModel.syncDriveNow() }
                    } else {
                        { viewModel.loadDrive(reset = true) }
                    }
                )

                else -> {
                    val offlineEnabled = remember(context, state.selectedTab) {
                        state.selectedTab == TAB_DRIVE && OfflinePreviews.enabled(context)
                    }
                    val activeLoader = remember(context, offlineEnabled) {
                        if (offlineEnabled) OfflinePreviews.loader(context) else Coil.imageLoader(context)
                    }
                    val driveToken = state.drive.email?.let { viewModel.token(it) }
                    LazyVerticalGrid(
                        state = gridState,
                        columns = if (driveTab) GridCells.Fixed(3) else GridCells.Adaptive(112.dp),
                        contentPadding = PaddingValues(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { gridBounds.value = it.boundsInWindow() }
                    ) {
                        if (driveTab && shouldShowDriveSyncBanner(state.drive)) {
                            item(key = "drive-sync", span = { GridItemSpan(maxLineSpan) }) {
                                DriveSyncBanner(
                                    state = state.drive,
                                    onSync = { viewModel.syncDriveNow() }
                                )
                            }
                        }
                        itemsIndexed(items, key = { _, item -> item.id }, contentType = { _, _ -> "tile" }) { index, item ->
                            val selected = item.id in state.selectedIds
                            MediaTile(
                                item = item,
                                selected = selected,
                                selectionMode = state.isSelectionMode,
                                driveToken = if (item.accountId != null) driveToken else null,
                                offlinePreview = offlineEnabled && item.accountId != null,
                                imageLoader = activeLoader,
                                modifier = Modifier
                                    .animateItem()
                                    .dragSelectItem(item.id, dragSelect, enabled = true),
                                onClick = {
                                    if (dragSelect.shouldSuppressClick(item.id)) return@MediaTile
                                    if (state.isSelectionMode) viewModel.toggleSelect(item.id)
                                    else onOpenMedia(items, index)
                                },
                                onLongClick = null
                            )
                        }
                        if (driveTab && state.drive.isLoading) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = AccentBlue, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDeleteDialog(
            itemCount = state.selectedIds.size,
            trashMode = state.selectedTab == TAB_DRIVE,
            localTrash = state.selectedTab != TAB_DRIVE,
            onDismiss = { confirmDelete = false },
            onConfirm = { confirmDelete = false; viewModel.deleteSelected() }
        )
    }
}

private fun shouldShowDriveSyncBanner(state: DriveTabState): Boolean =
    !state.isOnline || state.sync.isSyncing || state.sync.isPending || state.sync.error != null

@Composable
private fun DriveSyncBanner(state: DriveTabState, onSync: () -> Unit) {
    val syncing = state.sync.isSyncing
    val pending = state.sync.isPending
    val offline = !state.isOnline
    val title = when {
        syncing -> "Syncing Google Drive…"
        pending -> "Waiting for internet"
        state.sync.error != null -> "Sync paused"
        offline -> "Offline mode"
        else -> "Drive sync"
    }
    val subtitle = when {
        syncing -> "${state.sync.loaded.coerceAtLeast(state.indexedCount)} files indexed"
        pending -> "Sync starts automatically when you're online."
        state.sync.error != null -> state.sync.error
        offline -> "Showing saved items • Last synced ${Formatters.formatDate(state.lastSyncedAt)}"
        else -> "${state.indexedCount} files • Last synced ${Formatters.formatDate(state.lastSyncedAt)}"
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = SurfaceVariant
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (offline) Icons.Rounded.CloudOff else Icons.Rounded.Sync,
                contentDescription = null,
                tint = AccentBlue,
                modifier = Modifier.size(20.dp)
            )
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 2
                )
            }
            if (syncing) {
                CircularProgressIndicator(Modifier.size(20.dp), color = AccentBlue, strokeWidth = 2.dp)
            } else {
                TextButton(onClick = onSync) { Text("Sync now") }
            }
        }
    }
}

@Composable
private fun MediaTile(
    item: StorageItem,
    selected: Boolean,
    selectionMode: Boolean,
    driveToken: String?,
    offlinePreview: Boolean,
    imageLoader: coil.ImageLoader,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val inset by animateDpAsState(
        targetValue = if (selected) 8.dp else 0.dp,
        animationSpec = androidx.compose.animation.core.tween(140),
        label = "tileInset"
    )
    val corner by animateDpAsState(
        targetValue = if (selected) 10.dp else 0.dp,
        animationSpec = androidx.compose.animation.core.tween(140),
        label = "tileCorner"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .background(if (selected) AccentBlueSoft else SurfaceVariant)
            .bounceClick(onClick = onClick, onLongClick = onLongClick, pressedScale = 0.97f)
    ) {
        val isDrive = item.accountId != null
        val isDriveImage = isDrive && item.category == FileCategory.IMAGES
        val fileId = remember(item.id) { item.id.removePrefix("drive_") }
        var stage by remember(item.id, item.thumbnailUri, driveToken) {
            mutableStateOf(
                when {
                    !isDrive -> 0
                    item.thumbnailUri != null -> 0
                    isDriveImage && driveToken != null -> 2
                    else -> 3
                }
            )
        }
        val dataUrl: Any? = when {
            !isDrive -> item.thumbnailUri ?: item.path
            stage == 0 || stage == 1 -> item.thumbnailUri
            stage == 2 && isDriveImage && driveToken != null ->
                com.glarry.filemanager.data.drive.GoogleDriveProvider.mediaUrl(fileId)
            else -> null
        }
        if (dataUrl != null) {
            val request = remember(dataUrl, stage, item.modifiedAt, driveToken, offlinePreview) {
                val b = ImageRequest.Builder(context)
                    .data(dataUrl)
                    .size(256)
                    .crossfade(true)
                if (isDrive) {
                    if (offlinePreview && stage == 0) b.diskCacheKey(OfflinePreviews.key(
                        item.accountId!!, fileId, item.modifiedAt))
                    else b.diskCachePolicy(CachePolicy.DISABLED)
                }
                if (isDrive && stage != 1 && driveToken != null) {
                    b.addHeader("Authorization", "Bearer $driveToken")
                }
                b.build()
            }
            AsyncImage(
                model = request,
                imageLoader = imageLoader,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                onError = {
                    if (isDrive) {
                        stage = when {
                            stage == 0 -> 1
                            stage == 1 && isDriveImage && driveToken != null -> 2
                            else -> 3
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inset.value.takeIf { it.isFinite() && it >= 0f }?.dp ?: 0.dp)
                    .clip(RoundedCornerShape(corner.value.takeIf { it.isFinite() && it >= 0f }?.dp ?: 0.dp))
            )
        } else {
            com.glarry.filemanager.core.design.FileCategoryIcon(
                category = item.category,
                isDirectory = false,
                modifier = Modifier.align(Alignment.Center).size(36.dp)
            )
        }

        if (item.category == FileCategory.VIDEOS) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, "Video", tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }

        AnimatedVisibility(
            visible = selectionMode,
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut()
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (selected) AccentBlue else Color.Black.copy(alpha = 0.25f))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(15.dp))
            }
        }
    }
}
