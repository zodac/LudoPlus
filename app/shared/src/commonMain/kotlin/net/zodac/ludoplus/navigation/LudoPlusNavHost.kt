package net.zodac.ludoplus.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import net.zodac.ludoplus.app.AppContainer
import net.zodac.ludoplus.app.LocalAppContainer
import net.zodac.ludoplus.app.ResumeAttempt
import net.zodac.ludoplus.data.orNullOnFailure
import net.zodac.ludoplus.game.style.StyleCategory
import net.zodac.ludoplus.model.Achievement
import net.zodac.ludoplus.netplay.LocalNetplay
import net.zodac.ludoplus.resources.Res
import net.zodac.ludoplus.resources.common_default_player_name
import net.zodac.ludoplus.resources.game_tutorial_cpu_name
import net.zodac.ludoplus.ui.achievements.AchievementsScreen
import net.zodac.ludoplus.ui.achievements.AchievementsViewModel
import net.zodac.ludoplus.ui.common.LocalPageCover
import net.zodac.ludoplus.ui.common.LocalReduceMotion
import net.zodac.ludoplus.ui.common.PageCover
import net.zodac.ludoplus.ui.common.PageCoverOverlay
import net.zodac.ludoplus.ui.common.rememberPageCover
import net.zodac.ludoplus.ui.common.stringResource
import net.zodac.ludoplus.ui.game.ContinueWarmUp
import net.zodac.ludoplus.ui.game.GameScreen
import net.zodac.ludoplus.ui.game.GameViewModel
import net.zodac.ludoplus.ui.game.NewGameGameWarmUp
import net.zodac.ludoplus.ui.menu.MenuScreen
import net.zodac.ludoplus.ui.netplay.HostLobbyScreen
import net.zodac.ludoplus.ui.netplay.JoinScreen
import net.zodac.ludoplus.ui.records.LeaderboardScreen
import net.zodac.ludoplus.ui.records.LeaderboardViewModel
import net.zodac.ludoplus.ui.records.LeaderboardWarmUp
import net.zodac.ludoplus.ui.records.StatisticsScreen
import net.zodac.ludoplus.ui.records.StatisticsViewModel
import net.zodac.ludoplus.ui.rules.RulesScreen
import net.zodac.ludoplus.ui.settings.GraphicsScreen
import net.zodac.ludoplus.ui.settings.GraphicsViewModel
import net.zodac.ludoplus.ui.settings.SettingsScreen
import net.zodac.ludoplus.ui.settings.SettingsViewModel
import net.zodac.ludoplus.ui.setup.GameSetupScreen
import net.zodac.ludoplus.ui.setup.NewGameWarmUp
import net.zodac.ludoplus.ui.style.visualTheme
import net.zodac.ludoplus.ui.styles.StyleCategoryScreen
import net.zodac.ludoplus.ui.styles.StylesScreen
import net.zodac.ludoplus.ui.styles.StylesViewModel
import net.zodac.ludoplus.ui.styles.StylesWarmUp

/**
 * The app's pages. Opening one is done under the [cover] (see [PageCover]), never with the NavHost's own transitions: one
 * page goes, then the next is built out of sight and comes. Going back - the system's back, a page's back arrow, leaving
 * a game - shows the page it returns to at once.
 */
@Composable
fun LudoPlusNavHost(navController: NavHostController = rememberNavController(), cover: PageCover = rememberPageCover()) {
    val container = LocalAppContainer.current
    val reduceMotion = LocalReduceMotion.current
    // Made once the page in front has faded out, unless a back press in the meantime has already left it.
    val change = { navigation: () -> Unit ->
        val from = navController.currentBackStackEntry
        cover.change(reduceMotion) { if (navController.currentBackStackEntry == from) navigation() }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalPageCover provides cover) {
            NavHost(
                navController = navController,
                startDestination = Screen.MENU,
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None },
            ) {
                pages(navController, container, cover, change)
            }
        }
        PageCoverOverlay(cover)
    }
}

/** Each page, opened by a [change] of page under the cover. */
/** How many frames of a resumed board still count as its [ResumeAttempt]: enough for it to be composed, laid out, and drawn. */
private const val RESUME_ATTEMPT_FRAMES = 5

