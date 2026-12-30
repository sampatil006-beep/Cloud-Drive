package com.glarry.filemanager.feature.tools

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.security.FastVault
import com.glarry.filemanager.data.screenshot.ScreenshotAutoDeleteManager
import com.glarry.filemanager.data.screenshot.ScreenshotMetadataStore
import com.glarry.filemanager.data.screenshot.ScreenshotTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Fallback Mark-style floating rounded screenshot action card (used when overlay permission is OFF
 * or when tapped directly from a notification). Mirrors all MarkOverlayManager actions.
 */
class ScreenshotPopupActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ScreenshotMetadataStore.ensureLoaded(this)
        val path = intent.getStringExtra(EXTRA_PATH)
        val initialFile = path?.let { File(it) }?.takeIf { it.isFile }
            ?: ScreenshotAutoDeleteManager.listRecentScreenshots(1).firstOrNull()

        if (initialFile == null) {
            Toast.makeText(this, "No screenshot found", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setContent {
            val scope = rememberCoroutineScope()
            var file by remember { mutableStateOf(initialFile) }
            var thumb by remember { mutableStateOf<Bitmap?>(null) }
            var isPinned by remember(file.absolutePath) {
                mutableStateOf(ScreenshotMetadataStore.isPinned(this@ScreenshotPopupActivity, file.absolutePath))
            }
            var inlineMode by remember { mutableStateOf<String?>(null) } // "timer", "collection", "note", "ocr", "qr", "pdf"
            var inlineText by remember { mutableStateOf("") }
            var noteDraft by remember { mutableStateOf(ScreenshotMetadataStore.getNote(this@ScreenshotPopupActivity, file.absolutePath)) }
            var savedPdf by remember { mutableStateOf<File?>(null) }
            val collections by ScreenshotMetadataStore.collections.collectAsState()

            LaunchedEffect(file.absolutePath) {
                thumb = withContext(Dispatchers.IO) {
                    runCatching {
                        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                        BitmapFactory.decodeFile(file.absolutePath, opts)
                    }.getOrNull()
                }
            }

            val mode by com.glarry.filemanager.core.design.ThemePreferences.mode.collectAsState()
            val sysDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            val isDarkTheme = when (mode) {
                com.glarry.filemanager.core.design.ThemeMode.MARK_DARK,
                com.glarry.filemanager.core.design.ThemeMode.DARK,
                com.glarry.filemanager.core.design.ThemeMode.AMOLED -> true
                com.glarry.filemanager.core.design.ThemeMode.SYSTEM -> sysDark
                else -> false
            }
            val cardBg = when {
                mode == com.glarry.filemanager.core.design.ThemeMode.MARK_DARK -> Color(0xFF231D1B)
                mode == com.glarry.filemanager.core.design.ThemeMode.AMOLED -> Color(0xFF0D0F12)
                isDarkTheme -> Color(0xFF1B1F26)
                mode == com.glarry.filemanager.core.design.ThemeMode.MARK_LIGHT -> Color(0xFFFAF4F2)
                else -> Color.White
            }
            val blushPill = when {
                mode == com.glarry.filemanager.core.design.ThemeMode.MARK_DARK -> Color(0xFF392F2B)
                mode == com.glarry.filemanager.core.design.ThemeMode.AMOLED -> Color(0xFF1C2128)
                isDarkTheme -> Color(0xFF272E3A)
                mode == com.glarry.filemanager.core.design.ThemeMode.MARK_LIGHT -> Color(0xFFF6E0DB)
                else -> Color(0xFFEAF1FF)
            }
            val bellPink = if (isDarkTheme) Color(0xFF472834) else Color(0xFFFAD7DE)
            val cocoaPrimary = when {
                mode == com.glarry.filemanager.core.design.ThemeMode.MARK_DARK -> Color(0xFFE3C3B9)
                isDarkTheme -> Color(0xFF3B82F6)
                mode == com.glarry.filemanager.core.design.ThemeMode.MARK_LIGHT -> Color(0xFF5A4540)
                else -> Color(0xFF2563EB)
            }
            val textDark = if (isDarkTheme) Color(0xFFF5ECE8) else Color(0xFF2C2220)
            val textMuted = if (isDarkTheme) Color(0xFFB8A69F) else Color(0xFF6E5D58)
            val softTile = if (isDarkTheme) Color(0xFF2F2724) else Color(0xFFF2EAE8)
            val circleBg = if (isDarkTheme) Color(0xFF342B28) else Color.White

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { finish() },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = cardBg,
                    shadowElevation = 18.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) { /* consume */ }
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Top Row: Preview (with Edit) + Mark title/bell + 2x2 pills
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(114.dp)
                                    .height(216.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(Color(0xFF2A2422))
                                    .clickable {
                                        FileActions.open(this@ScreenshotPopupActivity, file)
                                        finish()
                                    }
                            ) {
                                thumb?.let { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = file.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp)
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(cocoaPrimary.copy(alpha = 0.85f))
                                        .clickable {
                                            FileActions.editImage(this@ScreenshotPopupActivity, file)
                                            finish()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Edit, "Edit", tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Snap",
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = textDark,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(bellPink)
                                            .clickable { inlineMode = if (inlineMode == "timer") null else "timer" },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.NotificationAdd, "Custom timer", tint = Color(0xFF8A3A52), modifier = Modifier.size(18.dp))
                                    }
                                }
                                Text("Delete this screenshot after", fontSize = 13.sp, lineHeight = 17.sp, color = textMuted)
                                Spacer(Modifier.height(6.dp))
                                val slots by ScreenshotAutoDeleteManager.timerSlots.collectAsState()
                                val slot0 = slots.getOrNull(0) ?: com.glarry.filemanager.data.screenshot.TimerSlot(45, com.glarry.filemanager.data.screenshot.TimerUnit.MINUTES)
                                val slot1 = slots.getOrNull(1) ?: com.glarry.filemanager.data.screenshot.TimerSlot(2, com.glarry.filemanager.data.screenshot.TimerUnit.HOURS)
                                val slot2 = slots.getOrNull(2) ?: com.glarry.filemanager.data.screenshot.TimerSlot(3, com.glarry.filemanager.data.screenshot.TimerUnit.DAYS)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    MarkTimerPill(slot0.pillLabel(), blushPill, textDark, Modifier.weight(1f)) {
                                        ScreenshotAutoDeleteManager.scheduleDelete(this@ScreenshotPopupActivity, file, slot0.toMinutes())
                                        Toast.makeText(this@ScreenshotPopupActivity, "Will delete in ${slot0.fullLabel()}", Toast.LENGTH_SHORT).show()
                                        finish()
                                    }
                                    MarkTimerPill(slot1.pillLabel(), blushPill, textDark, Modifier.weight(1f)) {
                                        ScreenshotAutoDeleteManager.scheduleDelete(this@ScreenshotPopupActivity, file, slot1.toMinutes())
                                        Toast.makeText(this@ScreenshotPopupActivity, "Will delete in ${slot1.fullLabel()}", Toast.LENGTH_SHORT).show()
                                        finish()
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    MarkTimerPill(slot2.pillLabel(), blushPill, textDark, Modifier.weight(1f)) {
                                        ScreenshotAutoDeleteManager.scheduleDelete(this@ScreenshotPopupActivity, file, slot2.toMinutes())
                                        Toast.makeText(this@ScreenshotPopupActivity, "Will delete in ${slot2.fullLabel()}", Toast.LENGTH_SHORT).show()
                                        finish()
                                    }
                                    MarkTimerPill("Keep", cocoaPrimary, if (mode == com.glarry.filemanager.core.design.ThemeMode.MARK_DARK) Color(0xFF211A17) else Color.White, Modifier.weight(1f)) {
                                        ScreenshotAutoDeleteManager.keep(this@ScreenshotPopupActivity, file.absolutePath)
                                        Toast.makeText(this@ScreenshotPopupActivity, "Kept safely", Toast.LENGTH_SHORT).show()
                                        finish()
                                    }
                                }
                            }
                        }

                        // Row 2: Share & delete + Share + Collection + Pin
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = circleBg,
                                modifier = Modifier
                                    .weight(1.55f)
                                    .clickable {
                                        ScreenshotAutoDeleteManager.scheduleDelete(this@ScreenshotPopupActivity, file, 60)
                                        FileActions.share(this@ScreenshotPopupActivity, listOf(file))
                                        Toast.makeText(this@ScreenshotPopupActivity, "Shared — deletes in 1 hour", Toast.LENGTH_SHORT).show()
                                        finish()
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.AutoDelete, null, tint = textDark, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text("Share & delete", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = textDark, maxLines = 1)
                                        Text("Deletes in 1 hour", fontSize = 11.sp, color = textMuted, maxLines = 1)
                                    }
                                }
                            }
                            MarkCircleAction(Icons.Rounded.Share, "Share", circleBg, textDark, Modifier.weight(0.72f)) {
                                FileActions.share(this@ScreenshotPopupActivity, listOf(file))
                                finish()
                            }
                            MarkCircleAction(Icons.Rounded.BookmarkAdd, "Collection", circleBg, textDark, Modifier.weight(0.85f)) {
                                inlineMode = if (inlineMode == "collection") null else "collection"
                            }
                            MarkCircleAction(
                                Icons.Rounded.PushPin,
                                if (isPinned) "Pinned" else "Pin",
                                if (isPinned) cocoaPrimary else circleBg,
                                if (isPinned) Color.White else textDark,
                                Modifier.weight(0.68f)
                            ) {
                                isPinned = ScreenshotMetadataStore.togglePin(this@ScreenshotPopupActivity, file.absolutePath)
                                Toast.makeText(this@ScreenshotPopupActivity, if (isPinned) "Pinned!" else "Unpinned", Toast.LENGTH_SHORT).show()
                            }
                        }

                        // Row 3: Copy text | Hide | Note | Scan QR | PDF
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            MarkCircleAction(Icons.Rounded.ContentCopy, "Copy text", circleBg, textDark, Modifier.weight(1f)) {
                                Toast.makeText(this@ScreenshotPopupActivity, "Reading text…", Toast.LENGTH_SHORT).show()
                                ScreenshotTools.extractTextOcr(file) { res ->
                                    res.onSuccess { text ->
                                        ScreenshotMetadataStore.setOcrText(this@ScreenshotPopupActivity, file.absolutePath, text)
                                        ScreenshotTools.copyToClipboard(this@ScreenshotPopupActivity, "Screenshot text", text)
                                        inlineText = text
                                        inlineMode = "ocr"
                                    }.onFailure { err ->
                                        Toast.makeText(this@ScreenshotPopupActivity, err.message ?: "OCR unavailable", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            MarkCircleAction(Icons.Rounded.Lock, "Hide", circleBg, textDark, Modifier.weight(1f)) {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { FastVault.moveToVault(this@ScreenshotPopupActivity, file) }
                                    Toast.makeText(this@ScreenshotPopupActivity, if (res.isSuccess) "Hidden in Vault!" else "Vault failed", Toast.LENGTH_SHORT).show()
                                    finish()
                                }
                            }
                            MarkCircleAction(Icons.Rounded.EditNote, "Note", circleBg, textDark, Modifier.weight(1f)) {
                                noteDraft = ScreenshotMetadataStore.getNote(this@ScreenshotPopupActivity, file.absolutePath)
                                inlineMode = if (inlineMode == "note") null else "note"
                            }
                            MarkCircleAction(Icons.Rounded.QrCodeScanner, "Scan QR", circleBg, textDark, Modifier.weight(1f)) {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { ScreenshotTools.scanQrCode(file) }
                                    res.onSuccess { decoded ->
                                        inlineText = decoded
                                        inlineMode = "qr"
                                    }.onFailure { err ->
                                        Toast.makeText(this@ScreenshotPopupActivity, err.message ?: "No QR found", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            MarkCircleAction(Icons.Rounded.PictureAsPdf, "PDF", circleBg, textDark, Modifier.weight(1f)) {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { ScreenshotTools.exportToPdf(this@ScreenshotPopupActivity, file) }
                                    res.onSuccess { pdf ->
                                        savedPdf = pdf
                                        inlineMode = "pdf"
                                    }.onFailure { err ->
                                        Toast.makeText(this@ScreenshotPopupActivity, "PDF error: ${err.message}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }

                        // Inline dynamic panel
                        if (inlineMode != null) {
                            Surface(color = softTile, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    when (inlineMode) {
                                        "timer" -> {
                                            Text("Custom auto-delete", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = textDark)
                                            Row(
                                                Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                listOf("15m" to 15, "1h" to 60, "6h" to 360, "1d" to 1440, "7d" to 10080).forEach { (lbl, mins) ->
                                                    AssistChip(onClick = {
                                                        ScreenshotAutoDeleteManager.scheduleDelete(this@ScreenshotPopupActivity, file, mins)
                                                        Toast.makeText(this@ScreenshotPopupActivity, "Deletes in $lbl", Toast.LENGTH_SHORT).show()
                                                        finish()
                                                    }, label = { Text(lbl) })
                                                }
                                                AssistChip(onClick = {
                                                    ScreenshotAutoDeleteManager.deleteNow(this@ScreenshotPopupActivity, file.absolutePath)
                                                    Toast.makeText(this@ScreenshotPopupActivity, "Deleted", Toast.LENGTH_SHORT).show()
                                                    finish()
                                                }, label = { Text("Delete now", color = Color(0xFFB9433D)) })
                                            }
                                        }
                                        "collection" -> {
                                            Text("Move to collection", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = textDark)
                                            Row(
                                                Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                collections.forEach { name ->
                                                    AssistChip(onClick = {
                                                        scope.launch {
                                                            val res = withContext(Dispatchers.IO) {
                                                                ScreenshotMetadataStore.moveToCollection(this@ScreenshotPopupActivity, file, name)
                                                            }
                                                            res.onSuccess { moved ->
                                                                file = moved
                                                                Toast.makeText(this@ScreenshotPopupActivity, "Saved to \"$name\"", Toast.LENGTH_SHORT).show()
                                                                inlineMode = null
                                                            }.onFailure { err ->
                                                                Toast.makeText(this@ScreenshotPopupActivity, err.message ?: "Failed", Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                    }, label = { Text(name) })
                                                }
                                            }
                                        }
                                        "note" -> {
                                            OutlinedTextField(
                                                value = noteDraft,
                                                onValueChange = { noteDraft = it },
                                                label = { Text("Note") },
                                                maxLines = 3,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                                TextButton(onClick = { inlineMode = null }) { Text("Cancel") }
                                                Button(onClick = {
                                                    ScreenshotMetadataStore.setNote(this@ScreenshotPopupActivity, file.absolutePath, noteDraft)
                                                    Toast.makeText(this@ScreenshotPopupActivity, "Note saved!", Toast.LENGTH_SHORT).show()
                                                    inlineMode = null
                                                }) { Text("Save") }
                                            }
                                        }
                                        "ocr", "qr" -> {
                                            Text(
                                                if (inlineMode == "ocr") "Text copied to clipboard" else "QR / Barcode found",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = cocoaPrimary
                                            )
                                            Text(inlineText, fontSize = 12.sp, color = textDark, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedButton(onClick = {
                                                    ScreenshotTools.copyToClipboard(this@ScreenshotPopupActivity, "Screenshot", inlineText)
                                                    Toast.makeText(this@ScreenshotPopupActivity, "Copied!", Toast.LENGTH_SHORT).show()
                                                }) { Text("Copy") }
                                                if (inlineMode == "qr" && (inlineText.startsWith("http", true) || inlineText.startsWith("upi://", true))) {
                                                    Button(onClick = {
                                                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(inlineText))) }
                                                        finish()
                                                    }) { Text("Open") }
                                                }
                                            }
                                        }
                                        "pdf" -> {
                                            val pdf = savedPdf
                                            Text("Saved PDF: ${pdf?.name.orEmpty()}", fontSize = 12.sp, color = textDark)
                                            if (pdf != null) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Button(onClick = { FileActions.open(this@ScreenshotPopupActivity, pdf); finish() }) { Text("Open PDF") }
                                                    OutlinedButton(onClick = { FileActions.share(this@ScreenshotPopupActivity, listOf(pdf)); finish() }) { Text("Share") }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_PATH = "screenshot_path"
    }
}

@Composable
private fun MarkTimerPill(
    label: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = bg,
        modifier = modifier.height(42.dp).clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
private fun MarkCircleAction(
    icon: ImageVector,
    label: String,
    bg: Color,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier.size(44.dp).clip(CircleShape).background(bg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        }
        Text(label, fontSize = 11.sp, color = Color(0xFF2C2220), textAlign = TextAlign.Center, maxLines = 1)
    }
}
