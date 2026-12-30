package com.glarry.filemanager.feature.files

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.glarry.filemanager.domain.usecase.ArchiveFormat
import com.glarry.filemanager.domain.usecase.ArchiveManager
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.design.AccentBlue
import com.glarry.filemanager.core.design.AccentBlueSoft
import com.glarry.filemanager.core.design.BorderSubtle
import com.glarry.filemanager.core.design.ConfirmDeleteDialog
import com.glarry.filemanager.core.design.CreateFolderDialog
import com.glarry.filemanager.core.design.DragScrollTarget
import com.glarry.filemanager.core.design.EmptyStateView
import com.glarry.filemanager.core.design.FileGridItem
import com.glarry.filemanager.core.design.ItemActionsSheet
import com.glarry.filemanager.core.design.ItemDetailsDialog
import com.glarry.filemanager.core.design.SheetAction
import com.glarry.filemanager.core.design.FileRowItem
import com.glarry.filemanager.core.design.PureWhite
import com.glarry.filemanager.core.design.RenameDialog
import com.glarry.filemanager.core.design.SurfaceVariant
import com.glarry.filemanager.core.design.TextPrimary
import com.glarry.filemanager.core.design.TextSecondary
import com.glarry.filemanager.core.design.dragSelectItem
import com.glarry.filemanager.core.design.rememberDragSelectState
import com.glarry.filemanager.domain.model.FileSortField
import com.glarry.filemanager.domain.model.SortDirection
import com.glarry.filemanager.domain.model.StorageItem
import java.io.File

