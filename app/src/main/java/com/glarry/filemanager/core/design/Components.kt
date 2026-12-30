package com.glarry.filemanager.core.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButtonColors
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.CachePolicy
import com.glarry.filemanager.core.common.Formatters
import com.glarry.filemanager.core.common.PathFormatters
import com.glarry.filemanager.core.navigation.BottomNavItem
import com.glarry.filemanager.domain.model.FileCategory
import com.glarry.filemanager.domain.model.StorageItem

/**
 * Shared high-contrast control palettes so switches, radios, checkboxes, chips, and buttons
 * never blend into Light, Dark, AMOLED, or Material You card backgrounds.
 */
@Composable
fun glarrySwitchColors(): SwitchColors {
    val isDark = PureWhite.luminance() < 0.5f
    return SwitchDefaults.colors(
        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
        checkedTrackColor = AccentBlue,
        checkedBorderColor = AccentBlue,
        uncheckedThumbColor = if (isDark) Color(0xFFD1D5DB) else Color(0xFFFFFFFF),
        uncheckedTrackColor = if (isDark) Color(0xFF2B323D) else Color(0xFFCBD5E1),
        uncheckedBorderColor = if (isDark) Color(0xFF687385) else Color(0xFF94A3B8)
    )
}

@Composable
fun glarryRadioColors(): RadioButtonColors = RadioButtonDefaults.colors(
    selectedColor = AccentBlue,
    unselectedColor = TextSecondary
)

@Composable
fun glarryCheckboxColors(): CheckboxColors = CheckboxDefaults.colors(
    checkedColor = AccentBlue,
    checkmarkColor = MaterialTheme.colorScheme.onPrimary,
    uncheckedColor = TextSecondary
)

@Composable
fun glarryFilterChipColors(): SelectableChipColors = FilterChipDefaults.filterChipColors(
    containerColor = PureWhite,
    labelColor = TextPrimary,
    iconColor = TextSecondary,
    selectedContainerColor = AccentBlueSoft,
    selectedLabelColor = AccentBlue,
    selectedLeadingIconColor = AccentBlue
)

@Composable
fun glarryFilterChipBorder(selected: Boolean): BorderStroke = BorderStroke(
    width = 1.dp,
    color = if (selected) AccentBlue.copy(alpha = 0.5f) else BorderSubtle
)

@Composable
fun glarryPrimaryButtonColors(): ButtonColors = ButtonDefaults.buttonColors(
    containerColor = AccentBlue,
    contentColor = MaterialTheme.colorScheme.onPrimary,
    disabledContainerColor = SurfaceVariant,
    disabledContentColor = TextTertiary
)

@Composable
fun glarryDangerButtonColors(): ButtonColors = ButtonDefaults.buttonColors(
    containerColor = DangerRed,
    contentColor = MaterialTheme.colorScheme.onError,
    disabledContainerColor = SurfaceVariant,
    disabledContentColor = TextTertiary
)

/**
 * Floating translucent pill bottom navigation bar inspired by HarmonyOS / modern mobile OSes.
 * Fits all 6 tabs cleanly across narrow/standard/wide phones and every theme (Warm Sand, Espresso,
 * Light, Dark, AMOLED, and Material You).
 */
