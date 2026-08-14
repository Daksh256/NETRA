package com.example.netra.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.example.netra.ui.screens.BulletinScreen
import com.example.netra.ui.screens.ChatScreen
import com.example.netra.ui.screens.PeersScreen
import com.example.netra.ui.screens.map.MapScreen
import com.example.netra.ui.screens.map.MapViewModel

/**
 * Top-level navigation graph wiring each route to its screen composable.
 */
@Composable
fun NavGraph(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = BottomNavItem.Map.route,
        modifier = modifier
    ) {
        composable(BottomNavItem.Map.route) {
            val mapViewModel: MapViewModel = viewModel()
            MapScreen(viewModel = mapViewModel)
        }
        composable(BottomNavItem.Chat.route) { ChatScreen() }
        composable(BottomNavItem.Bulletin.route) { BulletinScreen() }
        composable(BottomNavItem.Peers.route) { PeersScreen() }
    }
}
