package dev.stackfall.nav

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.stackfall.data.AppGraph
import dev.stackfall.data.GameSettings
import dev.stackfall.data.appGraph
import dev.stackfall.feedback.DeviceFeedback
import dev.stackfall.feedback.GameFeedback
import dev.stackfall.game.GameScreen
import dev.stackfall.game.GameViewModel
import dev.stackfall.ui.menu.MenuScreen
import dev.stackfall.ui.scores.ScoresScreen
import dev.stackfall.ui.settings.SettingsScreen
import dev.stackfall.ui.theme.DuskPalette

/**
 * The app's navigation graph. It starts on the menu. [navController] defaults to a new controller;
 * tests pass their own to reach the game's back-stack entry. The screens get their repositories from
 * [graph], by default the one of this process. The game gets its haptics and music from
 * [createFeedback]; tests pass their own. See APP.md section 11.
 */
@Composable
fun StackfallNavHost(
    navController: NavHostController = rememberNavController(),
    graph: AppGraph = LocalContext.current.appGraph(),
    createFeedback: (View) -> GameFeedback = ::DeviceFeedback,
) {
    NavHost(navController = navController, startDestination = Routes.MENU) {
        composable(Routes.MENU) { entry ->
            MenuScreen(
                onPlay = entry.whenResumed { navController.navigate(Routes.GAME) },
                onScores = entry.whenResumed { navController.navigate(Routes.SCORES) },
                onSettings = entry.whenResumed { navController.navigate(Routes.SETTINGS) },
                hasSavedGame = false,
                onContinue = {},
            )
        }
        composable(Routes.GAME) { entry ->
            GameDestination(graph, createFeedback, onQuit = entry.whenResumed { navController.popBackStack() })
        }
        composable(Routes.GAME_CONTINUE) { entry ->
            GameDestination(graph, createFeedback, onQuit = entry.whenResumed { navController.popBackStack() })
        }
        composable(Routes.SCORES) { entry ->
            ScoresScreen(onBack = entry.whenResumed { navController.popBackStack() }, store = graph.highScores)
        }
        composable(Routes.SETTINGS) { entry ->
            SettingsScreen(
                onBack = entry.whenResumed { navController.popBackStack() },
                repository = graph.settings,
            )
        }
    }
}

/**
 * The game, once the stored settings have loaded. Until then only the background is drawn, so that no
 * game exists, falls or sounds before its settings are known.
 */
@Composable
private fun GameDestination(graph: AppGraph, createFeedback: (View) -> GameFeedback, onQuit: () -> Unit) {
    val stored by graph.settings.settings.collectAsStateWithLifecycle(initialValue = null as GameSettings?)
    val settings = stored
    if (settings == null) {
        Box(Modifier.fillMaxSize().background(DuskPalette.background))
    } else {
        GameScreen(
            onQuit = onQuit,
            viewModel = viewModel { GameViewModel(records = graph.records) },
            settings = settings,
            createFeedback = createFeedback,
        )
    }
}
