package com.glarry.filemanager.feature.drives

import android.accounts.AccountManager
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.design.AccentBlue
import com.glarry.filemanager.core.design.AccentBlueSoft
import com.glarry.filemanager.core.design.BorderSubtle
import com.glarry.filemanager.core.design.ConfirmDeleteDialog
import com.glarry.filemanager.core.design.DangerRed
import com.glarry.filemanager.core.design.DragScrollTarget
import com.glarry.filemanager.core.design.FileCategoryIcon
import com.glarry.filemanager.core.design.ItemActionsSheet
import com.glarry.filemanager.core.design.ItemDetailsDialog
import com.glarry.filemanager.core.design.PureWhite
import com.glarry.filemanager.core.design.SheetAction
import com.glarry.filemanager.core.design.SkeletonList
import com.glarry.filemanager.core.design.StorageUsageBar
import com.glarry.filemanager.core.design.SurfaceVariant
import com.glarry.filemanager.core.design.TextPrimary
import com.glarry.filemanager.core.design.TextSecondary
import com.glarry.filemanager.core.design.TextTertiary
import com.glarry.filemanager.core.design.bounceClick
import com.glarry.filemanager.core.design.dragSelectItem
import com.glarry.filemanager.core.design.rememberDragSelectState
import com.glarry.filemanager.core.design.staggeredAppear
import com.glarry.filemanager.core.design.WarningOrangeSoft
import com.glarry.filemanager.core.design.glarryDangerButtonColors
import com.glarry.filemanager.core.design.glarryFilterChipBorder
import com.glarry.filemanager.core.design.glarryFilterChipColors
import com.glarry.filemanager.core.design.glarryPrimaryButtonColors
import com.glarry.filemanager.data.drive.DriveAuth
import com.glarry.filemanager.data.drive.DriveSection
import com.glarry.filemanager.domain.model.DriveAccount
import com.glarry.filemanager.domain.model.FileCategory
import com.glarry.filemanager.domain.model.StorageItem
import java.io.File