@Composable
fun FilesScreen(
    viewModel: FilesViewModel,
    onOpenFile: (String) -> Unit,
    onOpenMedia: (List<StorageItem>, Int) -> Unit = { _, _ -> },
    onOpenAudio: (List<StorageItem>, StorageItem) -> Unit = { _, _ -> },
    onOpenCode: (String, String) -> Unit = { _, _ -> },
    onOpenTransfers: () -> Unit = {},
    onOpenTrash: () -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var actionsFor by remember { mutableStateOf<StorageItem?>(null) }
    var detailsFor by remember { mutableStateOf<StorageItem?>(null) }
    var deleteSingle by remember { mutableStateOf<StorageItem?>(null) }
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.openSafTree(uri)
    }

    fun openItem(item: StorageItem) {
        val dir = item.file
        when {
            item.isDirectory && dir != null -> viewModel.loadDirectory(dir)
            item.isDirectory && item.hasContentUri -> viewModel.openSafDirectory(item)
            item.category == com.glarry.filemanager.domain.model.FileCategory.IMAGES ||
                item.category == com.glarry.filemanager.domain.model.FileCategory.VIDEOS -> {
                viewModel.recordOpened(item)
                val media = viewModel.uiState.value.filteredItems.filter {
                    !it.isDirectory && (it.category == com.glarry.filemanager.domain.model.FileCategory.IMAGES ||
                        it.category == com.glarry.filemanager.domain.model.FileCategory.VIDEOS)
                }
                onOpenMedia(media, media.indexOfFirst { it.id == item.id }.coerceAtLeast(0))
            }
            item.isAudio -> {
                viewModel.recordOpened(item)
                val tracks = viewModel.uiState.value.filteredItems.filter { it.isAudio }
                onOpenAudio(tracks.ifEmpty { listOf(item) }, item)
            }
            item.isCodeOrText -> {
                viewModel.recordOpened(item)
                onOpenCode(item.path, item.name)
            }
            else -> {
                viewModel.recordOpened(item)
                onOpenFile(item.path)
            }
        }
    }

    val state by viewModel.uiState.collectAsState()
    val liveQuickLinks by viewModel.quickLinksFlow.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshStorageRoots() }
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    var gridBounds by remember { mutableStateOf<Rect?>(null) }
    var listBounds by remember { mutableStateOf<Rect?>(null) }
    val dragSelect = rememberDragSelectState(
        scrollTarget = if (state.isGridView) DragScrollTarget.Grid(gridState)
        else DragScrollTarget.List(listState),
        viewport = { if (state.isGridView) gridBounds else listBounds },
        hitTest = hitTest@{ position ->
            val bounds = (if (state.isGridView) gridBounds else listBounds) ?: return@hitTest null
            val local = position - bounds.topLeft
            val key = if (state.isGridView) {
                gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                    local.x >= info.offset.x && local.x <= info.offset.x + info.size.width &&
                        local.y >= info.offset.y && local.y <= info.offset.y + info.size.height
                }?.key
            } else {
                listState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                    local.y >= info.offset && local.y <= info.offset + info.size
                }?.key
            }
            key as? String
        },
        onItemHit = { id ->
            state.filteredItems.firstOrNull { it.id == id }?.let { viewModel.selectItem(it) }
        }
    )

    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var itemToRename by remember { mutableStateOf<StorageItem?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var isSearchActive by remember { mutableStateOf(false) }
    var extractToFor by remember { mutableStateOf<StorageItem?>(null) }
    var passwordPromptFor by remember { mutableStateOf<Pair<StorageItem, File>?>(null) }
    var compressItemsFor by remember { mutableStateOf<List<StorageItem>?>(null) }

    BackHandler(enabled = state.isSelectionMode || isSearchActive || !state.isAtRoot || state.safStack.isNotEmpty()) {
        when {
            state.isSelectionMode -> viewModel.clearSelection()
            isSearchActive -> { isSearchActive = false; viewModel.setSearchQuery("") }
            else -> viewModel.navigateUp()
        }
    }

    LaunchedEffect(state.statusMessage, state.canUndo) {
        state.statusMessage?.let { message ->
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = if (state.canUndo) "Undo" else null,
                duration = if (state.canUndo) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete()
            viewModel.clearStatusMessage()
        }
    }

    Scaffold(
        topBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = PureWhite,
                shadowElevation = 2.dp
            ) {
                Column {
                    if (state.isSelectionMode) {
                        // Selection Mode Top Bar
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { viewModel.clearSelection() }) {
                                    Icon(Icons.Default.Close, contentDescription = "Close Selection")
                                }
                                Text(
                                    text = "${state.selectedIds.size} selected",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { viewModel.selectAll() }) {
                                    Icon(Icons.Default.SelectAll, contentDescription = "Select All")
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                @Composable
                                fun selAction(
                                    icon: androidx.compose.ui.graphics.vector.ImageVector,
                                    label: String,
                                    destructive: Boolean = false,
                                    onClick: () -> Unit
                                ) {
                                    val tint = if (destructive) com.glarry.filemanager.core.design.DangerRed else MaterialTheme.colorScheme.onSurface
                                    Column(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable(onClick = onClick)
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.height(2.dp))
                                        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
                                    }
                                }
                                selAction(Icons.Default.Share, "Share") { FileActions.shareItems(context, viewModel.selectedItems()) }
                                selAction(Icons.Default.ContentCopy, "Copy") { viewModel.copySelected() }
                                selAction(Icons.Default.ContentCut, "Cut") { viewModel.cutSelected() }
                                selAction(Icons.Rounded.FolderZip, "Zip") { compressItemsFor = viewModel.selectedItems() }
                                selAction(Icons.Rounded.Lock, "Vault") { viewModel.moveToVault(viewModel.selectedItems()) }
                                if (state.selectedIds.size == 1) {
                                    selAction(Icons.Default.Info, "Properties") {
                                        viewModel.selectedItems().firstOrNull()?.let { detailsFor = it }
                                    }
                                }
                                selAction(Icons.Default.Delete, "Delete", destructive = true) { showDeleteConfirmDialog = true }
                            }
                        }
                    } else {
                        // Standard Top Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (state.safStack.isNotEmpty() || !state.isAtRoot) {
                                IconButton(onClick = { viewModel.navigateUp() }) {
                                    Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                                }
                            }
                            Text(
                                text = "Files",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )

                            IconButton(onClick = { isSearchActive = !isSearchActive }) {
                                Icon(Icons.Rounded.Search, contentDescription = "Search")
                            }

                            IconButton(onClick = { viewModel.toggleViewMode() }) {
                                Icon(
                                    imageVector = if (state.isGridView) Icons.Default.ViewList else Icons.Default.GridView,
                                    contentDescription = "Toggle View"
                                )
                            }

                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(Icons.Default.Sort, contentDescription = "Sort")
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Name (A to Z)") },
                                        onClick = {
                                            viewModel.setSort(FileSortField.NAME, SortDirection.ASCENDING)
                                            showSortMenu = false
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Name (Z to A)") },
                                        onClick = {
                                            viewModel.setSort(FileSortField.NAME, SortDirection.DESCENDING)
                                            showSortMenu = false
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Date (Newest first)") },
                                        onClick = {
                                            viewModel.setSort(FileSortField.DATE_MODIFIED, SortDirection.DESCENDING)
                                            showSortMenu = false
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Size (Largest first)") },
                                        onClick = {
                                            viewModel.setSort(FileSortField.SIZE, SortDirection.DESCENDING)
                                            showSortMenu = false
                                        }
                                    )
                                }
                            }

                            Box {
                                IconButton(onClick = { showMoreMenu = true }) {
                                    Icon(Icons.Rounded.MoreVert, contentDescription = "More")
                                }
                                DropdownMenu(
                                    expanded = showMoreMenu,
                                    onDismissRequest = { showMoreMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("New folder") },
                                        leadingIcon = { Icon(Icons.Default.CreateNewFolder, null) },
                                        onClick = {
                                            showMoreMenu = false
                                            showCreateFolderDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Trash") },
                                        leadingIcon = { Icon(Icons.Default.Delete, null) },
                                        onClick = {
                                            showMoreMenu = false
                                            onOpenTrash()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Transfer Center") },
                                        leadingIcon = { Icon(Icons.Rounded.SwapVert, null) },
                                        onClick = {
                                            showMoreMenu = false
                                            onOpenTransfers()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Choose folder with SAF…") },
                                        leadingIcon = { Icon(Icons.Rounded.Folder, null) },
                                        onClick = { showMoreMenu = false; treePicker.launch(null) }
                                    )
                                    if (state.savedSafTreeUri != null) {
                                        DropdownMenuItem(
                                            text = { Text("Browse selected folder") },
                                            leadingIcon = { Icon(Icons.Rounded.Folder, null) },
                                            onClick = { showMoreMenu = false; viewModel.browseSavedSafTree() }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Search input bar
                    AnimatedVisibility(visible = isSearchActive && !state.isSelectionMode) {
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = { viewModel.setSearchQuery(it) },
                            placeholder = { Text("Search files & folders...") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentBlue,
                                unfocusedBorderColor = BorderSubtle
                            )
                        )
                    }

                    // Auto-scrolling Breadcrumb Path Navigation (handles deep/long folder names cleanly)
                    val crumbs = remember(state.currentDirectory, state.safStack) {
                        if (state.safStack.isNotEmpty()) {
                            state.safStack.mapIndexed { idx, loc ->
                                loc.name to { viewModel.browseSafStack(idx) }
                            }
                        } else {
                            val rootPath = viewModel.repository.getRootDirectory().absolutePath
                            val currentPath = state.currentDirectory.absolutePath
                            val isOnPrimary = currentPath.startsWith(rootPath)
                            val rootLabel = if (isOnPrimary) "Internal" else "Storage"
                            val list = mutableListOf<Pair<String, () -> Unit>>(
                                rootLabel to { viewModel.loadDirectory(viewModel.repository.getRootDirectory()) }
                            )
                            val relative = if (isOnPrimary) {
                                currentPath.removePrefix(rootPath)
                            } else {
                                currentPath.removePrefix("/storage/")
                            }
                            var cumulative = if (isOnPrimary) rootPath else "/storage"
                            relative.split(File.separator).filter { it.isNotBlank() }.forEach { part ->
                                cumulative += File.separator + part
                                val target = File(cumulative)
                                list.add(part to { viewModel.loadDirectory(target) })
                            }
                            list
                        }
                    }
                    val crumbListState = rememberLazyListState()
                    LaunchedEffect(crumbs.size, state.currentDirectory.absolutePath, state.safStack.size) {
                        if (crumbs.isNotEmpty()) crumbListState.animateScrollToItem(crumbs.lastIndex)
                    }
                    LazyRow(
                        state = crumbListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SurfaceVariant),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        itemsIndexed(crumbs) { index, (label, onTap) ->
                            val isLast = index == crumbs.lastIndex
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isLast) AccentBlueSoft else PureWhite.copy(alpha = 0f),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = !isLast, onClick = onTap)
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isLast) AccentBlue else TextSecondary,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .widthIn(max = 160.dp)
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                if (!isLast) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = TextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            if (state.clipboardState.isActive && state.clipboardState.items.isNotEmpty()) {
                FloatingActionButton(
                    onClick = { viewModel.pasteClipboard() },
                    containerColor = AccentBlue,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "Paste")
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = "Paste (${state.clipboardState.items.size})")
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = PureWhite
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).background(PureWhite)) {
        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (state.savedSafTreeUri != null) {
                item {
                    androidx.compose.material3.FilterChip(
                        selected = state.safStack.isNotEmpty(),
                        onClick = { viewModel.browseSavedSafTree() },
                        label = { Text("Selected folder") },
                        colors = com.glarry.filemanager.core.design.glarryFilterChipColors(),
                        border = com.glarry.filemanager.core.design.glarryFilterChipBorder(state.safStack.isNotEmpty())
                    )
                }
            }
            items(liveQuickLinks) { (label, dir) ->
                val here = state.safStack.isEmpty() && state.currentDirectory.absolutePath == dir.absolutePath
                androidx.compose.material3.FilterChip(
                    selected = here,
                    onClick = { viewModel.loadDirectory(dir) },
                    label = { Text(label) },
                    colors = com.glarry.filemanager.core.design.glarryFilterChipColors(),
                    border = com.glarry.filemanager.core.design.glarryFilterChipBorder(here)
                )
            }
            item {
                FilterChip(
                    selected = false,
                    onClick = { treePicker.launch(null) },
                    leadingIcon = { Icon(Icons.Rounded.Usb, null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Add OTG / USB") },
                    colors = com.glarry.filemanager.core.design.glarryFilterChipColors(),
                    border = com.glarry.filemanager.core.design.glarryFilterChipBorder(false)
                )
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(PureWhite)
        ) {
            when {
                state.isLoading -> {
                    com.glarry.filemanager.core.design.SkeletonList()
                }
                state.filteredItems.isEmpty() -> {
                    EmptyStateView(
                        icon = Icons.Rounded.Folder,
                        title = "Folder is empty",
                        message = "No files or subdirectories found in this directory.",
                        actionLabel = "Create New Folder",
                        onActionClick = { showCreateFolderDialog = true }
                    )
                }
                state.isGridView -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = gridState,
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { gridBounds = it.boundsInWindow() }
                    ) {
                        items(state.filteredItems, key = { it.id }, contentType = { if (it.isDirectory) "dir" else "file" }) { item ->
                            val isSelected = item.id in state.selectedIds
                            FileGridItem(
                                item = item,
                                isSelectionMode = state.isSelectionMode,
                                isSelected = isSelected,
                                modifier = Modifier
                                    .animateItem()
                                    .dragSelectItem(item.id, dragSelect, enabled = true),
                                onClick = {
                                    if (dragSelect.shouldSuppressClick(item.id)) return@FileGridItem
                                    if (state.isSelectionMode) viewModel.toggleItemSelection(item) else openItem(item)
                                },
                                onLongClick = null
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { listBounds = it.boundsInWindow() },
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(state.filteredItems, key = { it.id }, contentType = { if (it.isDirectory) "dir" else "file" }) { item ->
                            val isSelected = item.id in state.selectedIds
                            FileRowItem(
                                item = item,
                                isSelectionMode = state.isSelectionMode,
                                isSelected = isSelected,
                                modifier = Modifier
                                    .animateItem()
                                    .dragSelectItem(item.id, dragSelect, enabled = true),
                                onClick = {
                                    if (dragSelect.shouldSuppressClick(item.id)) return@FileRowItem
                                    if (state.isSelectionMode) viewModel.toggleItemSelection(item) else openItem(item)
                                },
                                onLongClick = null,
                                onFavoriteToggle = {
                                    viewModel.toggleFavorite(item)
                                },
                                onMoreOptions = {
                                    actionsFor = item
                                }
                            )
                        }
                    }
                }
            }
        }
        }
    }

    if (showCreateFolderDialog) {
        CreateFolderDialog(
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                viewModel.createFolder(name)
                showCreateFolderDialog = false
            }
        )
    }

    if (showDeleteConfirmDialog) {
        ConfirmDeleteDialog(
            itemCount = state.selectedIds.size,
            localTrash = state.safStack.isEmpty(),
            allowPermanentToggle = state.safStack.isEmpty(),
            onDismiss = { showDeleteConfirmDialog = false },
            onConfirm = {
                viewModel.deleteSelected(deletePermanently = false)
                showDeleteConfirmDialog = false
            },
            onConfirmPermanent = {
                viewModel.deleteSelected(deletePermanently = true)
                showDeleteConfirmDialog = false
            }
        )
    }

    actionsFor?.let { item ->
        val isArchive = item.file != null && ArchiveManager.isExtractable(item.extension)
        ItemActionsSheet(
            title = item.name,
            subtitle = if (item.isDirectory) "Folder" else com.glarry.filemanager.core.common.Formatters.formatFileSize(item.size),
            actions = buildList {
                if (!item.isDirectory) {
                    add(SheetAction("Open", Icons.Default.OpenInNew) { openItem(item) })
                    if (item.isCodeOrText) {
                        add(SheetAction("Open with external app", Icons.Default.OpenInNew) { onOpenFile(item.path) })
                    }
                    add(SheetAction("Share", Icons.Default.Share) { FileActions.shareItems(context, listOf(item)) })
                }
                if (isArchive) {
                    add(SheetAction("Extract here", Icons.Default.Unarchive) {
                        val dest = File(item.file!!.parentFile, item.file!!.nameWithoutExtension)
                        viewModel.extractHere(item, onPasswordRequired = { passwordPromptFor = item to dest })
                    })
                    add(SheetAction("Extract to…", Icons.Rounded.Folder) {
                        extractToFor = item
                    })
                }
                if (item.file != null) {
                    add(SheetAction("Compress (ZIP / 7z)", Icons.Rounded.FolderZip) {
                        compressItemsFor = listOf(item)
                    })
                    if (!item.isDirectory) {
                        add(SheetAction("Move to Vault", Icons.Rounded.Lock) {
                            viewModel.moveToVault(listOf(item))
                        })
                    }
                }
                add(SheetAction("Rename", Icons.Default.Edit) { itemToRename = item })
                add(SheetAction(if (item.isDirectory) "Properties" else "Details", Icons.Default.Info) { detailsFor = item })
                add(SheetAction("Delete", Icons.Default.Delete, destructive = true) { deleteSingle = item })
            },
            onDismiss = { actionsFor = null }
        )
    }
    detailsFor?.let { ItemDetailsDialog(it) { detailsFor = null } }
    deleteSingle?.let { item ->
        ConfirmDeleteDialog(
            itemCount = 1, itemName = item.name,
            localTrash = item.file != null,
            allowPermanentToggle = item.file != null,
            onDismiss = { deleteSingle = null },
            onConfirm = { viewModel.deleteItems(listOf(item), deletePermanently = false); deleteSingle = null },
            onConfirmPermanent = { viewModel.deleteItems(listOf(item), deletePermanently = true); deleteSingle = null }
        )
    }

    extractToFor?.let { archiveItem ->
        val roots = liveQuickLinks.map { it.second }.distinctBy { it.absolutePath }
        LocalExtractFolderDialog(
            initialDir = archiveItem.file?.parentFile ?: state.currentDirectory,
            quickDirs = liveQuickLinks,
            onDismiss = { extractToFor = null },
            onSelect = { chosenDir ->
                extractToFor = null
                val target = File(chosenDir, archiveItem.file?.nameWithoutExtension ?: "extracted")
                viewModel.extractTo(archiveItem, target, onPasswordRequired = { passwordPromptFor = archiveItem to target })
            }
        )
    }

    passwordPromptFor?.let { (archiveItem, destDir) ->
        var pw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { passwordPromptFor = null },
            title = { Text("Archive password") },
            text = {
                OutlinedTextField(
                    value = pw,
                    onValueChange = { pw = it },
                    label = { Text("Password for ${archiveItem.name}") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val p = pw
                    passwordPromptFor = null
                    viewModel.extractTo(archiveItem, destDir, password = p)
                }) { Text("Extract") }
            },
            dismissButton = { TextButton(onClick = { passwordPromptFor = null }) { Text("Cancel") } }
        )
    }

    compressItemsFor?.let { itemsToZip ->
        var archiveName by remember {
            mutableStateOf(
                if (itemsToZip.size == 1) itemsToZip.first().name.substringBeforeLast('.')
                else "archive_${System.currentTimeMillis() / 1000}"
            )
        }
        var format by remember { mutableStateOf(ArchiveFormat.ZIP) }
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { compressItemsFor = null },
            title = { Text("Compress ${itemsToZip.size} item${if (itemsToZip.size == 1) "" else "s"}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = archiveName,
                        onValueChange = { archiveName = it },
                        label = { Text("Archive name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ArchiveFormat.entries.forEach { f ->
                            FilterChip(
                                selected = format == f,
                                onClick = { format = f },
                                label = { Text(f.ext.uppercase()) },
                                colors = com.glarry.filemanager.core.design.glarryFilterChipColors(),
                                border = com.glarry.filemanager.core.design.glarryFilterChipBorder(format == f)
                            )
                        }
                    }
                    if (format == ArchiveFormat.ZIP) {
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password (optional, AES-256)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text("Note: 7z password creation isn't supported yet; use ZIP for AES-256 password protection.", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val nm = archiveName
                    val fm = format
                    val pw = password.takeIf { fm == ArchiveFormat.ZIP && it.isNotEmpty() }
                    compressItemsFor = null
                    viewModel.compressItems(itemsToZip, nm, fm, pw)
                }) { Text("Create .${format.ext}") }
            },
            dismissButton = { TextButton(onClick = { compressItemsFor = null }) { Text("Cancel") } }
        )
    }

    itemToRename?.let { item ->
        RenameDialog(
            currentName = item.name,
            onDismiss = { itemToRename = null },
            onConfirm = { newName ->
                viewModel.renameItem(item, newName)
                itemToRename = null
            }
        )
    }
}