@Composable
fun GlarryBottomBar(
    currentRoute: String,
    onNavigate: (String) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val items = remember { BottomNavItem.values() }
    val selectedIndex = items.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Transparent)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp),
            shape = RoundedCornerShape(32.dp),
            color = SurfaceVariant.copy(alpha = 0.96f),
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val isCompact = maxWidth < 340.dp
                val isWide = maxWidth >= 460.dp
                val iconSize = when {
                    isCompact -> 23.dp
                    isWide -> 26.dp
                    else -> 25.dp
                }
                val pillWidth = when {
                    isCompact -> 56.dp
                    isWide -> 72.dp
                    else -> 64.dp
                }
                val pillHeight = when {
                    isCompact -> 30.dp
                    isWide -> 36.dp
                    else -> 34.dp
                }
                val labelSize = when {
                    isCompact -> 11.sp
                    isWide -> 12.5.sp
                    else -> 12.sp
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .padding(horizontal = if (isCompact) 6.dp else 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEachIndexed { index, item ->
                        val selected = index == selectedIndex
                        val tint by animateColorAsState(
                            targetValue = if (selected) AccentBlue else TextSecondary,
                            animationSpec = tween(160),
                            label = "navTint"
                        )
                        val pillColor by animateColorAsState(
                            targetValue = if (selected) AccentBlueSoft else Color.Transparent,
                            animationSpec = tween(160),
                            label = "navPill"
                        )
                        val interaction = remember { MutableInteractionSource() }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null
                                ) {
                                    if (!selected) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    onNavigate(item.route)
                                }
                                .padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(pillWidth)
                                    .height(pillHeight)
                                    .clip(RoundedCornerShape(pillHeight / 2))
                                    .background(pillColor),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.title,
                                    tint = tint,
                                    modifier = Modifier.size(iconSize)
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = item.title,
                                color = tint,
                                fontSize = labelSize,
                                lineHeight = 11.5.sp,
                                letterSpacing = if (isCompact) (-0.25).sp else 0.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FileCategoryIcon(
    category: FileCategory,
    isDirectory: Boolean,
    modifier: Modifier = Modifier
) {
    val icon: ImageVector
    val color: Color

    when {
        isDirectory -> {
            icon = Icons.Rounded.Folder
            color = FolderYellow
        }
        category == FileCategory.IMAGES -> {
            icon = Icons.Rounded.Image
            color = ImagePurple
        }
        category == FileCategory.VIDEOS -> {
            icon = Icons.Rounded.Movie
            color = VideoRed
        }
        category == FileCategory.AUDIO -> {
            icon = Icons.Rounded.AudioFile
            color = AudioGreen
        }
        category == FileCategory.DOCUMENTS -> {
            icon = Icons.Rounded.Description
            color = DocumentBlue
        }
        category == FileCategory.ARCHIVES -> {
            icon = Icons.Rounded.Archive
            color = ArchiveOrange
        }
        category == FileCategory.APK -> {
            icon = Icons.Rounded.Android
            color = ApkTeal
        }
        category == FileCategory.CODE -> {
            icon = Icons.Rounded.Code
            color = CodeCyan
        }
        else -> {
            icon = Icons.Rounded.InsertDriveFile
            color = TextSecondary
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(24.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRowItem(
    item: StorageItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onFavoriteToggle: (() -> Unit)? = null,
    onMoreOptions: (() -> Unit)? = null,
    showPath: Boolean = false,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = if (isSelected) AccentBlueSoft else PureWhite,
        animationSpec = tween(140),
        label = "rowBg"
    )
    val context = LocalContext.current
    val clickableModifier = if (onLongClick != null) {
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    } else {
        Modifier.combinedClickable(onClick = onClick)
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(clickableModifier),
        color = bg
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = null,
                    colors = glarryCheckboxColors(),
                    modifier = Modifier.padding(end = 10.dp)
                )
            }

            if (!item.isDirectory && (item.category == FileCategory.IMAGES || item.category == FileCategory.VIDEOS) && item.thumbnailUri != null) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceVariant)
                ) {
                    AsyncImage(
                        model = remember(item.id, item.thumbnailUri) {
                            ImageRequest.Builder(context)
                                .data(item.thumbnailUri)
                                .diskCachePolicy(if (item.accountId != null) CachePolicy.DISABLED else CachePolicy.ENABLED)
                                .size(128)
                                .crossfade(false)
                                .build()
                        },
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                FileCategoryIcon(
                    category = item.category,
                    isDirectory = item.isDirectory,
                    modifier = Modifier.size(44.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                val folderSummary by produceState<String?>(initialValue = null, key1 = item.id, key2 = item.modifiedAt) {
                    val dir = if (item.isDirectory) item.file else null
                    if (dir != null) {
                        value = withContext(Dispatchers.IO) {
                            runCatching {
                                val children = dir.listFiles().orEmpty().filter { !it.name.startsWith('.') }
                                val folders = children.count { it.isDirectory }
                                val files = children.count { it.isFile }
                                buildString {
                                    if (folders > 0) append("$folders folder${if (folders == 1) "" else "s"}")
                                    if (files > 0) {
                                        if (isNotEmpty()) append(", ")
                                        append("$files file${if (files == 1) "" else "s"}")
                                    }
                                    if (isEmpty()) append("Empty")
                                }
                            }.getOrNull()
                        }
                    } else {
                        value = null
                    }
                }
                val subtitle = if (item.isDirectory) {
                    val countPart = folderSummary ?: if (item.childCount > 0) "${item.childCount} items" else "Folder"
                    "$countPart • ${Formatters.formatDate(item.modifiedAt)}"
                } else if (showPath) {
                    val folder = PathFormatters.compactFolder(item.displayFolder, maxSegments = 2)
                    if (folder.isNotBlank()) "${Formatters.formatFileSize(item.size)} • $folder"
                    else "${Formatters.formatFileSize(item.size)} • ${Formatters.formatDate(item.modifiedAt)}"
                } else {
                    "${Formatters.formatFileSize(item.size)} • ${Formatters.formatDate(item.modifiedAt)}"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (onFavoriteToggle != null && !isSelectionMode) {
                IconButton(onClick = onFavoriteToggle) {
                    Icon(
                        imageVector = if (item.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (item.isFavorite) DangerRed else TextTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (onMoreOptions != null && !isSelectionMode) {
                IconButton(onClick = onMoreOptions) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "More",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileGridItem(
    item: StorageItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clickableModifier = if (onLongClick != null) {
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    } else {
        Modifier.combinedClickable(onClick = onClick)
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) AccentBlue else BorderSubtle,
                shape = RoundedCornerShape(12.dp)
            )
            .then(clickableModifier),
        color = if (isSelected) AccentBlueSoft else PureWhite
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (!item.isDirectory && (item.category == FileCategory.IMAGES || item.category == FileCategory.VIDEOS) && item.thumbnailUri != null) {
                    AsyncImage(
                        model = remember(item.id, item.thumbnailUri) {
                            ImageRequest.Builder(context)
                                .data(item.thumbnailUri)
                                .diskCachePolicy(if (item.accountId != null) CachePolicy.DISABLED else CachePolicy.ENABLED)
                                .size(240)
                                .crossfade(false)
                                .build()
                        },
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    FileCategoryIcon(
                        category = item.category,
                        isDirectory = item.isDirectory,
                        modifier = Modifier.size(48.dp)
                    )
                }

                if (isSelectionMode) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) PureWhite else Color.Transparent)
                    ) {
                        Icon(
                            imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircleOutline,
                            contentDescription = null,
                            tint = if (isSelected) AccentBlue else TextTertiary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = item.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = if (item.isDirectory) {
                    if (item.childCount > 0) "${item.childCount} items" else "Folder"
                } else Formatters.formatFileSize(item.size),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
fun EmptyStateView(
    icon: ImageVector,
    title: String,
    message: String,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(SurfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(36.dp)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        if (actionLabel != null && onActionClick != null) {
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onActionClick,
                colors = glarryPrimaryButtonColors(),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(text = actionLabel)
            }
        }
    }
}

@Composable
fun StorageUsageBar(
    usedBytes: Long,
    totalBytes: Long,
    label: String = "Internal Storage"
) {
    val usedFormatted = Formatters.formatFileSize(usedBytes)
    val totalFormatted = Formatters.formatFileSize(totalBytes)
    val progress = if (totalBytes > 0) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceVariant)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "$usedFormatted / $totalFormatted",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
            color = if (progress > 0.9f) DangerRed else AccentBlue,
            trackColor = if (PureWhite == Color.Black) Color(0xFF1F242C) else PureWhite,
            strokeCap = StrokeCap.Round
        )
    }
}

@Composable
fun RenameDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var newName by remember { mutableStateOf(currentName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text("New Name") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentBlue,
                    focusedLabelColor = AccentBlue
                )
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (newName.isNotBlank() && newName != currentName) {
                        onConfirm(newName.trim())
                    }
                },
                colors = glarryPrimaryButtonColors()
            ) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun CreateFolderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var folderName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Folder") },
        text = {
            OutlinedTextField(
                value = folderName,
                onValueChange = { folderName = it },
                label = { Text("Folder Name") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentBlue,
                    focusedLabelColor = AccentBlue
                )
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (folderName.isNotBlank()) {
                        onConfirm(folderName.trim())
                    }
                },
                colors = glarryPrimaryButtonColors()
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun ConfirmDeleteDialog(
    itemCount: Int,
    itemName: String? = null,
    trashMode: Boolean = false,
    localTrash: Boolean = false,
    allowPermanentToggle: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onConfirmPermanent: (() -> Unit)? = null
) {
    var deletePermanently by remember { mutableStateOf(false) }
    val showToggle = allowPermanentToggle && (trashMode || localTrash) && onConfirmPermanent != null
    val isPermanent = (!trashMode && !localTrash) || (showToggle && deletePermanently)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    isPermanent -> "Delete Permanently"
                    trashMode -> "Move to Drive trash?"
                    localTrash -> "Move to Trash?"
                    else -> "Delete Permanently"
                }
            )
        },
        text = {
            val what = if (itemCount == 1 && itemName != null) "\"$itemName\"" else "$itemCount items"
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    when {
                        isPermanent -> "Permanently delete $what? This cannot be undone."
                        trashMode -> "Move $what to your Google Drive trash? You can restore it for 30 days."
                        else -> "Move $what to Trash? You can restore it within 30 days."
                    }
                )
                if (showToggle) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { deletePermanently = !deletePermanently }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = deletePermanently,
                            onCheckedChange = { deletePermanently = it }
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Delete permanently (skip Trash)",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (deletePermanently) DangerRed else TextSecondary,
                            fontWeight = if (deletePermanently) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (isPermanent && onConfirmPermanent != null) onConfirmPermanent() else onConfirm() },
                colors = glarryDangerButtonColors()
            ) {
                Text(if (isPermanent) "Delete forever" else "Move to trash")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}


data class SheetAction(
    val label: String,
    val icon: ImageVector,
    val destructive: Boolean = false,
    val onClick: () -> Unit
)

/** Bottom sheet shown on long-press / "more" so every file has real options. */
@Composable
fun ItemActionsSheet(
    title: String,
    subtitle: String? = null,
    actions: List<SheetAction>,
    onDismiss: () -> Unit
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PureWhite,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(modifier = Modifier.padding(bottom = 24.dp)) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(8.dp))
            actions.forEachIndexed { index, action ->
                val tint = if (action.destructive) DangerRed else TextPrimary
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .staggeredAppear(index, 25L)
                        .combinedClickable(onClick = { onDismiss(); action.onClick() })
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(action.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(18.dp))
                    Text(action.label, style = MaterialTheme.typography.bodyLarge, color = tint)
                }
            }
        }
    }
}

@Composable
fun ItemDetailsDialog(item: StorageItem, onDismiss: () -> Unit) {
    val folderStats by produceState<Triple<Long, Int, Int>?>(initialValue = null, key1 = item.id) {
        val dir = if (item.isDirectory) item.file else null
        if (dir != null) {
            value = withContext(Dispatchers.IO) {
                var totalBytes = 0L
                var fileCount = 0
                var dirCount = 0
                runCatching {
                    dir.walkTopDown().forEach { f ->
                        if (f == dir) return@forEach
                        if (f.isDirectory) dirCount++
                        else if (f.isFile) {
                            fileCount++
                            totalBytes += f.length()
                        }
                    }
                }
                Triple(totalBytes, fileCount, dirCount)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (item.isDirectory) "Properties" else "Details",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DetailLine("Name", item.name)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Location", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            PathFormatters.compactPath(item.path, maxSegments = 4).ifBlank { item.path },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
                if (item.isDirectory && item.file != null) {
                    val stats = folderStats
                    if (stats == null) {
                        DetailLine("Size", "Calculating…")
                    } else {
                        DetailLine("Size", Formatters.formatFileSize(stats.first))
                        DetailLine(
                            "Contains",
                            "${stats.second} file${if (stats.second == 1) "" else "s"}, ${stats.third} folder${if (stats.third == 1) "" else "s"}"
                        )
                    }
                } else if (!item.isDirectory) {
                    DetailLine("Size", Formatters.formatFileSize(item.size))
                }
                DetailLine("Type", if (item.isDirectory) "Folder" else item.mimeType)
                DetailLine("Modified", Formatters.formatDate(item.modifiedAt))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = AccentBlue) } }
    )
}

@Composable
fun DetailLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
    }
}