@Composable
fun DrivesScreen(
    viewModel: DrivesViewModel,
    onOpenMedia: (List<StorageItem>, Int) -> Unit,
    onOpenTransfers: () -> Unit = {},
    onOpenAutoMove: () -> Unit = {},
    onOpenFreeUpSpace: () -> Unit = {},
    onOpenUnifiedSearch: () -> Unit = {},
    onOpenPowerTools: () -> Unit = {},
    onOpenAudio: (List<StorageItem>, StorageItem) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val gridState = rememberLazyGridState()

    var searchOpen by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var actionsFor by remember { mutableStateOf<StorageItem?>(null) }
    var detailsFor by remember { mutableStateOf<StorageItem?>(null) }
    var trashFor by remember { mutableStateOf<StorageItem?>(null) }
    var signOutFor by remember { mutableStateOf<DriveAccount?>(null) }
    var addMenuOpen by remember { mutableStateOf(false) }
    var createFolderOpen by remember { mutableStateOf(false) }
    var phoneBackupOpen by remember { mutableStateOf(false) }
    var renameFor by remember { mutableStateOf<StorageItem?>(null) }
    var deleteForeverFor by remember { mutableStateOf<StorageItem?>(null) }
    var confirmBulkDelete by remember { mutableStateOf(false) }
    val picker by viewModel.folderPicker.collectAsState()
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
            if (state.files.any { it.id == id }) viewModel.select(id)
        }
    )

    val uploadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.upload(uri) }

    // Always open the system Google Account picker when adding an account so it never
    // silently loops back to the first signed-in account.
    val accountPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val chosen = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
            viewModel.onAccountChosen(chosen)
        }
    }
    fun launchAccountPicker() {
        try {
            accountPickerLauncher.launch(DriveAuth.accountChooserIntent())
        } catch (_: Exception) {
            viewModel.signIn()
        }
    }

    // Google's own consent / account screen (shown by the Identity API when it is needed).
    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onConsentResult(if (result.resultCode == Activity.RESULT_OK) result.data else null)
    }
    LaunchedEffect(state.consent) {
        state.consent?.let {
            try {
                consentLauncher.launch(IntentSenderRequest.Builder(it).build())
            } catch (_: Exception) {
                viewModel.onConsentResult(null)
            }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); viewModel.consumeMessage() }
    }

    LaunchedEffect(state.shareUrl) {
        state.shareUrl?.let { url ->
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("Google Drive link", url))
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, url)
            }
            try {
                context.startActivity(Intent.createChooser(send, "Share link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                FileActions.toast(context, "Link copied to clipboard")
            }
            viewModel.consumeShareUrl()
        }
    }

    val canGoBack = state.query.isNotBlank() || state.section != DriveSection.MY_DRIVE || state.folderPath.size > 1
    BackHandler(enabled = state.isSelectionMode) { viewModel.clearSelection() }
    BackHandler(enabled = !state.isSelectionMode && canGoBack) { viewModel.navigateUp() }

    val nearEnd by remember {
        derivedStateOf {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 6
        }
    }
    LaunchedEffect(nearEnd) { if (nearEnd) viewModel.loadMore() }

    Scaffold(
        topBar = {
            Surface(Modifier.fillMaxWidth(), color = PureWhite) {
                Column {
                    if (state.isSelectionMode) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { viewModel.clearSelection() }) {
                                    Icon(Icons.Rounded.Close, "Cancel selection")
                                }
                                Text(
                                    "${state.selectedIds.size} selected",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { viewModel.selectAll() }) {
                                    Icon(Icons.Rounded.SelectAll, "Select all")
                                }
                            }
                            if (state.section != DriveSection.TRASH) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    @Composable
                                    fun driveSelAction(
                                        icon: androidx.compose.ui.graphics.vector.ImageVector,
                                        label: String,
                                        destructive: Boolean = false,
                                        onClick: () -> Unit
                                    ) {
                                        val tint = if (destructive) DangerRed else TextPrimary
                                        Column(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable(onClick = onClick)
                                                .padding(horizontal = 14.dp, vertical = 6.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.height(2.dp))
                                            Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
                                        }
                                    }
                                    driveSelAction(Icons.Rounded.DriveFileMove, "Move") { viewModel.openFolderPickerMulti(copy = false) }
                                    driveSelAction(Icons.Rounded.ContentCopy, "Copy") { viewModel.openFolderPickerMulti(copy = true) }
                                    driveSelAction(Icons.Rounded.Download, "Download") { viewModel.downloadSelected() }
                                    driveSelAction(Icons.Rounded.Delete, "Delete", destructive = true) { confirmBulkDelete = true }
                                }
                            }
                        }
                    } else {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Google Drive", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    state.activeAccount?.email ?: "Your cloud, inside CLOUD",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (state.activeAccount != null) {
                                if (state.section != DriveSection.TRASH) {
                                    Box {
                                        IconButton(onClick = { addMenuOpen = true }) {
                                            Icon(Icons.Rounded.Add, "Add to Drive")
                                        }
                                        DropdownMenu(
                                            expanded = addMenuOpen,
                                            onDismissRequest = { addMenuOpen = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Upload file") },
                                                leadingIcon = { Icon(Icons.Rounded.UploadFile, null) },
                                                onClick = {
                                                    addMenuOpen = false
                                                    uploadLauncher.launch(arrayOf("*/*"))
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("New folder") },
                                                leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                                                onClick = {
                                                    addMenuOpen = false
                                                    createFolderOpen = true
                                                }
                                            )
                                          DropdownMenuItem(
                                              text = { Text("Back up phone storage") },
                                              leadingIcon = { Icon(Icons.Rounded.Cloud, null) },
                                              onClick = {
                                                  addMenuOpen = false
                                                  phoneBackupOpen = true
                                              }
                                          )
                                        }
                                    }
                                }
                                IconButton(onClick = {
                                    searchOpen = !searchOpen
                                    if (!searchOpen) { searchText = ""; viewModel.clearSearch() }
                                }) { Icon(if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search, "Search") }
                                AccountMenu(
                                    state.accounts,
                                    state.activeAccount,
                                    viewModel,
                                    onAddAccount = { launchAccountPicker() },
                                    onSignOut = { signOutFor = it },
                                    onOpenTransfers = onOpenTransfers,
                                    onOpenAutoMove = onOpenAutoMove,
                                    onOpenFreeUpSpace = onOpenFreeUpSpace,
                                    onOpenUnifiedSearch = onOpenUnifiedSearch,
                                    onOpenPowerTools = onOpenPowerTools
                                )
                            }
                        }
                    }
                    AnimatedVisibility(visible = searchOpen && state.activeAccount != null) {
                        OutlinedTextField(
                            value = searchText,
                            onValueChange = { searchText = it },
                            placeholder = { Text("Search your whole Drive") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { viewModel.search(searchText) }),
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = AccentBlue, unfocusedBorderColor = BorderSubtle),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = PureWhite
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).background(PureWhite)) {
            val active = state.activeAccount
            if (active == null) {
                SignInHero(isSigningIn = state.isSigningIn, onSignIn = { launchAccountPicker() })
            } else {
                PullToRefreshBox(
                    isRefreshing = state.isRefreshing,
                    onRefresh = { viewModel.refresh() },
                    modifier = Modifier.fillMaxSize()
                ) {
                    val isMediaGrid = state.section == DriveSection.PHOTOS ||
                        state.section == DriveSection.VIDEOS
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = gridState,
                        modifier = Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { gridBounds.value = it.boundsInWindow() },
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        item(key = "account", span = { GridItemSpan(maxLineSpan) }) {
                            AccountCard(active)
                        }

                        item(key = "sync", span = { GridItemSpan(maxLineSpan) }) {
                            DriveSyncCard(state = state, onSync = { viewModel.syncNow() })
                        }

                        if (state.needsReconnect) {
                            item(key = "reconnect", span = { GridItemSpan(maxLineSpan) }) {
                                ReconnectBanner(
                                    message = state.error ?: "Reconnect to keep browsing Drive.",
                                    busy = state.isSigningIn,
                                    onReconnect = { viewModel.signIn(active.email) }
                                )
                            }
                        }

                        item(key = "sections", span = { GridItemSpan(maxLineSpan) }) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(vertical = 8.dp)
                            ) {
                                items(DriveSection.values().toList()) { section ->
                                    FilterChip(
                                        selected = state.section == section && state.query.isBlank(),
                                        onClick = { viewModel.setSection(section) },
                                        label = { Text(section.label) },
                                        leadingIcon = { Icon(sectionIcon(section), null, Modifier.size(18.dp)) },
                                        colors = glarryFilterChipColors(),
                                        border = glarryFilterChipBorder(state.section == section && state.query.isBlank())
                                    )
                                }
                            }
                        }

                        if (state.section == DriveSection.TRASH && state.query.isBlank()) {
                            item(key = "trash_info", span = { GridItemSpan(maxLineSpan) }) {
                                TrashBanner(
                                    showEmpty = state.files.isNotEmpty(),
                                    onEmpty = { viewModel.emptyTrash() }
                                )
                            }
                        }

                        item(key = "crumbs", span = { GridItemSpan(maxLineSpan) }) {
                            Breadcrumbs(
                                title = when {
                                    state.query.isNotBlank() -> "Results for “${state.query}”"
                                    state.section == DriveSection.MY_DRIVE -> null
                                    else -> state.section.label
                                },
                                path = if (state.section == DriveSection.MY_DRIVE && state.query.isBlank()) state.folderPath else emptyList(),
                                onJump = { viewModel.navigateTo(it) }
                            )
                        }

                        when {
                            state.isLoading && state.files.isEmpty() -> item(
                                key = "skeleton",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                Box(Modifier.fillMaxWidth().height(420.dp)) { SkeletonList(count = 7) }
                            }
                            state.files.isEmpty() && !state.needsReconnect -> item(
                                key = "empty",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                EmptyDriveMessage(state.error, trash = state.section == DriveSection.TRASH)
                            }
                            isMediaGrid -> gridItems(state.files, key = { it.id }, contentType = { "media" }) { file ->
                                val canSelect = state.section != DriveSection.TRASH
                                DriveMediaTile(
                                    item = file,
                                    token = state.token,
                                    selected = file.id in state.selectedIds,
                                    selectionMode = state.isSelectionMode,
                                    modifier = Modifier.dragSelectItem(
                                        key = file.id,
                                        state = dragSelect,
                                        enabled = canSelect
                                    ),
                                    onClick = {
                                        if (dragSelect.shouldSuppressClick(file.id)) return@DriveMediaTile
                                        if (state.isSelectionMode) viewModel.toggleSelectItem(file.id)
                                        else viewModel.openFile(
                                            file,
                                            onOpenMedia = onOpenMedia,
                                            onOpenLocal = { FileActions.open(context, it) },
                                            onOpenAudio = onOpenAudio
                                        )
                                    },
                                    onLongClick = if (canSelect) null else ({ actionsFor = file })
                                )
                            }
                            else -> gridItems(
                                items = state.files,
                                key = { it.id },
                                span = { GridItemSpan(maxLineSpan) },
                                contentType = { "row" }
                            ) { file ->
                                val canSelect = state.section != DriveSection.TRASH
                                DriveRow(
                                    item = file,
                                    token = state.token,
                                    selected = file.id in state.selectedIds,
                                    selectionMode = state.isSelectionMode,
                                    modifier = Modifier.dragSelectItem(
                                        key = file.id,
                                        state = dragSelect,
                                        enabled = canSelect
                                    ),
                                    onClick = {
                                        if (dragSelect.shouldSuppressClick(file.id)) return@DriveRow
                                        when {
                                            state.isSelectionMode -> viewModel.toggleSelectItem(file.id)
                                            state.section == DriveSection.TRASH -> actionsFor = file
                                            else -> viewModel.openFile(
                                                file,
                                                onOpenMedia = onOpenMedia,
                                                onOpenLocal = { FileActions.open(context, it) },
                                                onOpenAudio = onOpenAudio
                                            )
                                        }
                                    },
                                    onMore = { actionsFor = file }
                                )
                            }
                        }

                        if (state.nextPageToken != null && state.files.isNotEmpty()) {
                            item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(22.dp), color = AccentBlue, strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                }
            }

            // Floating progress pill for downloads / opening
            AnimatedVisibility(
                visible = state.busyLabel != null,
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shadowElevation = 6.dp
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.inverseOnSurface,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            state.busyLabel ?: "",
                            color = MaterialTheme.colorScheme.inverseOnSurface,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }

    actionsFor?.let { item ->
        val inTrash = state.section == DriveSection.TRASH
        val actions = buildList {
            if (inTrash) {
                add(SheetAction("Restore", Icons.Rounded.RestoreFromTrash) { viewModel.restore(item) })
                add(SheetAction("Delete forever", Icons.Rounded.DeleteForever, destructive = true) {
                    deleteForeverFor = item
                })
                add(SheetAction("Details", Icons.Rounded.Info) { detailsFor = item })
            } else {
                add(SheetAction(if (item.isDirectory) "Open folder" else "Open", Icons.AutoMirrored.Rounded.OpenInNew) {
                    viewModel.openFile(item, onOpenMedia, { FileActions.open(context, it) }, onOpenAudio)
                })
                if (!item.isDirectory) {
                    add(SheetAction("Download to phone", Icons.Rounded.Download) { viewModel.download(item) })
                }
                if (item.category == FileCategory.APK) {
                    add(SheetAction("Install", Icons.Rounded.Android) { viewModel.installApk(item) })
                }
                add(SheetAction("Rename", Icons.Rounded.DriveFileRenameOutline) { renameFor = item })
                add(SheetAction("Move to folder", Icons.Rounded.DriveFileMove) {
                    viewModel.openFolderPicker(item, copy = false)
                })
                add(SheetAction("Copy to folder", Icons.Rounded.ContentCopy) {
                    viewModel.openFolderPicker(item, copy = true)
                })
                add(SheetAction("Share link", Icons.Rounded.Link) { viewModel.share(item) })
                add(SheetAction("Details", Icons.Rounded.Info) { detailsFor = item })
                add(SheetAction("Move to Drive trash", Icons.Rounded.Delete, destructive = true) { trashFor = item })
            }
        }
        ItemActionsSheet(
            title = item.name,
            subtitle = if (item.isDirectory) "Folder" else Formatters.formatFileSize(item.size),
            actions = actions,
            onDismiss = { actionsFor = null }
        )
    }

    detailsFor?.let { ItemDetailsDialog(it) { detailsFor = null } }

    if (phoneBackupOpen) {
        state.activeAccount?.let { account ->
            PhoneBackupDialog(
                email = account.email,
                currentFolderId = if (state.section == DriveSection.MY_DRIVE)
                    state.folderPath.lastOrNull()?.first ?: "root" else "root",
                onDismiss = { phoneBackupOpen = false }
            )
        }
    }
    if (createFolderOpen) {
        TextInputDialog(
            title = "New folder",
            label = "Folder name",
            initial = "",
            confirmLabel = "Create",
            onDismiss = { createFolderOpen = false },
            onConfirm = { name -> viewModel.createFolder(name); createFolderOpen = false }
        )
    }

    renameFor?.let { item ->
        TextInputDialog(
            title = "Rename",
            label = "Name",
            initial = item.name,
            confirmLabel = "Rename",
            onDismiss = { renameFor = null },
            onConfirm = { name -> viewModel.rename(item, name); renameFor = null }
        )
    }

    trashFor?.let { item ->
        ConfirmDeleteDialog(
            itemCount = 1,
            itemName = item.name,
            trashMode = true,
            allowPermanentToggle = true,
            onDismiss = { trashFor = null },
            onConfirm = { viewModel.trash(item); trashFor = null },
            onConfirmPermanent = { viewModel.deleteForever(item); trashFor = null }
        )
    }

    if (confirmBulkDelete) {
        ConfirmDeleteDialog(
            itemCount = state.selectedIds.size,
            trashMode = true,
            allowPermanentToggle = true,
            onDismiss = { confirmBulkDelete = false },
            onConfirm = { confirmBulkDelete = false; viewModel.deleteSelected(deleteForever = false) },
            onConfirmPermanent = { confirmBulkDelete = false; viewModel.deleteSelected(deleteForever = true) }
        )
    }

    deleteForeverFor?.let { item ->
        ConfirmDeleteDialog(
            itemCount = 1,
            itemName = item.name,
            trashMode = false,
            onDismiss = { deleteForeverFor = null },
            onConfirm = { viewModel.deleteForever(item); deleteForeverFor = null }
        )
    }

    picker?.let { pickerState ->
        DriveFolderPicker(
            state = pickerState,
            accounts = state.accounts,
            onSelectAccount = { email -> viewModel.pickerSelectAccount(email) },
            onInto = { folder -> viewModel.pickerInto(folder) },
            onJump = { index -> viewModel.pickerJump(index) },
            onClose = { viewModel.pickerClose() },
            onConfirm = { viewModel.confirmFolderPicker() }
        )
    }

    signOutFor?.let { account ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { signOutFor = null },
            title = { Text("Disconnect account?") },
            text = { Text("${account.email} will be removed from CLOUD. Your files in Google Drive are not touched.") },
            confirmButton = {
                Button(
                    onClick = { viewModel.disconnect(account.email); signOutFor = null },
                    colors = glarryDangerButtonColors()
                ) { Text("Disconnect") }
            },
            dismissButton = { TextButton(onClick = { signOutFor = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun DriveSyncCard(state: DrivesUiState, onSync: () -> Unit) {
    val syncing = state.sync.isSyncing
    val pending = state.sync.isPending
    val offline = !state.isOnline
    val lastSynced = state.syncInfo?.lastSyncedAt ?: state.sync.lastSyncedAt
    val count = state.syncInfo?.indexedCount ?: state.indexedCount
    val error = state.sync.error
    val title = when {
        syncing -> "Syncing Google Drive…"
        pending -> "Waiting for internet"
        error != null -> "Sync paused"
        offline -> "Offline mode"
        else -> "Drive is ready offline"
    }
    val subtitle = when {
        syncing -> "${state.sync.loaded.coerceAtLeast(count)} files indexed"
        pending -> "Sync starts automatically when you're back online."
        error != null -> error
        offline && count == 0 -> "No saved data yet. Connect and tap Sync now."
        offline -> "Showing saved data • Last synced ${Formatters.formatDate(lastSynced)}"
        else -> "$count files • Last synced ${Formatters.formatDate(lastSynced)}"
    }
    val accent = if (error != null) DangerRed else if (offline) TextSecondary else AccentBlue

    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        color = if (offline) SurfaceVariant else AccentBlueSoft,
        border = androidx.compose.foundation.BorderStroke(1.dp, BorderSubtle)
    ) {
        Column {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(PureWhite),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when {
                            offline -> Icons.Rounded.CloudOff
                            syncing || pending -> Icons.Rounded.Sync
                            else -> Icons.Rounded.Cloud
                        },
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (syncing) {
                    CircularProgressIndicator(
                        Modifier.size(24.dp),
                        color = AccentBlue,
                        strokeWidth = 2.dp
                    )
                } else {
                    TextButton(onClick = onSync) {
                        Text(if (offline) "Retry" else "Sync now")
                    }
                }
            }
            if (syncing) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 10.dp),
                    color = AccentBlue,
                    trackColor = PureWhite
                )
            }
        }
    }
}

