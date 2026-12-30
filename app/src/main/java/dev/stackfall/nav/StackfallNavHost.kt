package dev.stackfall.nav

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.stackfall.data.AppGraph
import dev.stackfall.data.GameRecords
import dev.stackfall.data.GameSettings
import dev.stackfall.data.appGraph
import dev.stackfall.engine.SavedGame
import dev.stackfall.feedback.DeviceFeedback
import dev.stackfall.feedback.GameFeedback
import dev.stackfall.game.GameScreen
import dev.stackfall.game.GameViewModel
import dev.stackfall.ui.menu.MenuScreen
import dev.stackfall.ui.scores.ScoresScreen
import dev.stackfall.ui.settings.SettingsScreen
import dev.stackfall.ui.theme.DuskPalette
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The app's navigation graph. It starts on the menu. [navController] defaults to a new controller;
 * tests pass their own to reach the game's back-stack entry. The screens get their repositories from
 * [graph], by default the one of this process. The game gets its haptics and music from
 * [createFeedback]; tests pass their own. A game destination that comes back without its game, because
 * the process died, returns to the menu. See APP.md section 11.
 */
@Composable
fun StackfallNavHost(
    navController: NavHostController = rememberNavController(),
    graph: AppGraph = LocalContext.current.appGraph(),
    createFeedback: (View) -> GameFeedback = ::DeviceFeedback,
) {
    NavHost(navController = navController, startDestination = Routes.MENU) {
        composable(Routes.MENU) { entry ->
            val hasSavedGame by graph.hasSavedGame.collectAsStateWithLifecycle(initialValue = false)
            MenuScreen(
                onPlay = entry.whenResumed {
                    abandonSavedGame(entry, graph.records)
                    navController.navigate(Routes.GAME)
                },
                onScores = entry.whenResumed { navController.navigate(Routes.SCORES) },
                onSettings = entry.whenResumed { navController.navigate(Routes.SETTINGS) },
                hasSavedGame = hasSavedGame,
                onContinue = entry.whenResumed { navController.navigate(Routes.GAME_CONTINUE) },
            )
        }
        composable(Routes.GAME) { entry ->
            GameDestination(
                graph,
                createFeedback,
                load = null,
                onQuit = entry.whenResumed { navController.popBackStack() },
                onLost = { navController.popBackStack(Routes.MENU, inclusive = false) },
            )
        }
        composable(Routes.GAME_CONTINUE) { entry ->
            GameDestination(
                graph,
                createFeedback,
                load = graph::loadSavedGame,
                onQuit = entry.whenResumed { navController.popBackStack() },
                onLost = { navController.popBackStack(Routes.MENU, inclusive = false) },
            )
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
 * Gives up the saved game for a new one from the menu. The call is made at once, so that it takes
 * effect before anything the new game records, and it outlives the menu.
 */
private fun abandonSavedGame(entry: LifecycleOwner, records: GameRecords) {
    entry.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
        withContext(NonCancellable) { records.onAbandoned() }
    }
}

/**
 * The game, once the stored settings have loaded and, when [load] reads a saved game, that has too; a
 * null from it starts a new game. Until then only the background is drawn, so that no game exists,
 * falls or sounds before its settings are known. After the death of the process there is no game to
 * show: [onLost] is called instead.
 */
@Composable
private fun GameDestination(
    graph: AppGraph,
    createFeedback: (View) -> GameFeedback,
    load: (suspend () -> SavedGame?)?,
    onQuit: () -> Unit,
    onLost: () -> Unit,
) {
    val route = viewModel { GameRouteViewModel(createSavedStateHandle(), load) }
    if (route.restored) LaunchedEffect(route) { onLost() }
    val start by route.start.collectAsStateWithLifecycle()
    val stored by graph.settings.settings.collectAsStateWithLifecycle(initialValue = null as GameSettings?)
    val settings = stored
    val opening = start
    if (settings == null || opening == null) {
        Box(Modifier.fillMaxSize().background(DuskPalette.background))
    } else {
        GameScreen(
            onQuit = onQuit,
            viewModel = viewModel { GameViewModel(records = graph.records, initialGame = opening.saved) },
            settings = settings,
            createFeedback = createFeedback,
        )
    }
}