private fun NavGraphBuilder.pages(navController: NavHostController, container: AppContainer, cover: PageCover, change: (() -> Unit) -> Unit) {
    val navigate = { route: String -> change { navController.navigate(route) } }
    val navigateUp: () -> Unit = { navController.navigateUp() }
    val backToMenu: () -> Unit = { navController.popBackStack(Screen.MENU, inclusive = false) }

    composable(Screen.MENU) {
        // Null until the saved game's file has been read, so Play doesn't change shape under the player's finger.
        val hasInProgressGame by container.inProgressGameRepository.hasInProgressGame.collectAsStateWithLifecycle(initialValue = null)
        // An online game this phone joined and hasn't seen end: Continue joins it again, ahead of a saved one.
        val joinedGameCode by container.settingsRepository.joinedGameCode.collectAsStateWithLifecycle(initialValue = null)
        val savedStyles by container.savedStyles.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            // Under the menu, which is opaque: runs the Styles page's drawing code once while the menu idles, so opening
            // Styles isn't the first time it runs - see StylesWarmUp. Never what the page cover waits on.
            CompositionLocalProvider(LocalPageCover provides null) {
                StylesWarmUp(picks = savedStyles, width = maxWidth)
                // The game, with a game to continue, so Continue opens on its board painted already.
                ContinueWarmUp(container.inProgressGameRepository, hasInProgressGame, picks = savedStyles, width = maxWidth)
                // The New Game page's, then the Leaderboard's, the same way, after them.
                NewGameWarmUp(container.settingsRepository, container.gameRecordRepository, width = maxWidth)
                LeaderboardWarmUp(width = maxWidth)
            }
            MenuScreen(
                hasInProgressGame = hasInProgressGame?.let { it || joinedGameCode != null },
                // Straight to the board, which brings the saved game back itself (see below); or to the join page, which
                // joins the online game again.
                onContinue = { navigate(if (joinedGameCode != null) Screen.JOIN_REJOIN else Screen.PLAY_GAME) },
                onNewGame = { navigate(Screen.PLAY_GRAPH) },
                onAchievements = { navigate(Screen.ACHIEVEMENTS) },
                onLeaderboard = { navigate(Screen.LEADERBOARD) },
                onStatistics = { navigate(Screen.STATISTICS) },
                onStyles = { navigate(Screen.STYLES) },
                onRules = { navigate(Screen.RULES) },
                onSettings = { navigate(Screen.SETTINGS) },
                // The logo's board and pawn in the player's picks; none until they've loaded.
                logoTheme = remember(savedStyles) { savedStyles?.visualTheme },
                // A debug build's "(d)" after the name.
                debugBuild = container.buildInfo.isDebug,
                // The Easter egg in the logo: its pawn, tapped, hops.
                onLogoPawnTapped = { scope.launch { container.achievementUnlocker.unlock(setOf(Achievement.CANT_WAIT_TO_GET_GOING)) } },
            )
        }
    }

    navigation(startDestination = Screen.PLAY_SETUP, route = Screen.PLAY_GRAPH) {
        composable(Screen.PLAY_SETUP) { backStackEntry ->
            val playGraphEntry = remember(backStackEntry) { navController.getBackStackEntry(Screen.PLAY_GRAPH) }
            // Offered until a person has finished a game; not while that's still being read, so nothing appears late.
            val firstGame by produceState(initialValue = false) {
                value = orNullOnFailure { !container.gameRecordRepository.hasFinishedGame() } ?: false
            }
            val gameViewModel = viewModel<GameViewModel>(playGraphEntry, factory = GameViewModel.factory(container, LocalNetplay.current))
            val savedStyles by container.savedStyles.collectAsStateWithLifecycle()
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                // Under the page, which is opaque: the game the form would start, drawn once while the form is open, so
                // Start Game isn't the first time the game's code runs and opens on its board painted already - see
                // NewGameGameWarmUp. Never what the page cover waits on.
                CompositionLocalProvider(LocalPageCover provides null) {
                    NewGameGameWarmUp(gameViewModel.setupForm, picks = savedStyles, width = maxWidth)
                }
                GameSetupScreen(
                    viewModel = gameViewModel,
                    onStartGame = { navigate(Screen.PLAY_GAME) },
                    onBack = navigateUp,
                    showTutorialLink = firstGame,
                    onTutorial = { navigate(Screen.TUTORIAL) },
                    onHost = { navigate(Screen.PLAY_LOBBY) },
                    onJoin = { navigate(Screen.JOIN_GRAPH) },
                )
            }
        }
        composable(Screen.PLAY_LOBBY) { backStackEntry ->
            val playGraphEntry = remember(backStackEntry) { navController.getBackStackEntry(Screen.PLAY_GRAPH) }
            HostLobbyScreen(
                viewModel = viewModel<GameViewModel>(playGraphEntry, factory = GameViewModel.factory(container, LocalNetplay.current)),
                // The board in the lobby's place, so back from the game doesn't land in a closed lobby.
                onStart = { change { navController.navigate(Screen.PLAY_GAME) { popUpTo(Screen.PLAY_LOBBY) { inclusive = true } } } },
                onBack = navigateUp,
            )
        }
        composable(Screen.PLAY_GAME) { backStackEntry ->
            val playGraphEntry = remember(backStackEntry) { navController.getBackStackEntry(Screen.PLAY_GRAPH) }
            val gameViewModel = viewModel<GameViewModel>(playGraphEntry, factory = GameViewModel.factory(container, LocalNetplay.current))
            // With no game in hand (Continue, or Android ended the app while it was in the background), the saved one
            // comes back; with none to bring back, the menu. One that can't be drawn takes the app to the crash page
            // (ResumeAttempt), which removes it.
            LaunchedEffect(gameViewModel) {
                if (gameViewModel.game.value == null) {
                    ResumeAttempt.during {
                        if (gameViewModel.resumeGame()) {
                            repeat(RESUME_ATTEMPT_FRAMES) { withFrameNanos {} }
                            // And its board painted, off the main thread (PaintedSurface).
                            cover.awaitNoHolds()
                        } else {
                            backToMenu()
                        }
                    }
                }
            }
            GameScreen(viewModel = gameViewModel, onBackToMenu = backToMenu)
        }
    }

    navigation(startDestination = Screen.JOIN_CODE, route = Screen.JOIN_GRAPH) {
        // The join page, and the same page joining at once the game last joined (the menu's Continue).
        for ((route, rejoin) in listOf(Screen.JOIN_CODE to false, Screen.JOIN_REJOIN to true)) {
            composable(route) { backStackEntry ->
                val joinGraphEntry = remember(backStackEntry) { navController.getBackStackEntry(Screen.JOIN_GRAPH) }
                JoinScreen(
                    viewModel = viewModel<GameViewModel>(joinGraphEntry, factory = GameViewModel.factory(container, LocalNetplay.current)),
                    rejoin = rejoin,
                    onPlaying = { change { navController.navigate(Screen.JOIN_GAME) { popUpTo(route) { inclusive = true } } } },
                    onBack = navigateUp,
                )
            }
        }
        composable(Screen.JOIN_GAME) { backStackEntry ->
            val joinGraphEntry = remember(backStackEntry) { navController.getBackStackEntry(Screen.JOIN_GRAPH) }
            val gameViewModel = viewModel<GameViewModel>(joinGraphEntry, factory = GameViewModel.factory(container, LocalNetplay.current))
            GameScreen(viewModel = gameViewModel, onBackToMenu = {
                gameViewModel.leaveJoined()
                backToMenu()
            })
        }
    }

    composable(Screen.SETTINGS) {
        SettingsScreen(
            viewModel = viewModel(factory = SettingsViewModel.factory(container)),
            onBack = navigateUp,
            onGraphics = { navigate(Screen.GRAPHICS) },
        )
    }
    composable(Screen.GRAPHICS) {
        GraphicsScreen(
            viewModel = viewModel(factory = GraphicsViewModel.factory(container)),
            onBack = navigateUp,
        )
    }
    composable(Screen.RULES) {
        RulesScreen(onBack = navigateUp, onStartTutorial = { navigate(Screen.TUTORIAL) })
    }
    composable(Screen.TUTORIAL) {
        // A view model of its own, never the play graph's: nothing of a real game is touched.
        val tutorialViewModel = viewModel<GameViewModel>(factory = GameViewModel.tutorialFactory(container))
        val defaultName = stringResource(Res.string.common_default_player_name, 1)
        val cpuName = stringResource(Res.string.game_tutorial_cpu_name)
        LaunchedEffect(tutorialViewModel) { tutorialViewModel.startTutorial(defaultName, cpuName) }
        GameScreen(
            viewModel = tutorialViewModel,
            // Done goes back where it was started: Rules, or New Game.
            onBackToMenu = navigateUp,
            // Back to New Game if that's where it was started, otherwise in place of the tutorial.
            onNewGame = {
                change {
                    if (!navController.popBackStack(Screen.PLAY_SETUP, inclusive = false)) {
                        navController.navigate(Screen.PLAY_GRAPH) { popUpTo(Screen.TUTORIAL) { inclusive = true } }
                    }
                }
            },
        )
    }
    composable(Screen.LEADERBOARD) {
        LeaderboardScreen(viewModel = viewModel(factory = LeaderboardViewModel.factory(container)), onBack = navigateUp)
    }
    composable(Screen.STATISTICS) {
        StatisticsScreen(viewModel = viewModel(factory = StatisticsViewModel.factory(container)), onBack = navigateUp)
    }
    composable(Screen.ACHIEVEMENTS) {
        AchievementsScreen(viewModel = viewModel(factory = AchievementsViewModel.factory(container)), onBack = navigateUp)
    }
    composable(Screen.STYLES) {
        StylesScreen(
            viewModel = viewModel(factory = StylesViewModel.factory(container)),
            onBack = navigateUp,
            onOpenCategory = { category -> navigate(Screen.styleCategory(category)) },
        )
    }
    for (category in StyleCategory.entries) {
        composable(Screen.styleCategory(category)) {
            StyleCategoryScreen(
                viewModel = viewModel(factory = StylesViewModel.factory(container)),
                category = category,
                onBack = navigateUp,
            )
        }
    }
}