@Composable
private fun LocalExtractFolderDialog(
    initialDir: File,
    quickDirs: List<Pair<String, File>>,
    onDismiss: () -> Unit,
    onSelect: (File) -> Unit
) {
    var currentDir by remember { mutableStateOf(initialDir) }
    val subDirs = remember(currentDir) {
        currentDir.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith('.') }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Extract to…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(quickDirs) { (label, dir) ->
                        FilterChip(
                            selected = currentDir.absolutePath == dir.absolutePath,
                            onClick = { currentDir = dir },
                            label = { Text(label) },
                            colors = com.glarry.filemanager.core.design.glarryFilterChipColors(),
                            border = com.glarry.filemanager.core.design.glarryFilterChipBorder(currentDir.absolutePath == dir.absolutePath)
                        )
                    }
                }
                Text(
                    currentDir.absolutePath,
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentBlue,
                    maxLines = 2
                )
                currentDir.parentFile?.takeIf { it.canRead() }?.let { parent ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { currentDir = parent }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.ArrowBack, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Up (${parent.name.ifBlank { "/" }})", style = MaterialTheme.typography.bodySmall)
                    }
                }
                LazyColumn(Modifier.height(220.dp)) {
                    items(subDirs, key = { it.absolutePath }) { d ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { currentDir = d }.padding(horizontal = 4.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Folder, null, tint = AccentBlue, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(d.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, modifier = Modifier.weight(1f))
                            Icon(Icons.Rounded.ChevronRight, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSelect(currentDir) }) { Text("Extract here") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
