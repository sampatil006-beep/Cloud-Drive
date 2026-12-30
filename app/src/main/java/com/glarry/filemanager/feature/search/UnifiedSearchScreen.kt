package com.glarry.filemanager.feature.search

import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.design.AccentBlue
import com.glarry.filemanager.core.design.BorderSubtle
import com.glarry.filemanager.core.design.PureWhite
import com.glarry.filemanager.core.design.SurfaceVariant
import com.glarry.filemanager.core.design.TextSecondary
import com.glarry.filemanager.core.design.TextTertiary
import com.glarry.filemanager.core.design.glarryFilterChipBorder
import com.glarry.filemanager.core.design.glarryFilterChipColors
import com.glarry.filemanager.data.automove.AutoMoveMatcher
import com.glarry.filemanager.data.local.db.AppDatabase
import com.glarry.filemanager.domain.model.FileCategory
import com.glarry.filemanager.domain.model.StorageItem
import com.glarry.filemanager.domain.model.StorageProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class SearchFilter(val label: String) {
    ALL("All"), PHONE("Phone"), DRIVES("All Drives"), PHOTOS("Photos"), VIDEOS("Videos"), AUDIO("Audio"), APK("APK")
}

@Composable
fun UnifiedSearchScreen(
    onBack: () -> Unit,
    onOpenLocalPath: (String) -> Unit,
    onOpenMedia: (List<StorageItem>, Int) -> Unit,
    onOpenAudio: (List<StorageItem>, StorageItem) -> Unit,
    onOpenDriveFolder: (accountEmail: String, folderId: String, folderName: String) -> Unit = { _, _, _ -> }
) {
    val context = LocalContext.current
    val container = remember { (context.applicationContext as GlarryApp).container }
    val indexDao = remember { AppDatabase.getInstance(context).driveIndexDao() }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(SearchFilter.ALL) }
    var results by remember { mutableStateOf<List<StorageItem>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            results = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        delay(280)
        isSearching = true
        val combined = withContext(Dispatchers.IO) {
            val driveItems = indexDao.searchAllAccounts(q, limit = 250).map { e ->
                StorageItem(
                    id = "drive_${e.fileId}",
                    provider = StorageProviderType.GOOGLE_DRIVE,
                    accountId = e.accountId,
                    parentId = e.parentId,
                    name = e.name,
                    path = "Google Drive/${e.name}",
                    uriString = "gdrive://${e.fileId}",
                    mimeType = e.mimeType,
                    extension = e.extension,
                    size = e.size,
                    modifiedAt = e.modifiedAt,
                    isDirectory = e.isFolder,
                    category = if (e.isFolder) FileCategory.ALL else StorageItem.resolveCategory(e.mimeType, e.extension, false),
                    thumbnailUri = e.thumbnailLink
                )
            }
            val localItems = mutableListOf<StorageItem>()
            val root = Environment.getExternalStorageDirectory()
            val qLower = q.lowercase()
            if (root.isDirectory) {
                root.walkTopDown()
                    .onEnter { sub -> sub == root || (!sub.name.startsWith('.') && !AutoMoveMatcher.isProtectedPath(sub)) }
                    .forEach { f ->
                        coroutineContext.ensureActive()
                        if (localItems.size >= 200) return@forEach
                        if (!f.name.startsWith('.') && f.name.lowercase().contains(qLower)) {
                            localItems.add(
                                StorageItem(
                                    id = "local_${f.absolutePath.hashCode()}",
                                    provider = StorageProviderType.LOCAL,
                                    name = f.name,
                                    path = f.absolutePath,
                                    uriString = android.net.Uri.fromFile(f).toString(),
                                    mimeType = if (f.isDirectory) "inode/directory" else FileActions.mimeOf(f),
                                    extension = f.extension.lowercase(),
                                    size = if (f.isFile) f.length() else 0L,
                                    modifiedAt = f.lastModified(),
                                    isDirectory = f.isDirectory,
                                    category = if (f.isDirectory) FileCategory.ALL else StorageItem.resolveCategory(FileActions.mimeOf(f), f.extension.lowercase(), false)
                                )
                            )
                        }
                    }
            }
            (driveItems + localItems).sortedByDescending { it.modifiedAt }
        }
        results = combined
        isSearching = false
    }

    val filtered = remember(results, filter) {
        when (filter) {
            SearchFilter.ALL -> results
            SearchFilter.PHONE -> results.filter { it.provider == StorageProviderType.LOCAL }
            SearchFilter.DRIVES -> results.filter { it.provider == StorageProviderType.GOOGLE_DRIVE }
            SearchFilter.PHOTOS -> results.filter { it.category == FileCategory.IMAGES }
            SearchFilter.VIDEOS -> results.filter { it.category == FileCategory.VIDEOS }
            SearchFilter.AUDIO -> results.filter { it.category == FileCategory.AUDIO }
            SearchFilter.APK -> results.filter { it.category == FileCategory.APK }
        }
    }

    fun openItem(item: StorageItem) {
        when {
            item.isDirectory && item.provider == StorageProviderType.GOOGLE_DRIVE && item.accountId != null -> {
                onOpenDriveFolder(item.accountId, item.id.removePrefix("drive_"), item.name)
            }
            item.provider == StorageProviderType.GOOGLE_DRIVE &&
                item.mimeType.startsWith("application/vnd.google-apps.") &&
                item.mimeType != "application/vnd.google-apps.folder" -> {
                // Google Docs / Sheets / Slides cannot use ?alt=media — open directly in Drive / browser.
                val fileId = item.id.removePrefix("drive_")
                val uri = android.net.Uri.parse("https://drive.google.com/open?id=$fileId")
                runCatching {
                    context.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.onFailure {
                    scope.launch { snackbar.showSnackbar("No app available to open Google Docs link") }
                }
            }
            item.category == FileCategory.IMAGES || item.category == FileCategory.VIDEOS -> {
                val media = filtered.filter { it.category == FileCategory.IMAGES || it.category == FileCategory.VIDEOS }
                val idx = media.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                onOpenMedia(media, idx)
            }
            item.category == FileCategory.AUDIO -> {
                val tracks = filtered.filter { it.category == FileCategory.AUDIO }
                onOpenAudio(tracks.ifEmpty { listOf(item) }, item)
            }
            item.provider == StorageProviderType.LOCAL -> onOpenLocalPath(item.path)
            item.accountId != null -> {
                scope.launch {
                    snackbar.showSnackbar("Downloading ${item.name}…")
                    val res = container.repository.driveProvider.download(item.accountId, item, context.cacheDir.resolve("drive_open"))
                    res.onSuccess { FileActions.open(context, it) }
                        .onFailure {
                            snackbar.showSnackbar(
                                com.glarry.filemanager.data.drive.DriveAuth.friendlyMessage(it)
                            )
                        }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            Surface(Modifier.fillMaxWidth(), color = PureWhite) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Search phone + all Google Drives…") },
                            leadingIcon = { Icon(Icons.Rounded.Search, null) },
                            trailingIcon = {
                                if (query.isNotEmpty()) {
                                    IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = AccentBlue, unfocusedBorderColor = BorderSubtle),
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                    }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(SearchFilter.entries) { f ->
                            FilterChip(
                                selected = filter == f,
                                onClick = { filter = f },
                                colors = glarryFilterChipColors(),
                                border = glarryFilterChipBorder(filter == f),
                                label = { Text(f.label) }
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
            when {
                query.trim().length < 2 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Search, null, tint = TextTertiary, modifier = Modifier.size(48.dp))
                        Text("Search everything at once", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Type at least 2 characters to search phone & all synced Drives.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
                isSearching -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AccentBlue)
                }
                filtered.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No results for \"$query\"", color = TextSecondary)
                }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(filtered, key = { "${it.provider}_${it.accountId}_${it.id}" }) { item ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { openItem(item) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(SurfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    when {
                                        item.isDirectory -> Icons.Rounded.Folder
                                        item.category == FileCategory.IMAGES -> Icons.Rounded.Image
                                        item.category == FileCategory.VIDEOS -> Icons.Rounded.VideoFile
                                        item.category == FileCategory.AUDIO -> Icons.Rounded.AudioFile
                                        item.category == FileCategory.APK -> Icons.Rounded.Android
                                        else -> Icons.AutoMirrored.Rounded.InsertDriveFile
                                    },
                                    null,
                                    tint = AccentBlue,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    buildString {
                                        if (!item.isDirectory && item.size > 0) append("${Formatters.formatFileSize(item.size)} • ")
                                        if (item.provider == StorageProviderType.GOOGLE_DRIVE) {
                                            append("Drive: ${item.accountId?.substringBefore('@') ?: "Cloud"}")
                                        } else {
                                            append("Phone")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                if (item.provider == StorageProviderType.GOOGLE_DRIVE) Icons.Rounded.Cloud else Icons.Rounded.PhoneAndroid,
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
}
