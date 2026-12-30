package com.glarry.filemanager.feature.tools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.security.FastVault
import com.glarry.filemanager.data.screenshot.ScreenshotAutoDeleteManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Mark-style floating rounded screenshot action card.
 * Appears immediately over any app after taking a screenshot (when "Display over other apps" is enabled)
 * or when tapped from the heads-up notification / "Test Popup" button.
 */
class ScreenshotPopupActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra(EXTRA_PATH)
        val file = path?.let { File(it) }?.takeIf { it.isFile }
            ?: ScreenshotAutoDeleteManager.listRecentScreenshots(1).firstOrNull()

        if (file == null) {
            Toast.makeText(this, "No screenshot found", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setContent {
            val scope = rememberCoroutineScope()
            var thumb by remember { mutableStateOf<Bitmap?>(null) }

            LaunchedEffect(file.absolutePath) {
                thumb = withContext(Dispatchers.IO) {
                    runCatching {
                        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                        BitmapFactory.decodeFile(file.absolutePath, opts)
                    }.getOrNull()
                }
            }

            // Warm Mark-inspired premium palette (always serene & tactile)
            val cardBg = Color(0xFFFAF4F2)
            val blushPill = Color(0xFFF6E0DB)
            val cocoaPrimary = Color(0xFF5A4540)
            val textDark = Color(0xFF2C2220)
            val textMuted = Color(0xFF6E5D58)
            val iconCircleBg = Color(0xFFF1E8E5)
            val softTile = Color(0xFFF4ECEA)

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
                        .padding(horizontal = 18.dp)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) { /* consume card clicks */ }
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Top Row: Screenshot Preview + Mark Timer Controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(116.dp)
                                    .height(210.dp)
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
                                        .background(cocoaPrimary.copy(alpha = 0.78f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Edit, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "Mark",
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = textDark
                                )
                                Text(
                                    "Delete this screenshot after",
                                    fontSize = 13.sp,
                                    lineHeight = 17.sp,
                                    color = textMuted
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    MarkTimerPill("45m", blushPill, textDark, Modifier.weight(1f)) {
                                        ScreenshotAutoDeleteManager.scheduleDelete(this@ScreenshotPopupActivity, file, 45)
                                        Toast.makeText(this@ScreenshotPopupActivity, "Will delete in 45 min", Toast.LENGTH_SHORT).show()
                                        finish()
                                    }
                                    MarkTimerPill("2 hours", blushPill, textDark, Modifier.weight(1f)) {
                                        ScreenshotAutoDeleteManager.scheduleDelete(this@ScreenshotPopupActivity, file, 120)
                                        Toast.makeText(this@ScreenshotPopupActivity, "Will delete in 2 hours", Toast.LENGTH_SHORT).show()
                                        finish()
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    MarkTimerPill("3 days", blushPill, textDark, Modifier.weight(1f)) {
                                        ScreenshotAutoDeleteManager.scheduleDelete(this@ScreenshotPopupActivity, file, 4320)
                                        Toast.makeText(this@ScreenshotPopupActivity, "Will delete in 3 days", Toast.LENGTH_SHORT).show()
                                        finish()
                                    }
                                    MarkTimerPill("Keep", cocoaPrimary, Color.White, Modifier.weight(1f)) {
                                        ScreenshotAutoDeleteManager.keep(this@ScreenshotPopupActivity, file.absolutePath)
                                        Toast.makeText(this@ScreenshotPopupActivity, "Kept safely", Toast.LENGTH_SHORT).show()
                                        finish()
                                    }
                                }
                            }
                        }

                        // Middle Row: Share & delete (1 hour) + Quick actions
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = softTile,
                                modifier = Modifier
                                    .weight(1.4f)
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
                                    Icon(Icons.Rounded.AutoDelete, null, tint = textDark, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text("Share & delete", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = textDark)
                                        Text("Deletes in 1 hour", fontSize = 11.sp, color = textMuted)
                                    }
                                }
                            }
                            MarkCircleAction(Icons.Rounded.Share, "Share", iconCircleBg, textDark, Modifier.weight(0.6f)) {
                                FileActions.share(this@ScreenshotPopupActivity, listOf(file))
                                finish()
                            }
                            MarkCircleAction(Icons.Rounded.Lock, "Vault", iconCircleBg, textDark, Modifier.weight(0.6f)) {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { FastVault.moveToVault(this@ScreenshotPopupActivity, file) }
                                    Toast.makeText(
                                        this@ScreenshotPopupActivity,
                                        if (res.isSuccess) "Moved to Private Vault!" else "Vault failed",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    finish()
                                }
                            }
                        }

                        // Bottom quick strip
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            MarkCircleAction(Icons.Rounded.OpenInNew, "Open", iconCircleBg, textDark) {
                                FileActions.open(this@ScreenshotPopupActivity, file)
                                finish()
                            }
                            MarkCircleAction(Icons.Rounded.DeleteForever, "Delete now", Color(0xFFF8DFDD), Color(0xFFB9433D)) {
                                ScreenshotAutoDeleteManager.deleteNow(this@ScreenshotPopupActivity, file.absolutePath)
                                Toast.makeText(this@ScreenshotPopupActivity, "Screenshot deleted", Toast.LENGTH_SHORT).show()
                                finish()
                            }
                            MarkCircleAction(Icons.Rounded.Close, "Close", iconCircleBg, textDark) {
                                finish()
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
        Text(label, fontSize = 11.sp, color = tint, textAlign = TextAlign.Center, maxLines = 1)
    }
}
