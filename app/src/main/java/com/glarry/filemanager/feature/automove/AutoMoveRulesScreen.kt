package com.glarry.filemanager.feature.automove

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.design.AccentBlue
import com.glarry.filemanager.core.design.BorderSubtle
import com.glarry.filemanager.core.design.DangerRed
import com.glarry.filemanager.core.design.PureWhite
import com.glarry.filemanager.core.design.SurfaceVariant
import com.glarry.filemanager.core.design.TextPrimary
import com.glarry.filemanager.core.design.TextSecondary
import com.glarry.filemanager.core.design.TextTertiary
import com.glarry.filemanager.core.design.glarryDangerButtonColors
import com.glarry.filemanager.core.design.glarryFilterChipBorder
import com.glarry.filemanager.core.design.glarryFilterChipColors
import com.glarry.filemanager.core.design.glarryPrimaryButtonColors
import com.glarry.filemanager.core.design.glarrySwitchColors
import com.glarry.filemanager.data.automove.AutoMoveCategory
import com.glarry.filemanager.data.automove.AutoMoveMatcher
import com.glarry.filemanager.data.automove.AutoMoveRule
import com.glarry.filemanager.data.drive.DriveAuth
import com.glarry.filemanager.domain.model.DriveAccount
import com.glarry.filemanager.domain.model.StorageItem
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun AutoMoveRulesScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val container = remember { (context.applicationContext as GlarryApp).container }
    val manager = container.autoMoveManager
    val rules by manager.store.rules.collectAsState()
    val accounts by container.repository.getDriveAccounts().collectAsState(initial = emptyList())
    val isRunning by manager.isRunningFlow().collectAsState(initial = false)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var editingRule by remember { mutableStateOf<AutoMoveRule?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteFor by remember { mutableStateOf<AutoMoveRule?>(null) }

    fun openNewRule(presetDownloads: Boolean = false) {
        if (accounts.isEmpty()) {
            scope.launch { snackbar.showSnackbar("Connect a Google Drive account first in the Drives tab") }
            return
        }
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
        editingRule = if (presetDownloads) {
            AutoMoveRule(
                name = "Chrome Downloads",
                sourcePaths = listOf(dl),
                categories = setOf(AutoMoveCategory.ALL.id),
                destinationEmail = accounts.first().email,
                destinationFolderId = "root",
                destinationFolderName = "My Drive",
                deleteAfterVerify = true,
                includeSubfolders = false
            )
        } else {
            AutoMoveRule(
                name = "",
                sourcePaths = emptyList(),
                categories = setOf(AutoMoveCategory.APK.id),
                destinationEmail = accounts.first().email,
                destinationFolderId = "root",
                destinationFolderName = "My Drive",
                deleteAfterVerify = true
            )
        }
        showEditor = true
    }

    Scaffold(
        topBar = {
            Surface(Modifier.fillMaxWidth(), color = PureWhite) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Auto-Move Rules", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "Upload → verify MD5 → free phone space",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    if (isRunning) {
                        CircularProgressIndicator(Modifier.size(20.dp).padding(end = 4.dp), color = AccentBlue, strokeWidth = 2.dp)
                    }
                    IconButton(onClick = { openNewRule(false) }) {
                        Icon(Icons.Rounded.Add, "Add rule", tint = AccentBlue)
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = PureWhite
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().background(PureWhite).padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Spacer(Modifier.height(4.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "How it works",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Pick one or more phone folders and file types (e.g. APK, MP3, or All files). CLOUD checks every 15 minutes in the background, skips incomplete downloads (.crdownload/.part), verifies MD5 + size on Drive, and then deletes the local copy to save phone storage.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        if (rules.none { it.name.equals("Chrome Downloads", ignoreCase = true) }) {
                            Spacer(Modifier.height(4.dp))
                            OutlinedButton(
                                onClick = { openNewRule(presetDownloads = true) },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.CloudUpload, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Quick add: Chrome Downloads → Drive")
                            }
                        }
                    }
                }
            }

            if (rules.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.CloudUpload, null, tint = TextTertiary, modifier = Modifier.size(48.dp))
                            Text("No rules yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Create a rule to automatically move APKs, MP3s, or Chrome downloads to Google Drive.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = { openNewRule(false) },
                                colors = glarryPrimaryButtonColors(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Create rule")
                            }
                        }
                    }
                }
            } else {
                items(rules, key = { it.id }) { rule ->
                    RuleCard(
                        rule = rule,
                        isRunning = isRunning,
                        onToggle = { manager.toggleRule(rule.id, it) },
                        onRunNow = {
                            manager.runNow(rule.id)
                            scope.launch { snackbar.showSnackbar("Running \"${rule.name}\" in background…") }
                        },
                        onEdit = { editingRule = rule; showEditor = true },
                        onDelete = { deleteFor = rule }
                    )
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showEditor && editingRule != null) {
        AutoMoveRuleEditorDialog(
            initial = editingRule!!,
            accounts = accounts,
            onDismiss = { showEditor = false; editingRule = null },
            onSave = { rule ->
                manager.saveRule(rule)
                showEditor = false
                editingRule = null
                scope.launch { snackbar.showSnackbar("Saved \"${rule.name}\"") }
            }
        )
    }

    deleteFor?.let { rule ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text("Delete rule?") },
            text = { Text("\"${rule.name}\" will be removed. Your files on phone and Google Drive are not affected.") },
            confirmButton = {
                Button(
                    onClick = { manager.deleteRule(rule.id); deleteFor = null },
                    colors = glarryDangerButtonColors()
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RuleCard(
    rule: AutoMoveRule,
    isRunning: Boolean,
    onToggle: (Boolean) -> Unit,
    onRunNow: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val folderLabels = rule.sourcePaths.joinToString(", ") { File(it).name.ifBlank { it } }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(rule.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (rule.deleteAfterVerify) "Move & free space" else "Copy only (keep local)",
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentBlue
                    )
                }
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = onToggle,
                    colors = glarrySwitchColors()
                )
            }
            Text("From: $folderLabels", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
            Text("Types: ${rule.fileTypesSummary()}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Text(
                "To: ${rule.destinationEmail} → ${rule.destinationFolderName}" +
                    if (rule.wifiOnly) " • Wi-Fi only" else "" +
                    if (rule.includeSubfolders) " • +subfolders" else "",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (rule.lastRunAt > 0L || rule.lastSummary != null) {
                Text(
                    buildString {
                        if (rule.lastSummary != null) append(rule.lastSummary)
                        if (rule.lastRunAt > 0L) {
                            if (isNotEmpty()) append(" • ")
                            append(Formatters.formatDate(rule.lastRunAt))
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onRunNow, enabled = !isRunning) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Run now")
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, "Edit", tint = TextSecondary, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, "Delete", tint = DangerRed, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoMoveRuleEditorDialog(
    initial: AutoMoveRule,
    accounts: List<DriveAccount>,
    onDismiss: () -> Unit,
    onSave: (AutoMoveRule) -> Unit
) {
    val context = LocalContext.current
    val container = remember { (context.applicationContext as GlarryApp).container }
    val provider = container.repository.driveProvider

    var name by remember { mutableStateOf(initial.name) }
    var selectedPaths by remember { mutableStateOf(initial.sourcePaths) }
    var selectedCats by remember { mutableStateOf(initial.categories) }
    var customExtText by remember { mutableStateOf(initial.customExtensions.joinToString(", ")) }
    var destEmail by remember { mutableStateOf(initial.destinationEmail.ifBlank { accounts.firstOrNull()?.email.orEmpty() }) }
    var destFolderId by remember { mutableStateOf(initial.destinationFolderId) }
    var destFolderName by remember { mutableStateOf(initial.destinationFolderName) }
    var deleteAfterVerify by remember { mutableStateOf(initial.deleteAfterVerify) }
    var includeSubfolders by remember { mutableStateOf(initial.includeSubfolders) }
    var wifiOnly by remember { mutableStateOf(initial.wifiOnly) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showDestPicker by remember { mutableStateOf(false) }

    val quickFolders = remember {
        listOf(
            "Downloads" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath,
            "Documents" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).absolutePath,
            "Music" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC).absolutePath,
            "Movies" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES).absolutePath,
            "Pictures" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).absolutePath,
            "DCIM" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM).absolutePath
        ).filter { File(it.second).isDirectory }
    }

    val treeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val resolved = resolveTreeUriToPath(context, uri)
            if (resolved != null && File(resolved).isDirectory) {
                if (resolved !in selectedPaths) selectedPaths = selectedPaths + resolved
                errorMsg = null
            } else {
                errorMsg = "Could not resolve that folder path. Try a folder in internal storage or SD card."
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.name.isBlank() && initial.sourcePaths.isEmpty()) "New Auto-Move Rule" else "Edit Rule") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Rule name") },
                    placeholder = { Text("e.g. APKs & MP3s to Drive") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Source folders on phone", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    quickFolders.forEach { (label, path) ->
                        val active = path in selectedPaths
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedPaths = if (active) selectedPaths - path else selectedPaths + path
                            },
                            colors = glarryFilterChipColors(),
                            border = glarryFilterChipBorder(active),
                            label = { Text(label) }
                        )
                    }
                    OutlinedButton(
                        onClick = { treeLauncher.launch(null) },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pick folder")
                    }
                }
                val customPicked = selectedPaths.filter { p -> quickFolders.none { it.second == p } }
                if (customPicked.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        customPicked.forEach { path ->
                            InputChip(
                                selected = true,
                                onClick = { selectedPaths = selectedPaths - path },
                                label = { Text(File(path).name.ifBlank { path }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                trailingIcon = { Icon(Icons.Rounded.Close, "Remove", modifier = Modifier.size(14.dp)) }
                            )
                        }
                    }
                }

                Text("File types to move", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AutoMoveCategory.entries.forEach { cat ->
                        val active = cat.id in selectedCats
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedCats = if (cat == AutoMoveCategory.ALL) {
                                    if (active) emptySet() else setOf(AutoMoveCategory.ALL.id)
                                } else {
                                    val withoutAll = selectedCats - AutoMoveCategory.ALL.id
                                    if (active) withoutAll - cat.id else withoutAll + cat.id
                                }
                            },
                            colors = glarryFilterChipColors(),
                            border = glarryFilterChipBorder(active),
                            label = { Text(cat.label) }
                        )
                    }
                }
                if (AutoMoveCategory.ALL.id !in selectedCats) {
                    OutlinedTextField(
                        value = customExtText,
                        onValueChange = { customExtText = it },
                        label = { Text("Custom extensions (optional)") },
                        placeholder = { Text("e.g. apk, mp3, xapk") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text("Destination Google Drive", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                if (accounts.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(accounts, key = { it.email }) { acc ->
                            val selected = acc.email.equals(destEmail, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    if (!selected) {
                                        destEmail = acc.email
                                        destFolderId = "root"
                                        destFolderName = "My Drive"
                                    }
                                },
                                colors = glarryFilterChipColors(),
                                border = glarryFilterChipBorder(selected),
                                label = { Text(acc.email.substringBefore('@')) }
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = { showDestPicker = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Folder, null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "$destFolderName ($destEmail)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Rounded.ChevronRight, null, modifier = Modifier.size(18.dp))
                }

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Move & free phone space", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("Delete local file only after MD5 + size check", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                    Switch(checked = deleteAfterVerify, onCheckedChange = { deleteAfterVerify = it }, colors = glarrySwitchColors())
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Include subfolders", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                    Switch(checked = includeSubfolders, onCheckedChange = { includeSubfolders = it }, colors = glarrySwitchColors())
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Wi-Fi only", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                    Switch(checked = wifiOnly, onCheckedChange = { wifiOnly = it }, colors = glarrySwitchColors())
                }

                errorMsg?.let { Text(it, color = DangerRed, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val customExts = if (AutoMoveCategory.ALL.id in selectedCats) emptySet()
                    else AutoMoveMatcher.normalizeExtensions(customExtText)
                    when {
                        selectedPaths.isEmpty() -> errorMsg = "Select at least one source folder"
                        selectedCats.isEmpty() && customExts.isEmpty() -> errorMsg = "Select at least one file type or extension"
                        destEmail.isBlank() -> errorMsg = "Select a Google Drive account"
                        else -> onSave(
                            initial.copy(
                                name = name.trim().ifBlank { "Auto-Move (${selectedPaths.size} folder${if (selectedPaths.size == 1) "" else "s"})" },
                                sourcePaths = selectedPaths,
                                categories = selectedCats,
                                customExtensions = customExts,
                                destinationEmail = destEmail,
                                destinationFolderId = destFolderId,
                                destinationFolderName = destFolderName,
                                deleteAfterVerify = deleteAfterVerify,
                                includeSubfolders = includeSubfolders,
                                wifiOnly = wifiOnly
                            )
                        )
                    }
                },
                colors = glarryPrimaryButtonColors()
            ) { Text("Save rule") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (showDestPicker && destEmail.isNotBlank()) {
        DestinationDriveFolderDialog(
            email = destEmail,
            provider = provider,
            onDismiss = { showDestPicker = false },
            onSelect = { id, folderName ->
                destFolderId = id
                destFolderName = folderName
                showDestPicker = false
            }
        )
    }
}

@Composable
private fun DestinationDriveFolderDialog(
    email: String,
    provider: com.glarry.filemanager.data.drive.GoogleDriveProvider,
    onDismiss: () -> Unit,
    onSelect: (id: String, name: String) -> Unit
) {
    var path by remember { mutableStateOf(listOf("root" to "My Drive")) }
    var folders by remember { mutableStateOf<List<StorageItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(email, path.last().first) {
        isLoading = true
        error = null
        val res = provider.listFolder(email, path.last().first)
        folders = res.getOrNull()?.items?.filter { it.isDirectory }.orEmpty()
        error = res.exceptionOrNull()?.let { DriveAuth.friendlyMessage(it) }
        isLoading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose Drive folder") },
        text = {
            Column {
                val crumbState = rememberLazyListState()
                LaunchedEffect(path.size) { crumbState.animateScrollToItem(path.lastIndex) }
                LazyRow(state = crumbState, verticalAlignment = Alignment.CenterVertically) {
                    items(path.size) { idx ->
                        val (_, label) = path[idx]
                        val last = idx == path.lastIndex
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (last) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (last) TextPrimary else AccentBlue,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .widthIn(max = 140.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = !last) { path = path.take(idx + 1) }
                                    .padding(horizontal = 4.dp, vertical = 6.dp)
                            )
                            if (!last) Icon(Icons.Rounded.ChevronRight, null, tint = TextTertiary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                when {
                    isLoading -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp), color = AccentBlue, strokeWidth = 2.dp)
                    }
                    folders.isEmpty() -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        Text(error ?: "No subfolders here", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                    else -> LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(folders, key = { it.id }) { folder ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { path = path + (folder.id.removePrefix("drive_") to folder.name) }
                                    .padding(horizontal = 4.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Folder, null, tint = AccentBlue, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(12.dp))
                                Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Icon(Icons.Rounded.ChevronRight, null, tint = TextTertiary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelect(path.last().first, path.last().second) }) {
                Text("Select \"${path.last().second}\"")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun resolveTreeUriToPath(context: Context, uri: Uri): String? {
    return runCatching {
        val docId = DocumentsContract.getTreeDocumentId(uri)
        val split = docId.split(":", limit = 2)
        val volume = split[0]
        val rel = split.getOrNull(1).orEmpty().trimStart('/')
        if (volume.equals("primary", ignoreCase = true)) {
            val base = Environment.getExternalStorageDirectory().absolutePath
            if (rel.isEmpty()) base else "$base/$rel"
        } else {
            // Check mounted external volumes (e.g. SD card)
            val candidate = File("/storage/$volume", rel)
            if (candidate.isDirectory) {
                candidate.absolutePath
            } else {
                val matchedRoot = context.getExternalFilesDirs(null)
                    .filterNotNull()
                    .mapNotNull { it.absolutePath.substringBefore("/Android/").takeIf { r -> r.contains(volume, ignoreCase = true) } }
                    .firstOrNull()
                if (matchedRoot != null) {
                    if (rel.isEmpty()) matchedRoot else "$matchedRoot/$rel"
                } else null
            }
        }
    }.getOrNull()
}
