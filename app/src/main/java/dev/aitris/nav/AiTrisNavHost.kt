package dev.aitris.nav

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.aitris.data.AppGraph
import dev.aitris.data.GameRecords
import dev.aitris.data.GameSettings
import dev.aitris.data.SettingsRepository
import dev.aitris.data.appGraph
import dev.aitris.engine.GameMode
import dev.aitris.engine.SavedGame
import dev.aitris.feedback.DeviceFeedback
import dev.aitris.feedback.GameFeedback
import dev.aitris.game.GameScreen
import dev.aitris.game.GameViewModel
import dev.aitris.game.newGameConfig
import dev.aitris.ui.menu.MenuScreen
import dev.aitris.ui.scores.ScoresScreen
import dev.aitris.ui.settings.SettingsScreen
import dev.aitris.ui.stats.StatsScreen
import dev.aitris.ui.theme.LocalPalette
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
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
fun AiTrisNavHost(
    navController: NavHostController = rememberNavController(),
    graph: AppGraph = LocalContext.current.appGraph(),
    createFeedback: (View) -> GameFeedback = ::DeviceFeedback,
) {
    // Saved: the game's ViewModel may only be built after the activity has been recreated.
    var newGameMode by rememberSaveable { mutableStateOf(GameMode.MARATHON) }
    // The picker's level. Kept here and not read back from the store, so that a game chosen right
    // after a tap on "+" does not start with the level from before the write. Null until loaded.
    var startLevel by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(graph) {
        if (startLevel == null) startLevel = graph.settings.settings.first().startLevel
    }
    NavHost(navController = navController, startDestination = Routes.MENU) {
        composable(Routes.MENU) { entry ->
            val hasSavedGame by graph.hasSavedGame.collectAsStateWithLifecycle(initialValue = false)
            val current by navController.currentBackStackEntryAsState()
            MenuScreen(
                onPlay = { mode ->
                    entry.whenResumed {
                        newGameMode = mode
                        abandonSavedGame(entry, graph.records)
                        navController.navigate(Routes.GAME)
                    }()
                },
                startLevel = startLevel,
                onStartLevel = { level -> entry.whenResumed { startLevel = level }() },
                // Not only while resumed: a hold also ends by leaving the menu or the app.
                onSaveStartLevel = { level -> saveStartLevel(entry, graph.settings, level) },
                onScores = entry.whenResumed { navController.navigate(Routes.SCORES) },
                onStats = entry.whenResumed { navController.navigate(Routes.STATS) },
                onSettings = entry.whenResumed { navController.navigate(Routes.SETTINGS) },
                hasSavedGame = hasSavedGame,
                onContinue = entry.whenResumed { navController.navigate(Routes.GAME_CONTINUE) },
                leaving = current.let { it != null && it.id != entry.id },
            )
        }
        composable(Routes.GAME) { entry ->
            GameDestination(
                graph,
                createFeedback,
                mode = newGameMode,
                startLevel = startLevel,
                load = null,
                onQuit = entry.whenResumed { navController.popBackStack() },
                onLost = { navController.popBackStack(Routes.MENU, inclusive = false) },
            )
        }
        composable(Routes.GAME_CONTINUE) { entry ->
            GameDestination(
                graph,
                createFeedback,
                // Only used when nothing could be continued: a saved game brings its own mode.
                mode = GameMode.MARATHON,
                startLevel = startLevel,
                load = graph::loadSavedGame,
                onQuit = entry.whenResumed { navController.popBackStack() },
                onLost = { navController.popBackStack(Routes.MENU, inclusive = false) },
            )
        }
        composable(Routes.SCORES) { entry ->
            ScoresScreen(
                onBack = entry.whenResumed { navController.popBackStack() },
                store = graph.highScores,
                sprintTimes = graph.sprintTimes,
                cheeseTimes = graph.cheeseTimes,
            )
        }
        composable(Routes.STATS) { entry ->
            StatsScreen(onBack = entry.whenResumed { navController.popBackStack() }, store = graph.stats)
        }
        composable(Routes.SETTINGS) { entry ->
            SettingsScreen(
                onBack = entry.whenResumed { navController.popBackStack() },
                repository = graph.settings,
            )
        }
    }
}

/** Stores the chosen level. It outlives the menu; a level that cannot be written is not remembered. */
private fun saveStartLevel(entry: LifecycleOwner, settings: SettingsRepository, level: Int) {
    entry.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            withContext(NonCancellable) { settings.setStartLevel(level) }
        } catch (ignored: IOException) {
            // The picker and the next game keep the level until the app ends.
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
    mode: GameMode,
    startLevel: Int?,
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
        Box(Modifier.fillMaxSize().background(LocalPalette.current.background))
    } else {
        GameScreen(
            onQuit = onQuit,
            viewModel = viewModel {
                GameViewModel(
                    configFactory = { previous -> newGameConfig(mode, previous, startLevel ?: settings.startLevel) },
                    records = graph.records,
                    initialGame = opening.saved,
                    loadBest = graph::loadBest,
                )
            },
            settings = settings,
            createFeedback = createFeedback,
        )
    }
}