private fun sectionIcon(section: DriveSection): ImageVector = when (section) {
    DriveSection.MY_DRIVE -> Icons.Rounded.Folder
    DriveSection.PHOTOS -> Icons.Rounded.Photo
    DriveSection.VIDEOS -> Icons.Rounded.Videocam
    DriveSection.APK -> Icons.Rounded.Android
    DriveSection.ZIP -> Icons.Rounded.FolderZip
    DriveSection.RECENT -> Icons.Rounded.History
    DriveSection.STARRED -> Icons.Rounded.Star
    DriveSection.SHARED -> Icons.Rounded.People
    DriveSection.TRASH -> Icons.Rounded.Delete
}

@Composable
private fun SignInHero(isSigningIn: Boolean, onSignIn: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier.size(96.dp).clip(CircleShape).background(AccentBlueSoft).staggeredAppear(0),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Cloud, null, tint = AccentBlue, modifier = Modifier.size(48.dp)) }

        Spacer(Modifier.height(24.dp))
        Text(
            "Your whole Drive, one tap away",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.staggeredAppear(1)
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Browse every folder, preview all your photos and videos, download or clean up files – without leaving CLOUD.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.staggeredAppear(2)
        )
        Spacer(Modifier.height(28.dp))

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .staggeredAppear(3)
                .bounceClick(onClick = { if (!isSigningIn) onSignIn() }),
            shape = RoundedCornerShape(28.dp),
            color = PureWhite,
            border = androidx.compose.foundation.BorderStroke(1.dp, BorderSubtle),
            shadowElevation = 3.dp
        ) {
            Row(
                Modifier.padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isSigningIn) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = AccentBlue, strokeWidth = 2.dp)
                } else {
                    Text("G", color = AccentBlue, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    if (isSigningIn) "Connecting…" else "Continue with Google",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "Google asks for your OK once. CLOUD never sees or stores your password.",
            style = MaterialTheme.typography.labelSmall,
            color = TextTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.staggeredAppear(4)
        )
    }
}

