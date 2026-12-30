package com.glarry.filemanager.feature.cleanup

import android.media.MediaScannerConnection
import android.os.Environment
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.design.AccentBlue
import com.glarry.filemanager.core.design.BorderSubtle
import com.glarry.filemanager.core.design.PureWhite
import com.glarry.filemanager.core.design.SuccessGreen
import com.glarry.filemanager.core.design.SurfaceVariant
import com.glarry.filemanager.core.design.TextSecondary
import com.glarry.filemanager.core.design.TextTertiary
import com.glarry.filemanager.core.design.glarryDangerButtonColors
import com.glarry.filemanager.core.design.glarryPrimaryButtonColors
import com.glarry.filemanager.data.automove.AutoMoveMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

private data class BackedUpCandidate(
    val file: File,
    val size: Long,
    val md5: String,
    val driveAccount: String
)

@Composable
fun FreeUpSpaceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val container = remember { (context.applicationContext as GlarryApp).container }
    val provider = container.repository.driveProvider
    val accounts by container.repository.getDriveAccounts().collectAsState(initial = emptyList())
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var isScanning by remember { mutableStateOf(false) }
    var isCleaning by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Tap Scan to find local files already verified on Google Drive.") }
    var matches by remember { mutableStateOf<List<BackedUpCandidate>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmDialog by remember { mutableStateOf(false) }

    fun scan() {
        if (accounts.isEmpty()) {
            statusText = "Connect a Google Drive account first in the Drives tab."
            return
        }
        scope.launch {
            isScanning = true
            matches = emptyList()
            selected = emptySet()
            statusText = "Loading Google Drive checksums…"
            val found = withContext(Dispatchers.IO) {
                // size -> list of (md5Lower, accountEmail)
                val remoteIndex = HashMap<Long, MutableList<Pair<String, String>>>()
                for (acc in accounts) {
                    val res = provider.listRemoteChecksums(acc.email)
                    val map = res.getOrNull() ?: continue
                    for ((sz, pairs) in map) {
                        val dest = remoteIndex.getOrPut(sz) { mutableListOf() }
                        for ((md5, _) in pairs) {
                            dest.add(md5 to acc.email)
                        }
                    }
                }
                if (remoteIndex.isEmpty()) return@withContext emptyList<BackedUpCandidate>()

                val root = Environment.getExternalStorageDirectory()
                val results = mutableListOf<BackedUpCandidate>()
                val candidateDirs = listOf(
                    File(root, "DCIM"),
                    File(root, "Pictures"),
                    File(root, "Movies"),
                    File(root, "Download"),
                    File(root, "Documents"),
                    File(root, "Music")
                ).filter { it.isDirectory }

                for (dir in candidateDirs) {
                    dir.walkTopDown()
                        .onEnter { sub -> sub == dir || (!sub.name.startsWith('.') && !AutoMoveMatcher.isProtectedPath(sub)) }
                        .forEach { f ->
                            coroutineContext.ensureActive()
                            if (!f.isFile || f.name.startsWith('.')) return@forEach
                            val sz = f.length()
                            if (sz <= 0L) return@forEach
                            val remoteList = remoteIndex[sz] ?: return@forEach
                            val md5 = runCatching { computeMd5(f) }.getOrNull() ?: return@forEach
                            val hit = remoteList.firstOrNull { it.first == md5 } ?: return@forEach
                            results.add(BackedUpCandidate(f, sz, md5, hit.second))
                        }
                }
                results.sortedByDescending { it.size }
            }
            matches = found
            selected = found.map { it.file.absolutePath }.toSet()
            isScanning = false
            val total = found.sumOf { it.size }
            statusText = if (found.isEmpty()) {
                "No duplicate already-backed-up local files found."
            } else {
                "Found ${found.size} verified file${if (found.size == 1) "" else "s"} (${Formatters.formatFileSize(total)}) safe to free up."
            }
        }
    }

    LaunchedEffect(accounts.size) {
        if (accounts.isNotEmpty() && matches.isEmpty() && !isScanning) scan()
    }

    fun cleanSelected() {
        val toDelete = matches.filter { it.file.absolutePath in selected }
        if (toDelete.isEmpty()) return
        scope.launch {
            isCleaning = true
            var deletedCount = 0
            var freedBytes = 0L
            val deletedPaths = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                for (c in toDelete) {
                    // Re-verify MD5 right before deleting so changed files are never lost.
                    if (c.file.isFile && c.file.length() == c.size &&
                        runCatching { computeMd5(c.file) }.getOrNull() == c.md5
                    ) {
                        if (c.file.delete()) {
                            deletedCount++
                            freedBytes += c.size
                            deletedPaths.add(c.file.absolutePath)
                        }
                    }
                }
            }
            if (deletedPaths.isNotEmpty()) {
                MediaScannerConnection.scanFile(context, deletedPaths.toTypedArray(), null, null)
            }
            val deletedSet = deletedPaths.toSet()
            matches = matches.filterNot { it.file.absolutePath in deletedSet }
            selected = selected - deletedSet
            isCleaning = false
            snackbar.showSnackbar("Freed ${Formatters.formatFileSize(freedBytes)} ($deletedCount files)")
        }
    }

    val selectedBytes = matches.filter { it.file.absolutePath in selected }.sumOf { it.size }

    Scaffold(
        topBar = {
            Surface(Modifier.fillMaxWidth(), color = PureWhite) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Column(Modifier.weight(1f)) {
                        Text("Free Up Space", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("MD5-verified local cleanup", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                    IconButton(onClick = { scan() }, enabled = !isScanning && !isCleaning) {
                        Icon(Icons.Rounded.Refresh, "Rescan")
                    }
                }
            }
        },
        bottomBar = {
            if (matches.isNotEmpty()) {
                Surface(Modifier.fillMaxWidth(), color = PureWhite, shadowElevation = 8.dp) {
                    Button(
                        onClick = { confirmDialog = true },
                        enabled = selected.isNotEmpty() && !isCleaning,
                        colors = glarryPrimaryButtonColors(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(16.dp).height(50.dp)
                    ) {
                        Icon(Icons.Rounded.CleaningServices, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isCleaning) "Cleaning…" else "Free up ${Formatters.formatFileSize(selectedBytes)} (${selected.size})",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = PureWhite
    ) { padding ->
        Column(Modifier.fillMaxSize().background(PureWhite).padding(padding).padding(horizontal = 16.dp)) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CloudDone, null, tint = SuccessGreen, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(statusText, style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.weight(1f))
                }
            }

            when {
                isScanning -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = AccentBlue)
                        Text("Comparing MD5 checksums with Drive…", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
                matches.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = SuccessGreen, modifier = Modifier.size(52.dp))
                        Text("All clean!", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("No backed-up duplicates waiting to be removed.", style = MaterialTheme.typography.bodySmall, color = TextSecondary, textAlign = TextAlign.Center)
                    }
                }
                else -> LazyColumn(
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(matches, key = { it.file.absolutePath }) { item ->
                        val checked = item.file.absolutePath in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = if (checked) selected - item.file.absolutePath
                                    else selected + item.file.absolutePath
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selected = if (it) selected + item.file.absolutePath
                                    else selected - item.file.absolutePath
                                }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(item.file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${Formatters.formatFileSize(item.size)} • Verified in ${item.driveAccount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDialog) {
        AlertDialog(
            onDismissRequest = { confirmDialog = false },
            title = { Text("Free up ${Formatters.formatFileSize(selectedBytes)}?") },
            text = { Text("${selected.size} local file(s) will be removed from this phone. Verified copies remain safe in Google Drive.") },
            confirmButton = {
                Button(
                    onClick = { confirmDialog = false; cleanSelected() },
                    colors = glarryDangerButtonColors()
                ) { Text("Delete local copies") }
            },
            dismissButton = { TextButton(onClick = { confirmDialog = false }) { Text("Cancel") } }
        )
    }
}

private fun computeMd5(file: File): String {
    val digest = MessageDigest.getInstance("MD5")
    val buf = ByteArray(32 * 1024)
    file.inputStream().use { input ->
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (n > 0) digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}
