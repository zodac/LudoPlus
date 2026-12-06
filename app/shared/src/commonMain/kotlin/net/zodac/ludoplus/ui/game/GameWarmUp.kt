package net.zodac.ludoplus.ui.game

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.zodac.ludoplus.data.game.InProgressGameRepository
import net.zodac.ludoplus.data.orNullOnFailure
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.game.style.SavedStyles
import net.zodac.ludoplus.model.BoardGeometry
import net.zodac.ludoplus.resources.Res
import net.zodac.ludoplus.resources.common_default_player_name
import net.zodac.ludoplus.ui.common.OffscreenWarmUp
import net.zodac.ludoplus.ui.common.stringResource
import net.zodac.ludoplus.ui.style.LocalGameVisualTheme
import net.zodac.ludoplus.ui.style.visualTheme

// Frames the game gets: enough for it to be composed, laid out, and drawn, and its board's painting begun.
private const val WARM_UP_FRAMES = 4

// On the menu: after the Styles warm-up, which starts at 600ms and runs for a few hundred, and before the New Game page's.
private const val CONTINUE_WARM_UP_DELAY_MILLIS = 1000L

// On the New Game page: once it has opened, and again this long after the last change to what its board looks like.
private const val NEW_GAME_WARM_UP_DELAY_MILLIS = 800L

/** The saved games [ContinueWarmUp] has drawn, by id, for the life of the process. */
private val continuesWarmedUp = mutableSetOf<String?>()

/** For tests only: forgets which saved games [ContinueWarmUp] has drawn, so a test can watch it run. */
internal fun resetContinueWarmUpForTest() {
    continuesWarmedUp.clear()
}

/**
 * Draws the game screen ([GameContent]) for [game] once, out of sight, [delayMillis] after the page it's under settles,
 * restarted whenever [key] changes, so opening the game isn't the first time the screen's code runs, and the board's
 * image is painted already (off the main thread, and kept: `PaintedSurface`). In the player's [picks]; nothing until
 * they've loaded. It draws [game] only: it plays, saves, and says nothing. Placed under an opaque page, in a 1dp clipped
 * box, as [OffscreenWarmUp]s are, as wide as the page ([width]) and as tall as the window, as the game's is.
 */
@Composable
private fun GameWarmUp(
    game: StartedGame?,
    key: Any?,
    picks: SavedStyles?,
    width: Dp,
    delayMillis: Long,
    modifier: Modifier = Modifier,
    onDrawn: () -> Unit = {},
) {
    if (game == null || picks == null) return
    val current by rememberUpdatedState(game)
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val theme = remember(picks) { picks.visualTheme }
    OffscreenWarmUp<StartedGame>(
        key = key,
        delayMillis = delayMillis,
        pageSize = DpSize(width, height),
        modifier = modifier,
        run = {
            draw(current, frames = WARM_UP_FRAMES)
            onDrawn()
        },
    ) { shown ->
        CompositionLocalProvider(LocalGameVisualTheme provides theme) {
            GameContent(shown, onRoll = {}, onMove = {}, onBack = {}, onResults = {})
        }
    }
}

/**
 * On the menu, while there's a game to continue: [GameWarmUp] for it, read from [saved] (only read, off the main
 * thread), so Continue opens on a board already painted. Once per saved game, for the life of the process.
 */
@Composable
internal fun ContinueWarmUp(saved: InProgressGameRepository, hasInProgressGame: Boolean?, picks: SavedStyles?, width: Dp, modifier: Modifier = Modifier) {
    val game by produceState<StartedGame?>(null, hasInProgressGame) {
        value = if (hasInProgressGame != true) null else withContext(Dispatchers.Default) { orNullOnFailure { saved.peek() } }
    }
    val shown = game?.takeUnless { it.id in continuesWarmedUp }
    GameWarmUp(shown, key = shown?.id, picks, width, CONTINUE_WARM_UP_DELAY_MILLIS, modifier, onDrawn = { continuesWarmedUp += shown?.id })
}

/**
 * On the New Game page: [GameWarmUp] for the game [form] would start, once it's been restored, so Start Game opens on a
 * board already painted. Drawn again a while after any change to what the board looks like (the players' number and
 * colours, the mode, and the house rules), not their names.
 */
@Composable
internal fun NewGameGameWarmUp(form: GameSetupForm, picks: SavedStyles?, width: Dp, modifier: Modifier = Modifier) {
    val setup by form.setup.collectAsStateWithLifecycle()
    val restored by form.setupRestored.collectAsStateWithLifecycle()
    val defaultNames = (1..BoardGeometry.MAX_PLAYERS).map { stringResource(Res.string.common_default_player_name, it) }
    val game = remember(setup, restored) {
        if (!restored) null else newGame(setup, form.playerConfigs { defaultNames[it - 1] }, stopAtFirstWinner = false)
    }
    // What its board is painted from: not the players' names.
    val key = game?.let { Triple(it.mode, it.state.rules, it.players.map { player -> player.colour }) }
    GameWarmUp(game, key, picks, width, NEW_GAME_WARM_UP_DELAY_MILLIS, modifier)
}
