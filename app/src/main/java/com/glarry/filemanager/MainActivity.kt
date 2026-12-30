package com.glarry.filemanager

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.text.style.TextOverflow
import com.glarry.filemanager.core.security.AppLockPreferences
import com.glarry.filemanager.data.audio.AudioPlaybackController
import com.glarry.filemanager.feature.cleanup.FreeUpSpaceScreen
import com.glarry.filemanager.feature.search.UnifiedSearchScreen
import com.glarry.filemanager.feature.tools.PowerToolsScreen
import com.glarry.filemanager.feature.vault.EncryptedVaultScreen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.core.content.ContextCompat
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.design.AccentBlue
import com.glarry.filemanager.core.design.AccentBlueSoft
import com.glarry.filemanager.core.design.GlarryBottomBar
import com.glarry.filemanager.core.design.GlarryTheme
import com.glarry.filemanager.core.design.PureWhite
import com.glarry.filemanager.core.design.TextSecondary
import com.glarry.filemanager.core.navigation.NavRoute
import com.glarry.filemanager.core.permissions.PermissionHelper
import com.glarry.filemanager.core.preferences.AppPreferences
import com.glarry.filemanager.data.local.MediaTrashRequests
import com.glarry.filemanager.domain.model.FileCategory
import com.glarry.filemanager.domain.model.MediaEntry
import com.glarry.filemanager.domain.model.StorageItem
import com.glarry.filemanager.domain.model.StorageProviderType
import com.glarry.filemanager.domain.model.toMediaEntry
import com.glarry.filemanager.feature.apps.AppsScreen
import com.glarry.filemanager.feature.apps.AppsViewModel
import com.glarry.filemanager.feature.automove.AutoMoveRulesScreen
import com.glarry.filemanager.feature.category.AudioPlayerDialog
import com.glarry.filemanager.feature.category.CategoryScreen
import com.glarry.filemanager.feature.category.CategoryViewModel
import com.glarry.filemanager.feature.drives.DrivesScreen
import com.glarry.filemanager.feature.drives.DrivesViewModel
import com.glarry.filemanager.feature.files.FilesScreen
import com.glarry.filemanager.feature.files.FilesViewModel
import com.glarry.filemanager.feature.gallery.GalleryRequest
import com.glarry.filemanager.feature.gallery.GalleryScreen
import com.glarry.filemanager.feature.gallery.GalleryViewModel
import com.glarry.filemanager.feature.gallery.TAB_PHOTOS
import com.glarry.filemanager.feature.gallery.TAB_VIDEOS
import com.glarry.filemanager.feature.home.HomeScreen
import com.glarry.filemanager.feature.home.HomeViewModel
import com.glarry.filemanager.feature.onboarding.OnboardingScreen
import com.glarry.filemanager.feature.preview.CodeViewerScreen
import com.glarry.filemanager.feature.preview.MediaViewer
import com.glarry.filemanager.feature.projects.ProjectsScreen
import com.glarry.filemanager.feature.projects.ProjectsViewModel
import com.glarry.filemanager.feature.settings.SettingsScreen
import com.glarry.filemanager.feature.settings.SettingsViewModel
import com.glarry.filemanager.feature.splash.GlarrySplashScreen
import com.glarry.filemanager.feature.transfers.TransfersScreen
import com.glarry.filemanager.feature.transfers.TransfersViewModel
import com.glarry.filemanager.feature.trash.TrashScreen
import com.glarry.filemanager.feature.trash.TrashViewModel
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GlarryTheme {
                var showSplash by rememberSaveable { mutableStateOf(true) }
                Box(Modifier.fillMaxSize()) {
                    MainAppScreen()
                    if (showSplash) {
                        GlarrySplashScreen(onFinished = { showSplash = false })
                    }
                }
            }
        }
    }
}

private data class ViewerRequest(val items: List<MediaEntry>, val index: Int)
private data class AudioRequest(val tracks: List<StorageItem>, val initial: StorageItem)
private data class CodeRequest(val pathOrUri: String, val name: String?)