@Composable
private fun AccountMenu(
    accounts: List<DriveAccount>,
    active: DriveAccount?,
    viewModel: DrivesViewModel,
    onAddAccount: () -> Unit,
    onSignOut: (DriveAccount) -> Unit,
    onOpenTransfers: () -> Unit,
    onOpenAutoMove: () -> Unit,
    onOpenFreeUpSpace: () -> Unit,
    onOpenUnifiedSearch: () -> Unit,
    onOpenPowerTools: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(20.dp)).clickable { menuOpen = true }.padding(start = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (active != null) Avatar(active, 34)
            Icon(Icons.Rounded.ExpandMore, null, tint = TextSecondary)
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            accounts.forEach { account ->
                DropdownMenuItem(
                    text = { Text(account.email) },
                    leadingIcon = { Avatar(account, 28) },
                    trailingIcon = { if (account.id == active?.id) Icon(Icons.Rounded.Check, null, tint = AccentBlue) },
                    onClick = { menuOpen = false; viewModel.switchAccount(account.email) }
                )
            }
            DropdownMenuItem(
                text = { Text("Add another account") },
                leadingIcon = { Icon(Icons.Rounded.Add, null) },
                onClick = { menuOpen = false; onAddAccount() }
            )
            DropdownMenuItem(
                text = { Text("Transfer Center") },
                leadingIcon = { Icon(Icons.Rounded.SwapVert, null) },
                onClick = { menuOpen = false; onOpenTransfers() }
            )
            DropdownMenuItem(
                text = { Text("Auto-Move Rules") },
                leadingIcon = { Icon(Icons.Rounded.CloudUpload, null) },
                onClick = { menuOpen = false; onOpenAutoMove() }
            )
            DropdownMenuItem(
                text = { Text("Free Up Space") },
                leadingIcon = { Icon(Icons.Rounded.CleaningServices, null) },
                onClick = { menuOpen = false; onOpenFreeUpSpace() }
            )
            DropdownMenuItem(
                text = { Text("Power Tools & Snap") },
                leadingIcon = { Icon(Icons.Rounded.Build, null) },
                onClick = { menuOpen = false; onOpenPowerTools() }
            )
            DropdownMenuItem(
                text = { Text("Search Phone & Drives") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                onClick = { menuOpen = false; onOpenUnifiedSearch() }
            )
            if (active != null) {
                val shortName = active.email.substringBefore("@")
                DropdownMenuItem(
                    text = { Text("Disconnect $shortName", color = DangerRed) },
                    leadingIcon = { Icon(Icons.Rounded.Logout, null, tint = DangerRed) },
                    onClick = { menuOpen = false; onSignOut(active) }
                )
            }
        }
    }
}

