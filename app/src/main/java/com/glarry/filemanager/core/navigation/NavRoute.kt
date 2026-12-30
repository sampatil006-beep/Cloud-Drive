package com.glarry.filemanager.core.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.vector.ImageVector

sealed class NavRoute(val route: String) {
    object Home : NavRoute("home")
    object Gallery : NavRoute("gallery")
    object Files : NavRoute("files")
    object Drives : NavRoute("drives")
    object Projects : NavRoute("projects")
    object Settings : NavRoute("settings")
    object Transfers : NavRoute("transfers")

    // Dynamic routes
    object Preview : NavRoute("preview/{itemId}") {
        fun createRoute(itemId: String): String = "preview/$itemId"
    }

    object AudioPlayer : NavRoute("audio_player/{itemId}") {
        fun createRoute(itemId: String): String = "audio_player/$itemId"
    }
}

enum class BottomNavItem(
    val route: String,
    val title: String,
    val icon: ImageVector
) {
    HOME(NavRoute.Home.route, "Home", Icons.Rounded.Home),
    GALLERY(NavRoute.Gallery.route, "Gallery", Icons.Rounded.PhotoLibrary),
    FILES(NavRoute.Files.route, "Files", Icons.Rounded.Folder),
    DRIVES(NavRoute.Drives.route, "Drives", Icons.Rounded.Cloud)
}