private const val OVERLAY_APPS = "apps"
private const val OVERLAY_CATEGORY = "category:"
private const val OVERLAY_TRANSFERS = "transfers"
private const val OVERLAY_TRASH = "trash"
private const val OVERLAY_AUTO_MOVE = "auto_move"
private const val OVERLAY_FREE_UP_SPACE = "free_up_space"
private const val OVERLAY_UNIFIED_SEARCH = "unified_search"
private const val OVERLAY_VAULT = "vault"
private const val OVERLAY_POWER_TOOLS = "power_tools"
private const val OVERLAY_SETTINGS = "settings"

@Composable
fun MainAppScreen() {
    val context = LocalContext.current

    var currentRoute by rememberSaveable { mutableStateOf(NavRoute.Home.route) }
    var overlay by rememberSaveable { mutableStateOf<String?>(null) }
    var lastOverlay by rememberSaveable { mutableStateOf<String?>(null) }
    var utilityOverlay by rememberSaveable { mutableStateOf<String?>(null) }
    var galleryRequest by remember { mutableStateOf(GalleryRequest()) }
    var viewer by remember { mutableStateOf<ViewerRequest?>(null) }
    var audioRequest by remember { mutableStateOf<AudioRequest?>(null) }
    var codeRequest by remember { mutableStateOf<CodeRequest?>(null) }

    // Attach Android 11+ MediaStore Trash/Delete consent launcher for the lifetime of this screen.
    val mediaTrashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        MediaTrashRequests.onResult(result.resultCode)
    }
    DisposableEffect(mediaTrashLauncher) {
        MediaTrashRequests.attach { pendingIntent ->
            try {
                mediaTrashLauncher.launch(IntentSenderRequest.Builder(pendingIntent).build())
            } catch (_: Exception) {
                MediaTrashRequests.onResult(android.app.Activity.RESULT_CANCELED)
            }
        }
        onDispose { MediaTrashRequests.detach() }
    }

    // Light ViewModels: nothing heavy happens until the screen is actually shown.
    val homeVm: HomeViewModel = viewModel()
    val galleryVm: GalleryViewModel = viewModel()
    val filesVm: FilesViewModel = viewModel()
    val drivesVm: DrivesViewModel = viewModel()
    val categoryVm: CategoryViewModel = viewModel()
    val appsVm: AppsViewModel = viewModel()
    val transfersVm: TransfersViewModel = viewModel()
    val trashVm: TrashViewModel = viewModel()

    val onboarded by AppPreferences.onboarded.collectAsState()
    val appLockEnabled by AppLockPreferences.enabled.collectAsState()
    var unlocked by rememberSaveable { mutableStateOf(!AppLockPreferences.enabled.value) }
    val activity = context as? android.app.Activity

    LaunchedEffect(appLockEnabled, unlocked) {
        if (appLockEnabled && !unlocked && activity != null) {
            AppLockPreferences.authenticate(
                activity = activity,
                onSuccess = { unlocked = true },
                onError = { /* User can retry from the Unlock button */ }
            )
        }
    }
    if (appLockEnabled && !unlocked) {
        Column(
            Modifier.fillMaxSize().background(PureWhite).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(Modifier.size(84.dp).clip(CircleShape).background(AccentBlueSoft), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Lock, null, tint = AccentBlue, modifier = Modifier.size(40.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text("CLOUD is locked", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Authenticate to access your files & Google Drive.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = {
                    activity?.let { act ->
                        AppLockPreferences.authenticate(act, onSuccess = { unlocked = true }, onError = {})
                    }
                },
                colors = com.glarry.filemanager.core.design.glarryPrimaryButtonColors()
            ) { Text("Unlock") }
        }
        return
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Transfers still work if this is declined; notifications are optional. */ }

    if (!onboarded) {
        OnboardingScreen(
            onGetStarted = { AppPreferences.completeOnboarding() },
            onConnectDrive = {
                AppPreferences.completeOnboarding()
                currentRoute = NavRoute.Drives.route
            }
        )
        return
    }

    // ---- Storage permission gate -------------------------------------------------------------
    var hasPermission by remember { mutableStateOf(PermissionHelper.hasStoragePermission(context)) }
    var skippedPermission by rememberSaveable { mutableStateOf(false) }
    val legacyPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermission = PermissionHelper.hasStoragePermission(context)
    }
    val mediaPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (PermissionHelper.hasMediaPermissions(context)) {
            galleryVm.loadLocal()
            homeVm.loadData()
        }
    }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        hasPermission = PermissionHelper.hasStoragePermission(context)
        if (hasPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !PermissionHelper.hasMediaPermissions(context)
        ) {
            mediaPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO
                )
            )
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val granted = PermissionHelper.hasStoragePermission(context)
        if (granted && !hasPermission) {
            // Permission was just granted: load everything that was empty before.
            homeVm.loadData()
            galleryVm.loadLocal()
            filesVm.loadDirectory(filesVm.uiState.value.currentDirectory)
        }
        hasPermission = granted
    }

    fun requestPermission() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                settingsLauncher.launch(PermissionHelper.requestManageStorageIntent(context))
            } else {
                legacyPermissionLauncher.launch(
                    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                )
            }
        } catch (_: Exception) {
            FileActions.toast(context, "Please grant storage access from system settings")
        }
    }

    // Background transfers are useful even when notifications are refused, so this is a calm,
    // one-time ask after the user has dealt with the storage prompt.
    LaunchedEffect(onboarded, hasPermission, skippedPermission) {
        if (onboarded && (hasPermission || skippedPermission) &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // ---- Navigation helpers ------------------------------------------------------------------
    fun openOverlay(key: String) { overlay = key; lastOverlay = key }
    fun openMedia(items: List<StorageItem>, index: Int) {
        if (items.isEmpty()) return
        viewer = ViewerRequest(items.map { it.toMediaEntry() }, index)
    }
    fun openGallery(tab: Int) {
        galleryRequest = GalleryRequest(tab, galleryRequest.nonce + 1)
        overlay = null
        currentRoute = NavRoute.Gallery.route
    }
    fun openPath(path: String) {
        if (path.startsWith("content://", ignoreCase = true)) {
            val uri = Uri.parse(path)
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: "*/*"
            if (mime.startsWith("audio/")) {
                val item = StorageItem(
                    id = "uri_${uri.hashCode()}",
                    provider = StorageProviderType.LOCAL,
                    name = uri.lastPathSegment?.substringAfterLast('/') ?: "Audio",
                    path = path,
                    uriString = path,
                    mimeType = mime,
                    extension = "",
                    size = 0L,
                    modifiedAt = System.currentTimeMillis(),
                    isDirectory = false,
                    category = FileCategory.AUDIO
                )
                audioRequest = AudioRequest(listOf(item), item)
            } else if (mime.startsWith("text/")) {
                codeRequest = CodeRequest(path, uri.lastPathSegment?.substringAfterLast('/'))
            } else {
                FileActions.openUri(context, uri, mime)
            }
            return
        }
        val file = File(path)
        if (!file.exists()) {
            FileActions.toast(context, "File no longer exists")
            return
        }
        val ext = file.extension.lowercase()
        when {
            ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif") ->
                viewer = ViewerRequest(listOf(MediaEntry(path, file.name, false, localPath = path, size = file.length(), modifiedAt = file.lastModified())), 0)
            ext in setOf("mp4", "mkv", "webm", "3gp", "mov", "avi") ->
                viewer = ViewerRequest(listOf(MediaEntry(path, file.name, true, localPath = path, size = file.length(), modifiedAt = file.lastModified())), 0)
            ext in StorageItem.AUDIO_EXTENSIONS -> {
                val item = StorageItem(
                    id = "local_${file.absolutePath.hashCode()}",
                    provider = StorageProviderType.LOCAL,
                    name = file.name,
                    path = file.absolutePath,
                    uriString = Uri.fromFile(file).toString(),
                    mimeType = FileActions.mimeOf(file),
                    extension = ext,
                    size = file.length(),
                    modifiedAt = file.lastModified(),
                    isDirectory = false,
                    category = FileCategory.AUDIO
                )
                audioRequest = AudioRequest(listOf(item), item)
            }
            ext in StorageItem.CODE_EXTENSIONS -> {
                codeRequest = CodeRequest(file.absolutePath, file.name)
            }
            else -> FileActions.open(context, file)
        }
    }

    BackHandler(enabled = utilityOverlay != null || overlay != null || currentRoute != NavRoute.Home.route) {
        when {
            utilityOverlay != null -> utilityOverlay = null
            overlay != null -> overlay = null
            else -> currentRoute = NavRoute.Home.route
        }
    }

    if (!hasPermission && !skippedPermission) {
        PermissionScreen(onAllow = { requestPermission() }, onSkip = { skippedPermission = true })
        return
    }

    val stateHolder = rememberSaveableStateHolder()

    val audioState by AudioPlaybackController.state.collectAsState()

    Scaffold(
        containerColor = PureWhite,
        bottomBar = {
            Column {
                if (audioState.active && audioRequest == null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val t = audioState.currentTrack
                                if (t != null) audioRequest = AudioRequest(audioState.tracks, t)
                            },
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 4.dp
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.MusicNote, null, tint = AccentBlue, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(audioState.title.ifBlank { "Audio" }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(audioState.artist.ifBlank { "Playing" }, style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { AudioPlaybackController.togglePlayPause() }) {
                                Icon(if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause")
                            }
                            IconButton(onClick = { AudioPlaybackController.stop(context) }) {
                                Icon(Icons.Rounded.Close, "Stop")
                            }
                        }
                    }
                }
                GlarryBottomBar(
                    currentRoute = currentRoute,
                    onNavigate = { route ->
                        overlay = null
                        utilityOverlay = null
                        currentRoute = route
                    }
                )
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().background(PureWhite).padding(padding)) {

            AnimatedContent(
                targetState = currentRoute,
                transitionSpec = {
                    fadeIn(tween(120)) togetherWith fadeOut(tween(80))
                },
                label = "tabs",
                modifier = Modifier.fillMaxSize()
            ) { route ->
                stateHolder.SaveableStateProvider(route) {
                    when (route) {
                        NavRoute.Home.route -> HomeScreen(
                            viewModel = homeVm,
                            onNavigateCategory = { cat ->
                                when (cat) {
                                    FileCategory.IMAGES -> openGallery(TAB_PHOTOS)
                                    FileCategory.VIDEOS -> openGallery(TAB_VIDEOS)
                                    FileCategory.CODE -> currentRoute = NavRoute.Projects.route
                                    FileCategory.APK -> openOverlay(OVERLAY_APPS)
                                    else -> openOverlay(OVERLAY_CATEGORY + cat.name)
                                }
                            },
                            onNavigateFiles = {
                                // "Browse" always starts at the top of internal storage.
                                filesVm.loadDirectory(filesVm.quickLinks.first().second)
                                currentRoute = NavRoute.Files.route
                            },
                            onNavigateStorageRoot = { dir ->
                                filesVm.loadDirectory(dir)
                                currentRoute = NavRoute.Files.route
                            },
                            onNavigateDrives = { currentRoute = NavRoute.Drives.route },
                            onNavigateProjects = { currentRoute = NavRoute.Projects.route },
                            onNavigateDownloads = {
                                val dl = FileActions.downloadsDir()
                                if (dl.isDirectory) filesVm.loadDirectory(dl)
                                currentRoute = NavRoute.Files.route
                            },
                            onOpenFile = { openPath(it) },
                            onOpenImages = { items, i -> openMedia(items, i) },
                            onOpenPowerTools = { utilityOverlay = OVERLAY_POWER_TOOLS },
                            onOpenUnifiedSearch = { utilityOverlay = OVERLAY_UNIFIED_SEARCH },
                            onOpenFreeUpSpace = { utilityOverlay = OVERLAY_FREE_UP_SPACE },
                            onOpenVault = { utilityOverlay = OVERLAY_VAULT },
                            onOpenTrash = { utilityOverlay = OVERLAY_TRASH },
                            onOpenAutoMove = { utilityOverlay = OVERLAY_AUTO_MOVE },
                            onOpenSettings = { utilityOverlay = OVERLAY_SETTINGS }
                        )

                        NavRoute.Gallery.route -> GalleryScreen(
                            viewModel = galleryVm,
                            request = galleryRequest,
                            onOpenMedia = { items, i -> openMedia(items, i) },
                            onOpenDrives = { currentRoute = NavRoute.Drives.route }
                        )

                        NavRoute.Files.route -> FilesScreen(
                            viewModel = filesVm,
                            onOpenFile = { openPath(it) },
                            onOpenMedia = { items, i -> openMedia(items, i) },
                            onOpenAudio = { tracks, initial -> audioRequest = AudioRequest(tracks, initial) },
                            onOpenCode = { path, name -> codeRequest = CodeRequest(path, name) },
                            onOpenTransfers = { utilityOverlay = OVERLAY_TRANSFERS },
                            onOpenTrash = { utilityOverlay = OVERLAY_TRASH }
                        )

                        NavRoute.Drives.route -> DrivesScreen(
                            viewModel = drivesVm,
                            onOpenMedia = { items, i -> openMedia(items, i) },
                            onOpenTransfers = { utilityOverlay = OVERLAY_TRANSFERS },
                            onOpenAutoMove = { utilityOverlay = OVERLAY_AUTO_MOVE },
                            onOpenFreeUpSpace = { utilityOverlay = OVERLAY_FREE_UP_SPACE },
                            onOpenUnifiedSearch = { utilityOverlay = OVERLAY_UNIFIED_SEARCH },
                            onOpenPowerTools = { utilityOverlay = OVERLAY_POWER_TOOLS },
                            onOpenAudio = { tracks, initial -> audioRequest = AudioRequest(tracks, initial) }
                        )

                        NavRoute.Projects.route -> {
                            val projectsVm: ProjectsViewModel = viewModel()
                            ProjectsScreen(
                                viewModel = projectsVm,
                                onOpenProjectFolder = { folder ->
                                    filesVm.loadDirectory(folder)
                                    currentRoute = NavRoute.Files.route
                                }
                            )
                        }

                        NavRoute.Settings.route -> {
                            val settingsVm: SettingsViewModel = viewModel()
                            SettingsScreen(
                                viewModel = settingsVm,
                                onOpenTransfers = { utilityOverlay = OVERLAY_TRANSFERS },
                                onOpenTrash = { utilityOverlay = OVERLAY_TRASH },
                                onOpenAutoMove = { utilityOverlay = OVERLAY_AUTO_MOVE },
                                onOpenFreeUpSpace = { utilityOverlay = OVERLAY_FREE_UP_SPACE },
                                onOpenUnifiedSearch = { utilityOverlay = OVERLAY_UNIFIED_SEARCH },
                                onOpenVault = { utilityOverlay = OVERLAY_VAULT },
                                onOpenPowerTools = { utilityOverlay = OVERLAY_POWER_TOOLS }
                            )
                        }
                    }
                }
            }

            // Category / Apps screens slide over the current tab.
            AnimatedVisibility(
                visible = overlay != null,
                enter = slideInHorizontally(tween(300)) { it / 5 } + fadeIn(tween(220)),
                exit = slideOutHorizontally(tween(220)) { it / 5 } + fadeOut(tween(160))
            ) {
                val key = overlay ?: lastOverlay
                Box(Modifier.fillMaxSize().background(PureWhite)) {
                    when {
                        key == OVERLAY_APPS -> AppsScreen(viewModel = appsVm, onBack = { overlay = null })
                        key != null && key.startsWith(OVERLAY_CATEGORY) -> {
                            val cat = runCatching {
                                FileCategory.valueOf(key.removePrefix(OVERLAY_CATEGORY))
                            }.getOrNull()
                            if (cat != null) {
                                CategoryScreen(category = cat, viewModel = categoryVm, onBack = { overlay = null })
                            }
                        }
                    }
                }
            }
            // Transfer Center / Trash slide over the current tab.
            AnimatedVisibility(
                visible = utilityOverlay != null,
                enter = slideInHorizontally(tween(300)) { it / 5 } + fadeIn(tween(220)),
                exit = slideOutHorizontally(tween(220)) { it / 5 } + fadeOut(tween(160))
            ) {
                Box(Modifier.fillMaxSize().background(PureWhite)) {
                    when (utilityOverlay) {
                        OVERLAY_TRANSFERS -> TransfersScreen(
                            viewModel = transfersVm,
                            onBack = { utilityOverlay = null }
                        )
                        OVERLAY_TRASH -> TrashScreen(
                            viewModel = trashVm,
                            onBack = { utilityOverlay = null }
                        )
                        OVERLAY_AUTO_MOVE -> AutoMoveRulesScreen(
                            onBack = { utilityOverlay = null }
                        )
                        OVERLAY_FREE_UP_SPACE -> FreeUpSpaceScreen(
                            onBack = { utilityOverlay = null }
                        )
                        OVERLAY_UNIFIED_SEARCH -> UnifiedSearchScreen(
                            onBack = { utilityOverlay = null },
                            onOpenLocalPath = { openPath(it) },
                            onOpenMedia = { items, i -> openMedia(items, i) },
                            onOpenAudio = { tracks, initial -> audioRequest = AudioRequest(tracks, initial) },
                            onOpenDriveFolder = { email, folderId, folderName ->
                                utilityOverlay = null
                                drivesVm.openFolderFromSearch(email, folderId, folderName)
                                currentRoute = NavRoute.Drives.route
                            }
                        )
                        OVERLAY_VAULT -> EncryptedVaultScreen(
                            onBack = { utilityOverlay = null }
                        )
                        OVERLAY_POWER_TOOLS -> PowerToolsScreen(
                            onBack = { utilityOverlay = null },
                            onOpenFolder = { dir ->
                                utilityOverlay = null
                                filesVm.loadDirectory(dir)
                                currentRoute = NavRoute.Files.route
                            }
                        )
                        OVERLAY_SETTINGS -> {
                            val settingsVm: SettingsViewModel = viewModel()
                            SettingsScreen(
                                viewModel = settingsVm,
                                onBack = { utilityOverlay = null },
                                onOpenTransfers = { utilityOverlay = OVERLAY_TRANSFERS },
                                onOpenTrash = { utilityOverlay = OVERLAY_TRASH },
                                onOpenAutoMove = { utilityOverlay = OVERLAY_AUTO_MOVE },
                                onOpenFreeUpSpace = { utilityOverlay = OVERLAY_FREE_UP_SPACE },
                                onOpenUnifiedSearch = { utilityOverlay = OVERLAY_UNIFIED_SEARCH },
                                onOpenVault = { utilityOverlay = OVERLAY_VAULT },
                                onOpenPowerTools = { utilityOverlay = OVERLAY_POWER_TOOLS }
                            )
                        }
                    }
                }
            }
        }
    }

    viewer?.let { request ->
        MediaViewer(
            items = request.items,
            startIndex = request.index,
            onClose = { viewer = null },
            onDeleted = { entry ->
                galleryVm.removeItems(setOf(entry.id))
                homeVm.loadData()
            }
        )
    }

    audioRequest?.let { req ->
        AudioPlayerDialog(
            tracks = req.tracks,
            initial = req.initial,
            onDismiss = { audioRequest = null }
        )
    }

    codeRequest?.let { req ->
        CodeViewerScreen(
            pathOrUri = req.pathOrUri,
            displayName = req.name,
            onClose = { codeRequest = null }
        )
    }
}

@Composable
private fun PermissionScreen(onAllow: () -> Unit, onSkip: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(PureWhite).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(AccentBlueSoft), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.FolderOpen, null, tint = AccentBlue, modifier = Modifier.size(48.dp))
        }
        Spacer(Modifier.height(24.dp))
        Text("Let CLOUD see your files", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(
            "To show and manage files on this device, CLOUD needs storage access. Local browsing stays on your device; if you choose to upload or share a file, it is sent to the Google Drive account or app you select.",
            style = MaterialTheme.typography.bodyMedium, color = TextSecondary, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onAllow,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = com.glarry.filemanager.core.design.glarryPrimaryButtonColors()
        ) { Text("Allow access", fontWeight = FontWeight.SemiBold) }
        TextButton(onClick = onSkip) { Text("Not now", color = TextSecondary) }
    }
}