@Composable
private fun Avatar(account: DriveAccount, size: Int) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(AccentBlue),
        contentAlignment = Alignment.Center
    ) {
        Text(
            (account.displayName.firstOrNull() ?: account.email.firstOrNull() ?: 'G').uppercase(),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelLarge
        )
        if (account.photoUrl != null) {
            AsyncImage(
                model = ImageRequest.Builder(androidx.compose.ui.platform.LocalContext.current)
                    .data(account.photoUrl)
                    .size(160)
                    .crossfade(true)
                    .build(),
                contentDescription = account.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun AccountCard(account: DriveAccount) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).staggeredAppear(0)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(account, 44)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(account.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(account.email, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
        Spacer(Modifier.height(12.dp))
        StorageUsageBar(
            usedBytes = account.usedStorageBytes,
            totalBytes = account.totalStorageBytes,
            label = "Drive storage"
        )
    }
}

@Composable
private fun ReconnectBanner(message: String, busy: Boolean, onReconnect: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(14.dp),
        color = WarningOrangeSoft
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Reconnect needed", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                Text(message, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onReconnect,
                enabled = !busy,
                colors = glarryPrimaryButtonColors(),
                shape = RoundedCornerShape(10.dp)
            ) { Text(if (busy) "…" else "Reconnect") }
        }
    }
}

