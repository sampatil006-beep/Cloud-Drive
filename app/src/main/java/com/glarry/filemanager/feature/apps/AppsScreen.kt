package com.glarry.filemanager.feature.apps

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.design.*
import com.glarry.filemanager.data.apps.ApkStatus
import com.glarry.filemanager.data.apps.AppEntry
import com.glarry.filemanager.data.apps.AppSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private object AppIconCache {
    private val cache = LruCache<String, Bitmap>(250)
    fun get(k: String): Bitmap? = cache.get(k)
    fun load(context: Context, e: AppEntry): Bitmap? {
        cache.get(e.key)?.let { return it }
        val pm = context.packageManager
        val bmp = try {
            val d = if (e.source == AppSource.APK_FILE) {
                val info = pm.getPackageArchiveInfo(e.apkPath ?: return null, 0)
                info?.applicationInfo?.also { it.sourceDir = e.apkPath; it.publicSourceDir = e.apkPath }?.loadIcon(pm)
            } else pm.getApplicationIcon(e.packageName)
            d?.toBitmap(112, 112)
        } catch (t: Throwable) { null }
        if (bmp != null) cache.put(e.key, bmp)
        return bmp
    }
}

@Composable
private fun AppIcon(entry: AppEntry, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(AppIconCache.get(entry.key)?.asImageBitmap(), entry.key) {
        if (value == null) value = withContext(Dispatchers.IO) { AppIconCache.load(context, entry) }?.asImageBitmap()
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(SurfaceVariant), contentAlignment = Alignment.Center) {
        val b = bitmap
        if (b != null) Image(b, entry.label, Modifier.fillMaxSize())
        else Icon(Icons.Rounded.Android, null, tint = ApkTeal)
    }
}

