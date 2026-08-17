package com.example.netra.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.netra.ui.screens.PeersScreen
import com.example.netra.ui.screens.chat.ChatMessageScreen
import com.example.netra.ui.screens.chat.ChatRoomListScreen
import com.example.netra.ui.screens.chat.ChatViewModel
import com.example.netra.ui.screens.map.MapScreen
import com.example.netra.ui.screens.map.MapViewModel
import com.example.netra.ui.screens.triage.TriageScreen
import com.example.netra.ui.screens.triage.TriageViewModel

private const val ANIM_DURATION = 300

/**
 * Top-level navigation graph wiring each route to its screen composable.
 * Includes smooth transition animations for page navigation.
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
        modifier = modifier,
        // Default transitions for top-level tab switches: quick crossfade
        enterTransition = { fadeIn(animationSpec = tween(ANIM_DURATION)) },
        exitTransition = { fadeOut(animationSpec = tween(ANIM_DURATION)) },
        popEnterTransition = { fadeIn(animationSpec = tween(ANIM_DURATION)) },
        popExitTransition = { fadeOut(animationSpec = tween(ANIM_DURATION)) }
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

        // Chat: message screen — slides in from right, slides out to right
        composable(
            route = "chat/{roomTag}",
            arguments = listOf(navArgument("roomTag") { type = NavType.StringType }),
            enterTransition = {
                slideIntoContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = tween(ANIM_DURATION)
                )
            },
            exitTransition = {
                slideOutOfContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = tween(ANIM_DURATION)
                )
            },
            popEnterTransition = {
                slideIntoContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                    animationSpec = tween(ANIM_DURATION)
                )
            },
            popExitTransition = {
                slideOutOfContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                    animationSpec = tween(ANIM_DURATION)
                )
            }
        ) { backStackEntry ->
            val roomTag = backStackEntry.arguments?.getString("roomTag") ?: "general"
            ChatMessageScreen(
                roomTag = roomTag,
                viewModel = chatViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(BottomNavItem.Triage.route) {
            val triageViewModel: TriageViewModel = viewModel()
            TriageScreen(viewModel = triageViewModel)
        }
        composable(BottomNavItem.Peers.route) { PeersScreen() }
    }
}