@Composable
private fun Breadcrumbs(title: String?, path: List<Pair<String, String>>, onJump: (Int) -> Unit) {
    if (title != null) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        )
    } else {
        val listState = rememberLazyListState()
        LaunchedEffect(path.size) {
            if (path.isNotEmpty()) {
                listState.animateScrollToItem(path.lastIndex)
            }
        }
        LazyRow(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(path.size) { index ->
                val (_, name) = path[index]
                val last = index == path.lastIndex
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (last) AccentBlueSoft else Color.Transparent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !last) { onJump(index) }
                    ) {
                        Text(
                            name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (last) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (last) AccentBlue else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = 160.dp)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    if (!last) {
                        Icon(
                            Icons.Rounded.ChevronRight,
                            null,
                            tint = TextTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashBanner(showEmpty: Boolean = false, onEmpty: () -> Unit = {}) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = SurfaceVariant
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.DeleteForever, null, tint = TextSecondary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                "Items in Drive trash are deleted forever after 30 days.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                modifier = Modifier.weight(1f)
            )
            if (showEmpty) {
                TextButton(onClick = onEmpty) {
                    Text("Empty", color = DangerRed)
                }
            }
        }
    }
}

@Composable
private fun EmptyDriveMessage(error: String?, trash: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            if (trash) Icons.Rounded.Delete else Icons.Rounded.Cloud,
            null,
            tint = TextTertiary,
            modifier = Modifier.size(44.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text(
            error ?: if (trash) "Drive trash is empty" else "Nothing here yet",
            color = TextSecondary,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (value.isNotBlank()) onConfirm(value.trim()) },
                enabled = value.isNotBlank()
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun DriveFolderPicker(
    state: FolderPickerState,
    accounts: List<DriveAccount>,
    onSelectAccount: (String) -> Unit,
    onInto: (StorageItem) -> Unit,
    onJump: (Int) -> Unit,
    onClose: () -> Unit,
    onConfirm: () -> Unit
) {
    val sourceEmail = state.item.accountId.orEmpty()
    val isCrossAccount = sourceEmail.isNotBlank() &&
        !sourceEmail.equals(state.destinationEmail, ignoreCase = true)
    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Text(
                when {
                    state.items.size > 1 && state.copy -> "Copy ${state.items.size} items"
                    state.items.size > 1 -> "Move ${state.items.size} items"
                    state.copy -> "Copy to folder"
                    else -> "Move to folder"
                }
            )
        },
        text = {
            Column {
                if (accounts.size > 1) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(accounts.size) { index ->
                            val acc = accounts[index]
                            val selected = acc.email.equals(state.destinationEmail, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectAccount(acc.email) },
                                enabled = !state.isWorking,
                                colors = glarryFilterChipColors(),
                                border = glarryFilterChipBorder(selected),
                                label = {
                                    Text(
                                        acc.email.substringBefore('@'),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                    if (isCrossAccount) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (state.copy) "Server-side copy • 0 MB phone data"
                            else "Server-side move • 0 MB phone data • Original goes to Trash",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentBlue
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
                val pickerCrumbState = rememberLazyListState()
                LaunchedEffect(state.path.size) {
                    if (state.path.isNotEmpty()) pickerCrumbState.animateScrollToItem(state.path.lastIndex)
                }
                LazyRow(
                    state = pickerCrumbState,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(state.path.size) { index ->
                        val (_, name) = state.path[index]
                        val last = index == state.path.lastIndex
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                name,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (last) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (last) TextPrimary else AccentBlue,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .widthIn(max = 140.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = !last) { onJump(index) }
                                    .padding(horizontal = 4.dp, vertical = 6.dp)
                            )
                            if (!last) {
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    null,
                                    tint = TextTertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                when {
                    state.isLoading -> Box(
                        Modifier.fillMaxWidth().height(140.dp),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator(Modifier.size(24.dp), color = AccentBlue, strokeWidth = 2.dp) }

                    state.folders.isEmpty() -> Box(
                        Modifier.fillMaxWidth().height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            state.error ?: "No subfolders here",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }

                    else -> LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(state.folders, key = { it.id }) { folder ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onInto(folder) }
                                    .padding(horizontal = 4.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Folder, null, tint = AccentBlue, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    folder.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(Icons.Rounded.ChevronRight, null, tint = TextTertiary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (state.error != null && state.folders.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(state.error, style = MaterialTheme.typography.bodySmall, color = DangerRed)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !state.isLoading && !state.isWorking) {
                Text(
                    when {
                        state.isWorking -> "Working…"
                        isCrossAccount && state.copy -> "Copy to account"
                        isCrossAccount -> "Move to account"
                        state.copy -> "Copy here"
                        else -> "Move here"
                    }
                )
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

@Composable
private fun DriveMediaTile(
    item: StorageItem,
    token: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .padding(2.dp)
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AccentBlueSoft else SurfaceVariant)
            .then(
                if (selected) Modifier.border(2.dp, AccentBlue, RoundedCornerShape(8.dp))
                else Modifier
            )
            .bounceClick(onClick = onClick, onLongClick = onLongClick, pressedScale = 0.97f),
        contentAlignment = Alignment.Center
    ) {
        DriveThumbnail(
            item = item,
            token = token,
            sizePx = 300,
            modifier = Modifier.fillMaxSize()
        )
        if (item.category == FileCategory.VIDEOS) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(7.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = "Video",
                    tint = Color.White,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
        if (selectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (selected) AccentBlue else Color.Black.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(Icons.Rounded.Check, "Selected", tint = Color.White, modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

@Composable
private fun DriveRow(
    item: StorageItem,
    token: String?,
    onClick: () -> Unit,
    onMore: () -> Unit,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Row(
        modifier
            .fillMaxWidth()
            .background(if (selected) AccentBlueSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (selected) AccentBlue else Color.Transparent)
                    .border(2.dp, if (selected) AccentBlue else TextTertiary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (selected) Icon(Icons.Rounded.Check, "Selected", tint = Color.White, modifier = Modifier.size(14.dp))
            }
            Spacer(Modifier.width(10.dp))
        }
        if (!item.isDirectory) {
            DriveThumbnail(
                item = item,
                token = token,
                sizePx = 128,
                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(SurfaceVariant)
            )
        } else {
            FileCategoryIcon(category = item.category, isDirectory = true, modifier = Modifier.size(46.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (item.isDirectory) "Folder • ${Formatters.formatDate(item.modifiedAt)}"
                else "${Formatters.formatFileSize(item.size)} • ${Formatters.formatDate(item.modifiedAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        if (!selectionMode) {
            IconButton(onClick = onMore) { Icon(Icons.Rounded.MoreVert, "More", tint = TextSecondary) }
        }
    }
}

/**
 * Reliable Google Drive preview loader:
 * 1) Always shows the colored category icon underneath (no blank grey squares while loading/offline).
 * 2) Tries thumbnailLink with Bearer header -> retries thumbnailLink without Bearer (for signed lh3 URLs)
 *    -> falls back to direct Drive mediaUrl for images when an offline-cached thumbnailLink has expired.
 */
@Composable
private fun DriveThumbnail(
    item: StorageItem,
    token: String?,
    sizePx: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val fileId = remember(item.id) { item.id.removePrefix("drive_") }
    val isDriveImage = item.category == FileCategory.IMAGES
    var stage by remember(item.id, item.thumbnailUri, token) {
        mutableStateOf(
            when {
                item.thumbnailUri != null -> 0
                isDriveImage && token != null -> 2
                else -> 3
            }
        )
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        FileCategoryIcon(
            category = item.category,
            isDirectory = item.isDirectory,
            modifier = Modifier.fillMaxSize()
        )
        val url: String? = when (stage) {
            0, 1 -> item.thumbnailUri
            2 -> if (isDriveImage && token != null) com.glarry.filemanager.data.drive.GoogleDriveProvider.mediaUrl(fileId) else null
            else -> null
        }
        if (url != null) {
            val req = remember(url, stage, token, sizePx) {
                ImageRequest.Builder(context)
                    .data(url)
                    .size(sizePx)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .crossfade(true)
                    .apply {
                        if (stage != 1 && token != null) addHeader("Authorization", "Bearer $token")
                    }
                    .build()
            }
            AsyncImage(
                model = req,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = {
                    stage = when {
                        stage == 0 -> 1
                        stage == 1 && isDriveImage && token != null -> 2
                        else -> 3
                    }
                }
            )
        }
    }
}
