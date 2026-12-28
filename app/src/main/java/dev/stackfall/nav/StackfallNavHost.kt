package dev.stackfall.nav

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.stackfall.game.GameScreen
import dev.stackfall.ui.menu.MenuScreen
import dev.stackfall.ui.scores.ScoresScreen
import dev.stackfall.ui.settings.SettingsScreen

/**
 * The app's navigation graph. It starts on the menu. [navController] defaults to a new controller;
 * tests pass their own to reach the game's back-stack entry. See APP.md section 11.
 */
@Composable
fun StackfallNavHost(navController: NavHostController = rememberNavController()) {
    NavHost(navController = navController, startDestination = Routes.MENU) {
        composable(Routes.MENU) { entry ->
            MenuScreen(
                onPlay = entry.whenResumed { navController.navigate(Routes.GAME) },
                onScores = entry.whenResumed { navController.navigate(Routes.SCORES) },
                onSettings = entry.whenResumed { navController.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.GAME) { entry ->
            GameScreen(onQuit = entry.whenResumed { navController.popBackStack() })
        }
        composable(Routes.GAME_CONTINUE) { entry ->
            GameScreen(onQuit = entry.whenResumed { navController.popBackStack() })
        }
        composable(Routes.SCORES) { entry ->
            ScoresScreen(onBack = entry.whenResumed { navController.popBackStack() })
        }
        composable(Routes.SETTINGS) { entry ->
            SettingsScreen(onBack = entry.whenResumed { navController.popBackStack() })
        }
    }
}