@Composable
fun AppsScreen(viewModel: AppsViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var searchOpen by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<AppEntry?>(null) }
    var deleteFor by remember { mutableStateOf<AppEntry?>(null) }

    LaunchedEffect(Unit) { viewModel.ensureLoaded() }
    // After returning from the system installer / uninstaller, refresh the lists.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (state.snapshot != null) viewModel.refresh() }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); viewModel.consumeMessage() } }
    BackHandler(enabled = searchOpen) { searchOpen = false; viewModel.setQuery("") }

    Scaffold(
        topBar = {
            Surface(Modifier.fillMaxWidth(), color = PureWhite) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                        Column(Modifier.weight(1f)) {
                            Text("Apps", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text("${state.visible.size} shown", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                        IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) viewModel.setQuery("") }) {
                            Icon(if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search, "Search")
                        }
                        Box {
                            IconButton(onClick = { sortMenu = true }) { Icon(Icons.Rounded.SwapVert, "Sort") }
                            DropdownMenu(sortMenu, { sortMenu = false }) {
                                AppsSort.values().forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text(s.label) },
                                        trailingIcon = { if (s == state.sort) Icon(Icons.Rounded.Check, null, tint = AccentBlue) },
                                        onClick = { viewModel.setSort(s); sortMenu = false }
                                    )
                                }
                            }
                        }
                    }
                    AnimatedVisibility(searchOpen) {
                        OutlinedTextField(
                            value = state.query, onValueChange = viewModel::setQuery, singleLine = true,
                            placeholder = { Text("Search apps") }, shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = AccentBlue, unfocusedBorderColor = BorderSubtle),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AppsTab.values().toList()) { t ->
                            FilterChip(
                                selected = state.tab == t, onClick = { viewModel.setTab(t) },
                                label = { Text("${t.label} · ${state.countFor(t)}") },
                                colors = glarryFilterChipColors(),
                                border = glarryFilterChipBorder(state.tab == t)
                            )
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = PureWhite
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).background(PureWhite)) {
            val list = state.visible
            when {
                state.isLoading -> SkeletonList()
                list.isEmpty() -> EmptyStateView(
                    icon = Icons.Rounded.Android,
                    title = when (state.tab) {
                        AppsTab.NOT_INSTALLED -> "No pending APKs"
                        AppsTab.APK_FILES -> "No APK files found"
                        else -> "No apps found"
                    },
                    message = when (state.tab) {
                        AppsTab.NOT_INSTALLED -> "Downloaded APKs that aren't installed yet will appear here."
                        AppsTab.APK_FILES -> "APK files stored on this device will appear here."
                        else -> "Try a different search."
                    },
                    actionLabel = "Rescan", onActionClick = { viewModel.refresh() }
                )
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(list, key = { it.key }, contentType = { "app" }) { app ->
                        AppRow(app, onClick = { actionsFor = app }, modifier = Modifier.animateItem())
                    }
                }
            }
        }
    }

    actionsFor?.let { app ->
        val actions = buildList {
            when (app.source) {
                AppSource.APK_FILE -> {
                    val label = when (app.apkStatus) {
                        ApkStatus.UPDATE_AVAILABLE -> "Update"
                        ApkStatus.INSTALLED, ApkStatus.OLDER_VERSION -> "Reinstall"
                        else -> "Install"
                    }
                    add(SheetAction(label, Icons.Rounded.InstallMobile) {
                        when {
                            app.apkPath != null -> FileActions.installApk(context, File(app.apkPath))
                            app.apkUri != null -> FileActions.installApkUri(context, android.net.Uri.parse(app.apkUri))
                        }
                    })
                    add(SheetAction("Share APK", Icons.Rounded.Share) {
                        when {
                            app.apkPath != null -> FileActions.share(context, listOf(File(app.apkPath)))
                            app.apkUri != null -> FileActions.shareUris(context, listOf(android.net.Uri.parse(app.apkUri)), listOf("application/vnd.android.package-archive"))
                        }
                    })
                    add(SheetAction("Delete APK file", Icons.Rounded.Delete, destructive = true) { deleteFor = app })
                }
                AppSource.INSTALLED -> {
                    add(SheetAction("Open", Icons.AutoMirrored.Rounded.OpenInNew) { FileActions.launchApp(context, app.packageName) })
                    add(SheetAction("App info", Icons.Rounded.Info) { FileActions.appInfo(context, app.packageName) })
                    add(SheetAction("Back up APK", Icons.Rounded.Save) { viewModel.backup(app) })
                    add(SheetAction("Share APK", Icons.Rounded.Share) { viewModel.shareInstalledApk(app) })
                    add(SheetAction("Uninstall", Icons.Rounded.Delete, destructive = true) { FileActions.uninstall(context, app.packageName) })
                }
                AppSource.SYSTEM -> {
                    add(SheetAction("Open", Icons.AutoMirrored.Rounded.OpenInNew) { FileActions.launchApp(context, app.packageName) })
                    add(SheetAction("App info", Icons.Rounded.Info) { FileActions.appInfo(context, app.packageName) })
                    add(SheetAction("Back up APK", Icons.Rounded.Save) { viewModel.backup(app) })
                    add(SheetAction("Share APK", Icons.Rounded.Share) { viewModel.shareInstalledApk(app) })
                }
            }
        }
        ItemActionsSheet(app.label, app.packageName.ifBlank { null }, actions) { actionsFor = null }
    }

    deleteFor?.let { app ->
        ConfirmDeleteDialog(1, app.label, localTrash = true, onDismiss = { deleteFor = null }, onConfirm = { viewModel.deleteApk(app); deleteFor = null })
    }
}

@Composable
private fun AppRow(app: AppEntry, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().bounceClick(onClick = onClick, pressedScale = 0.98f).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIcon(app, Modifier.size(48.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildString {
                if (app.versionName.isNotBlank()) append("v${app.versionName} • ")
                append(Formatters.formatFileSize(app.sizeBytes))
                if (app.source != AppSource.APK_FILE) append(" • ${Formatters.formatDate(app.updatedAt)}")
            }
            Text(sub, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        app.apkStatus?.let { s ->
            val (txt, bg, fg) = when (s) {
                ApkStatus.NOT_INSTALLED -> Triple("Not installed", WarningOrangeSoft, WarningOrange)
                ApkStatus.UPDATE_AVAILABLE -> Triple("Update", AccentBlueSoft, AccentBlue)
                ApkStatus.INSTALLED -> Triple("Installed", SuccessGreenSoft, SuccessGreen)
                ApkStatus.OLDER_VERSION -> Triple("Older", SurfaceVariant, TextSecondary)
            }
            Surface(shape = RoundedCornerShape(8.dp), color = bg) {
                Text(txt, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), color = fg, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
