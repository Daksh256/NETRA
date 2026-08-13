package com.example.netra.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Sealed class representing the four bottom-nav destinations.
 */
sealed class BottomNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    data object Map      : BottomNavItem("map", "Map", Icons.Default.Map)
    data object Chat     : BottomNavItem("chat", "Chat", Icons.AutoMirrored.Filled.Chat)
    data object Bulletin : BottomNavItem("bulletin", "Bulletin", Icons.Default.Newspaper)
    data object Peers    : BottomNavItem("peers", "Peers", Icons.Default.People)
}

private val bottomNavItems = listOf(
    BottomNavItem.Map,
    BottomNavItem.Chat,
    BottomNavItem.Bulletin,
    BottomNavItem.Peers
)

@Composable
fun BottomNavBar(
    currentRoute: String?,
    onItemSelected: (BottomNavItem) -> Unit
) {
    NavigationBar {
        bottomNavItems.forEach { item ->
            NavigationBarItem(
                selected = currentRoute == item.route,
                onClick = { onItemSelected(item) },
                icon = { Icon(imageVector = item.icon, contentDescription = item.label) },
                label = { Text(text = item.label) }
            )
        }
    }
}
