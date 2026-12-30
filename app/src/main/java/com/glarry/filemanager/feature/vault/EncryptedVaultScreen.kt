package com.glarry.filemanager.feature.vault

import android.app.Activity
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glarry.filemanager.GlarryApp
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.design.AccentBlue
import com.glarry.filemanager.core.design.AccentBlueSoft
import com.glarry.filemanager.core.design.BorderSubtle
import com.glarry.filemanager.core.design.DangerRed
import com.glarry.filemanager.core.design.PureWhite
import com.glarry.filemanager.core.design.SurfaceVariant
import com.glarry.filemanager.core.design.TextSecondary
import com.glarry.filemanager.core.design.TextTertiary
import com.glarry.filemanager.core.design.glarryPrimaryButtonColors
import com.glarry.filemanager.core.design.glarrySwitchColors
import com.glarry.filemanager.core.security.AppLockPreferences
import com.glarry.filemanager.core.security.FastVault
import com.glarry.filemanager.core.security.FastVaultItem
import com.glarry.filemanager.core.security.VaultCrypto
import com.glarry.filemanager.data.backup.BackupRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@Composable
fun EncryptedVaultScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val container = remember { (context.applicationContext as GlarryApp).container }
    val provider = container.repository.driveProvider
    val accounts by container.repository.getDriveAccounts().collectAsState(initial = emptyList())
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var unlocked by remember { mutableStateOf(!AppLockPreferences.canAuthenticate(context)) }
    var fastItems by remember { mutableStateOf<List<FastVaultItem>>(emptyList()) }
    var isWorking by remember { mutableStateOf(false) }

    // Portable Drive Vault (.cldvault passphrase export)
    var pendingPortableUri by remember { mutableStateOf<Uri?>(null) }
    var pendingPortableName by remember { mutableStateOf("secret_file") }

    val exportDir = remember {
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "CLOUD/Vault").apply { mkdirs() }
    }

    fun refresh() {
        scope.launch {
            fastItems = withContext(Dispatchers.IO) { FastVault.listItems() }
        }
    }

    fun requestUnlock() {
        val act = activity ?: run { unlocked = true; return }
        AppLockPreferences.authenticate(
            activity = act,
            title = "Unlock Private Vault",
            subtitle = "Fingerprint, face, or screen lock required",
            onSuccess = { unlocked = true },
            onError = { /* Stay locked; user can tap Unlock */ }
        )
    }

    LaunchedEffect(Unit) {
        if (!unlocked) requestUnlock()
    }
    LaunchedEffect(unlocked) {
        if (unlocked) refresh()
    }

    val fastAddLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                isWorking = true
                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: "vault_${System.currentTimeMillis()}"
                val temp = File(context.cacheDir, "vault_in/$name").apply { parentFile?.mkdirs() }
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            temp.outputStream().use { out -> input.copyTo(out) }
                        } ?: error("Cannot read file")
                        FastVault.moveToVault(context, temp).getOrThrow()
                    }
                }
                temp.delete()
                isWorking = false
                if (res.isSuccess) {
                    refresh()
                    snackbar.showSnackbar("Instantly encrypted into Vault!")
                } else {
                    snackbar.showSnackbar("Failed: ${res.exceptionOrNull()?.message}")
                }
            }
        }
    }

    val portableLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pendingPortableName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: "file_${System.currentTimeMillis()}"
            pendingPortableUri = uri
        }
    }

    if (!unlocked) {
        Column(
            Modifier.fillMaxSize().background(PureWhite).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(Modifier.size(84.dp).clip(CircleShape).background(AccentBlueSoft), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Lock, null, tint = AccentBlue, modifier = Modifier.size(40.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text("Private Vault locked", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Use your fingerprint, face, or screen lock to access encrypted files.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = onBack) { Text("Back") }
                Button(onClick = { requestUnlock() }, colors = glarryPrimaryButtonColors()) {
                    Text("Unlock Vault")
                }
            }
        }
        return
    }

    Scaffold(
        topBar = {
            Surface(Modifier.fillMaxWidth(), color = PureWhite) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Column(Modifier.weight(1f)) {
                        Text("Private Vault", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("Hardware AES-256-GCM • Instant encryption", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                    if (isWorking) CircularProgressIndicator(Modifier.size(20.dp), color = AccentBlue, strokeWidth = 2.dp)
                    IconButton(onClick = { fastAddLauncher.launch(arrayOf("*/*")) }, enabled = !isWorking) {
                        Icon(Icons.Rounded.Add, "Add to Vault", tint = AccentBlue)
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
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Instant Hardware Vault", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Use \"Move to Vault\" on any file in the Files tab for zero-delay Android Keystore AES-256-GCM encryption inside hidden .cloud_vault (locked by fingerprint/PIN).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { fastAddLauncher.launch(arrayOf("*/*")) },
                            colors = glarryPrimaryButtonColors(),
                            shape = RoundedCornerShape(10.dp),
                            enabled = !isWorking
                        ) {
                            Icon(Icons.Rounded.Lock, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add file")
                        }
                        TextButton(onClick = { portableLauncher.launch(arrayOf("*/*")) }, enabled = !isWorking) {
                            Icon(Icons.Rounded.CloudUpload, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Encrypt for Drive")
                        }
                    }
                }
            }

            if (fastItems.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Vault is empty. Send any file from Files → Move to Vault.", color = TextSecondary, textAlign = TextAlign.Center)
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(fastItems, key = { it.blobFile.absolutePath }) { item ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                scope.launch {
                                    isWorking = true
                                    val tempOut = File(context.cacheDir, "vault_open/${item.originalName}")
                                    val res = withContext(Dispatchers.IO) { FastVault.decryptToFile(item, tempOut) }
                                    isWorking = false
                                    res.onSuccess { FileActions.open(context, it) }
                                        .onFailure { snackbar.showSnackbar("Open failed: ${it.message}") }
                                }
                            },
                            colors = CardDefaults.cardColors(containerColor = SurfaceVariant),
                            border = BorderStroke(1.dp, BorderSubtle),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.LockOpen, null, tint = AccentBlue, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(item.originalName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${Formatters.formatFileSize(item.originalSize)} • ${Formatters.formatDate(item.lockedAt)}", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        isWorking = true
                                        val res = withContext(Dispatchers.IO) { FastVault.restoreToDownloads(context, item) }
                                        isWorking = false
                                        refresh()
                                        res.onSuccess { snackbar.showSnackbar("Restored to Downloads/CLOUD/Restored") }
                                            .onFailure { snackbar.showSnackbar("Restore failed: ${it.message}") }
                                    }
                                }) {
                                    Icon(Icons.Rounded.Restore, "Restore", tint = AccentBlue)
                                }
                                IconButton(onClick = {
                                    item.blobFile.delete()
                                    refresh()
                                    scope.launch { snackbar.showSnackbar("Deleted from Vault") }
                                }) {
                                    Icon(Icons.Rounded.Delete, "Delete", tint = DangerRed)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingPortableUri?.let { uri ->
        var passphrase by remember { mutableStateOf("") }
        var uploadToDrive by remember { mutableStateOf(accounts.isNotEmpty()) }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { pendingPortableUri = null },
            title = { Text("Encrypt for Drive") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it; err = null },
                        label = { Text("Passphrase (portable across devices)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (accounts.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Upload to Google Drive", style = MaterialTheme.typography.bodyMedium)
                                Text(accounts.first().email, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            }
                            Switch(checked = uploadToDrive, onCheckedChange = { uploadToDrive = it }, colors = glarrySwitchColors())
                        }
                    }
                    err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (passphrase.length < 4) {
                            err = "Use at least 4 characters"
                            return@Button
                        }
                        val pw = passphrase
                        val upload = uploadToDrive
                        val fname = pendingPortableName
                        pendingPortableUri = null
                        scope.launch {
                            isWorking = true
                            val outFile = File(exportDir, "${fname}_${UUID.randomUUID().toString().take(6)}${VaultCrypto.VAULT_EXTENSION}")
                            val encRes = withContext(Dispatchers.IO) {
                                runCatching {
                                    context.contentResolver.openInputStream(uri)?.use { input ->
                                        outFile.outputStream().use { out -> VaultCrypto.encryptStream(input, out, pw, fname) }
                                    } ?: error("Cannot read file")
                                }
                            }
                            if (encRes.isFailure) {
                                outFile.delete(); isWorking = false
                                snackbar.showSnackbar("Encryption failed")
                                return@launch
                            }
                            if (upload && accounts.isNotEmpty()) {
                                val email = accounts.first().email
                                val upRes = withContext(Dispatchers.IO) {
                                    val folderId = provider.ensureBackupFolder(email, "root", "CLOUD Vault", "cloud_vault_root").getOrDefault("root")
                                    outFile.inputStream().use { input ->
                                        provider.uploadWithProgress(
                                            email, input, outFile.name, "application/octet-stream",
                                            folderId, BackupRules.operationId("vault", outFile.name), outFile.length(),
                                            onProgress = { _, _ -> }
                                        )
                                    }
                                }
                                isWorking = false
                                snackbar.showSnackbar(if (upRes.isSuccess) "Encrypted & uploaded to Drive Vault!" else "Saved locally; Drive upload failed")
                            } else {
                                isWorking = false
                                snackbar.showSnackbar("Saved to Downloads/CLOUD/Vault")
                            }
                        }
                    },
                    colors = glarryPrimaryButtonColors()
                ) { Text("Encrypt") }
            },
            dismissButton = { TextButton(onClick = { pendingPortableUri = null }) { Text("Cancel") } }
        )
    }
}
