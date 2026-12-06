package net.zodac.ludoplus.ui.setup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import net.zodac.ludoplus.data.orNullOnFailure
import net.zodac.ludoplus.data.records.GameRecordRepository
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.ui.common.OffscreenWarmUp
import net.zodac.ludoplus.ui.game.GameSetupForm

/** Set once [NewGameWarmUp] has drawn the page, for the life of the process. */
private var newGameWarmedUp = false

/**
 * For tests only: forgets that [NewGameWarmUp] has run, so a test can watch it run. The flag lives for the whole process,
 * and the unit tests share one: any earlier test that left the menu up long enough has already used it up.
 */
internal fun resetNewGameWarmUpForTest() {
    newGameWarmedUp = false
}

// After the Styles warm-up, which starts at 600ms and runs for a few hundred, and before the Leaderboard's at 2s.
private const val WARM_UP_DELAY_MILLIS = 1200L

// Frames the page gets: enough for it to be composed, laid out, and drawn.
private const val WARM_UP_FRAMES = 4

/**
 * Draws the New Game page once, out of sight, so opening it isn't the first time its code runs: its player rows, their
 * name fields above all (the app's first text fields), otherwise land on the frame the page opens on. Placed on the menu
 * under its opaque backdrop, in a 1dp clipped box, once the menu has settled, as the Styles page's is. Its form is its
 * own, filled from the player's saved choices in [settings] and [records] (only read), so it starts and saves nothing.
 * Once per process.
 */
@Composable
internal fun NewGameWarmUp(settings: SettingsRepository, records: GameRecordRepository, width: Dp, modifier: Modifier = Modifier) {
    if (newGameWarmedUp) return
    val actions = remember { SetupActions(GameSetupForm()) }
    // As big as the page would be, so it lays out as it would there.
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    OffscreenWarmUp<Unit>(
        key = Unit,
        delayMillis = WARM_UP_DELAY_MILLIS,
        pageSize = DpSize(width, height),
        modifier = modifier,
        run = {
            // Choices that can't be read leave the page to find that out itself.
            val saved = orNullOnFailure { settings.snapshot() }
            if (saved != null) {
                actions.form.restore(saved, houseRulesUnlocked = orNullOnFailure { records.hasFinishedGame() } ?: false)
                draw(Unit, frames = WARM_UP_FRAMES)
            }
            newGameWarmedUp = true
        },
    ) {
        GameSetupPage(actions, onStartGame = {}, onBack = {})
    }
}
