package dev.stackfall.nav

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.stackfall.data.AppGraph
import dev.stackfall.data.appGraph
import dev.stackfall.game.GameScreen
import dev.stackfall.game.GameViewModel
import dev.stackfall.ui.menu.MenuScreen
import dev.stackfall.ui.scores.ScoresScreen
import dev.stackfall.ui.settings.SettingsScreen

/**
 * The app's navigation graph. It starts on the menu. [navController] defaults to a new controller;
 * tests pass their own to reach the game's back-stack entry. The game and high scores screens
 * get their repositories from [graph], by default the one of this process. See APP.md section 11.
 */
@Composable
fun StackfallNavHost(
    navController: NavHostController = rememberNavController(),
    graph: AppGraph = LocalContext.current.appGraph(),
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
            GameScreen(
                onQuit = entry.whenResumed { navController.popBackStack() },
                viewModel = viewModel { GameViewModel(records = graph.records) },
            )
        }
        composable(Routes.GAME_CONTINUE) { entry ->
            GameScreen(
                onQuit = entry.whenResumed { navController.popBackStack() },
                viewModel = viewModel { GameViewModel(records = graph.records) },
            )
        }
        composable(Routes.SCORES) { entry ->
            ScoresScreen(onBack = entry.whenResumed { navController.popBackStack() }, store = graph.highScores)
        }
        composable(Routes.SETTINGS) { entry ->
            SettingsScreen(onBack = entry.whenResumed { navController.popBackStack() })
        }
    }
}
