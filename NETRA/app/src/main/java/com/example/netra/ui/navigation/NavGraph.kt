package com.example.netra.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.netra.ui.screens.BulletinScreen
import com.example.netra.ui.screens.PeersScreen
import com.example.netra.ui.screens.chat.ChatMessageScreen
import com.example.netra.ui.screens.chat.ChatRoomListScreen
import com.example.netra.ui.screens.chat.ChatViewModel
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
    // Scoped to the NavGraph so chat state persists across room navigation
    val chatViewModel: ChatViewModel = viewModel()

    NavHost(
        navController = navController,
        startDestination = BottomNavItem.Map.route,
        modifier = modifier
    ) {
        composable(BottomNavItem.Map.route) {
            val mapViewModel: MapViewModel = viewModel()
            MapScreen(viewModel = mapViewModel)
        }

        // Chat: room list
        composable(BottomNavItem.Chat.route) {
            ChatRoomListScreen(
                viewModel = chatViewModel,
                onRoomSelected = { roomTag ->
                    navController.navigate("chat/$roomTag")
                }
            )
        }

        // Chat: message screen for a specific room
        composable(
            route = "chat/{roomTag}",
            arguments = listOf(navArgument("roomTag") { type = NavType.StringType })
        ) { backStackEntry ->
            val roomTag = backStackEntry.arguments?.getString("roomTag") ?: "general"
            ChatMessageScreen(
                roomTag = roomTag,
                viewModel = chatViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(BottomNavItem.Bulletin.route) { BulletinScreen() }
        composable(BottomNavItem.Peers.route) { PeersScreen() }
    }
}
