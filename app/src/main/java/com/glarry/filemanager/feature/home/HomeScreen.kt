package com.glarry.filemanager.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.design.*
import com.glarry.filemanager.domain.model.FileCategory
import com.glarry.filemanager.domain.model.StorageItem
import java.io.File

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigateCategory: (FileCategory) -> Unit,
    onNavigateFiles: () -> Unit,
    onNavigateStorageRoot: (File) -> Unit = { onNavigateFiles() },
    onNavigateDrives: () -> Unit,
    onNavigateProjects: () -> Unit,
    onNavigateDownloads: () -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenImages: (List<StorageItem>, Int) -> Unit,
    onOpenPowerTools: () -> Unit = {},
    onOpenUnifiedSearch: () -> Unit = onNavigateFiles,
    onOpenFreeUpSpace: () -> Unit = {},
    onOpenVault: () -> Unit = {},
    onOpenTrash: () -> Unit = {},
    onOpenAutoMove: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.loadData() }

    Scaffold(
        containerColor = PureWhite,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "CLOUD",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    letterSpacing = 0.5.sp,
                    modifier = Modifier.weight(1f)
                )
                // 3 crisp HarmonyOS-style soft elevated circular buttons
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TopCircleAction(Icons.Rounded.Search, "Search", onOpenUnifiedSearch)
                    TopCircleAction(Icons.Rounded.CleaningServices, "Free Up Space", onOpenFreeUpSpace)
                    TopCircleAction(Icons.Rounded.GridView, "Power Tools", onOpenPowerTools)
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PureWhite)
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Horizontal Category Quick-Tiles Strip
            val categories = remember {
                listOf(
                    Triple(Icons.Rounded.Image, "Images", Color(0xFF4CAF50)) to { onNavigateCategory(FileCategory.IMAGES) },
                    Triple(Icons.Rounded.Videocam, "Videos", Color(0xFFFF8F00)) to { onNavigateCategory(FileCategory.VIDEOS) },
                    Triple(Icons.Rounded.Description, "Docs", Color(0xFF2196F3)) to { onNavigateCategory(FileCategory.DOCUMENTS) },
                    Triple(Icons.Rounded.MusicNote, "Audio", Color(0xFFE91E63)) to { onNavigateCategory(FileCategory.AUDIO) },
                    Triple(Icons.Rounded.Android, "Apps", Color(0xFF009688)) to { onNavigateCategory(FileCategory.APK) },
                    Triple(Icons.Rounded.Archive, "Archives", Color(0xFFF57C00)) to { onNavigateCategory(FileCategory.ARCHIVES) },
                    Triple(Icons.Rounded.Code, "Code", Color(0xFF00ACC1)) to { onNavigateProjects() }
                )
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(categories) { idx, (meta, action) ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = SurfaceVariant,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .width(80.dp)
                            .staggeredAppear(idx, 30L)
                            .bounceClick(onClick = action)
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 13.dp, horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                imageVector = meta.first,
                                contentDescription = meta.second,
                                tint = meta.third,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = meta.second,
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // ---- Location Grouped Card ----
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SectionLabel("Location")
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = SurfaceVariant,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        val usedStr = Formatters.formatFileSize(state.usedStorageBytes)
                        val totalStr = Formatters.formatFileSize(state.totalStorageBytes)
                        GroupedRow(
                            icon = Icons.Rounded.Smartphone,
                            badgeColor = Color(0xFF1A6DFF),
                            title = "My phone",
                            trailing = if (state.totalStorageBytes > 0L) "Used $usedStr of $totalStr" else null,
                            onClick = onNavigateFiles
                        )
                        state.extraVolumes.forEach { vol ->
                            RowDivider()
                            GroupedRow(
                                icon = Icons.Rounded.Usb,
                                badgeColor = Color(0xFF009688),
                                title = vol.label,
                                trailing = "${Formatters.formatFileSize(vol.usedBytes)} / ${Formatters.formatFileSize(vol.totalBytes)}",
                                onClick = { onNavigateStorageRoot(vol.directory) }
                            )
                        }
                        RowDivider()
                        GroupedRow(
                            icon = Icons.Rounded.Cloud,
                            badgeColor = Color(0xFF2EA8DF),
                            title = "My Drive",
                            trailing = when (state.connectedDrives.size) {
                                0 -> "Connect"
                                1 -> "1 account"
                                else -> "${state.connectedDrives.size} accounts"
                            },
                            onClick = onNavigateDrives
                        )
                        RowDivider()
                        GroupedRow(
                            icon = Icons.Rounded.Lock,
                            badgeColor = Color(0xFFFF7A1A),
                            title = "Safe",
                            trailing = "Vault",
                            onClick = onOpenVault
                        )
                        RowDivider()
                        GroupedRow(
                            icon = Icons.Rounded.DeleteOutline,
                            badgeColor = Color(0xFF9E9FA4),
                            title = "Recently deleted",
                            trailing = "${state.trashCount} ${if (state.trashCount == 1) "item" else "items"}",
                            onClick = onOpenTrash
                        )
                    }
                }
            }

            // ---- Source Grouped Card ----
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SectionLabel("Source")
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = SurfaceVariant,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        GroupedRow(
                            icon = Icons.Rounded.ArrowDownward,
                            badgeColor = Color(0xFF2563EB),
                            title = "Downloads",
                            onClick = onNavigateDownloads
                        )
                        RowDivider()
                        GroupedRow(
                            icon = Icons.Rounded.AutoAwesome,
                            badgeColor = Color(0xFFE11D48),
                            title = "Snap & Power Tools",
                            onClick = onOpenPowerTools
                        )
                        RowDivider()
                        GroupedRow(
                            icon = Icons.Rounded.CloudUpload,
                            badgeColor = Color(0xFF16A34A),
                            title = "Auto-Move Rules",
                            onClick = onOpenAutoMove
                        )
                        RowDivider()
                        GroupedRow(
                            icon = Icons.Rounded.CleaningServices,
                            badgeColor = Color(0xFF7C3AED),
                            title = "Free Up Space",
                            onClick = onOpenFreeUpSpace
                        )
                        RowDivider()
                        GroupedRow(
                            icon = Icons.Rounded.Code,
                            badgeColor = Color(0xFF0891B2),
                            title = "Projects",
                            onClick = onNavigateProjects
                        )
                        RowDivider()
                        GroupedRow(
                            icon = Icons.Rounded.PhotoLibrary,
                            badgeColor = Color(0xFFDB2777),
                            title = "Gallery",
                            onClick = { onNavigateCategory(FileCategory.IMAGES) }
                        )
                    }
                }
            }

            // Compact Recent Photos strip at bottom
            if (state.quickImages.isNotEmpty()) {
                val homeContext = LocalContext.current
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.padding(horizontal = 16.dp)) { SectionLabel("Recent Photos") }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp)
                    ) {
                        itemsIndexed(state.quickImages, key = { _, img -> img.id }, contentType = { _, _ -> "img" }) { index, img ->
                            Surface(
                                onClick = { onOpenImages(state.quickImages, index) },
                                shape = RoundedCornerShape(14.dp),
                                color = SurfaceVariant,
                                modifier = Modifier.size(84.dp)
                            ) {
                                AsyncImage(
                                    model = remember(img.id, img.thumbnailUri) {
                                        ImageRequest.Builder(homeContext)
                                            .data(img.thumbnailUri ?: img.path)
                                            .size(220)
                                            .crossfade(false)
                                            .build()
                                    },
                                    contentDescription = img.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopCircleAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = SurfaceVariant,
        border = BorderStroke(1.dp, BorderSubtle),
        shadowElevation = 2.dp,
        modifier = Modifier.size(40.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = TextSecondary,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(horizontal = 6.dp)
    )
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 66.dp, end = 16.dp),
        thickness = 0.7.dp,
        color = BorderSubtle
    )
}

@Composable
private fun GroupedRow(
    icon: ImageVector,
    badgeColor: Color,
    title: String,
    trailing: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(badgeColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = TextPrimary,
            fontWeight = FontWeight.Normal,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = TextTertiary,
            modifier = Modifier.size(18.dp)
        )
    }
}
