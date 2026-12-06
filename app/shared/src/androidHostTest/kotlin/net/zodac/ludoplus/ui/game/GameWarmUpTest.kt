package net.zodac.ludoplus.ui.game

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.game.InProgressGameRepository
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.game.style.SavedStyles
import net.zodac.ludoplus.inMemoryAppContainer
import net.zodac.ludoplus.model.AchievementsState
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.ui.LudoPlusApp
import net.zodac.ludoplus.ui.common.OFFSCREEN_WARM_UP_TAG
import net.zodac.ludoplus.ui.common.SilentPlatformServices
import net.zodac.ludoplus.ui.style.BoardStyles
import net.zodac.ludoplus.ui.style.DiceStyles
import net.zodac.ludoplus.ui.style.PawnStyles
import net.zodac.ludoplus.ui.style.TableBackgrounds
import net.zodac.ludoplus.ui.style.surfacesInHandForTest
import net.zodac.ludoplus.ui.style.surfacesPaintedForTest
import net.zodac.ludoplus.ui.theme.LudoPlusTheme
import org.robolectric.annotation.Config

/** Frames with nothing painted, a little real time apart, before the board's off-thread painting counts as done. */
private const val SETTLED_FRAMES = 20

private const val SETTLE_SLEEP_MILLIS = 25L

/** The default styles, all locked. */
private val PICKS = SavedStyles(BoardStyles.default.id, PawnStyles.default.id, DiceStyles.default.id, TableBackgrounds.default.id, AchievementsState())

/**
 * The game's hidden warm-ups: on the menu for a game to continue, and under New Game for the game its form would start.
 *
 * Android only, as [net.zodac.ludoplus.ui.records.LeaderboardWarmUpTest] is: the warm-ups' start delays wait on the test
 * clock only there.
 */
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class GameWarmUpTest : UiTest() {

    /** A four-player Classic game a move in, saved in a fresh store. */
    private fun savedGame(): Pair<InProgressGameRepository, StartedGame> {
        var state = GameState.new(GameMode.CLASSIC, 4)
        state = LudoEngine.applyRoll(LudoEngine.move(LudoEngine.applyRoll(state, 6), 0), 3)
        val players = (1..4).map { PlayerConfig(slot = it, type = PlayerType.HUMAN, name = "Player $it") }
        val game = StartedGame(GameMode.CLASSIC, players, state, id = "a".repeat(32))
        return InProgressGameRepository(InMemoryPreferences()).also { it.save(game) } to game
    }

    private fun ComposeUiTest.warmUpShown() = onAllNodesWithTag(OFFSCREEN_WARM_UP_TAG).fetchSemanticsNodes().isNotEmpty()

    /** [frames] frames, a little real time after each for what's painted off the main thread. */
    private fun ComposeUiTest.frames(frames: Int) = repeat(frames) {
        mainClock.advanceTimeByFrame()
        Thread.sleep(2)
    }

    @Test
    fun `with a game to continue the menu draws it out of sight, and Continue then opens with nothing left to paint`() = uiTest {
        resetContinueWarmUpForTest()
        val (saved, game) = savedGame()
        compose.mainClock.autoAdvance = false
        compose.setContent { LudoPlusApp(container = inMemoryAppContainer(saved = saved), platform = SilentPlatformServices) }
        compose.frames(60)
        assertTrue(compose.onAllNodes(hasText("Continue")).fetchSemanticsNodes().isNotEmpty(), "no Continue")
        // Every warm-up on the menu has run by 3s; the board's painting finishes off the main thread.
        compose.frames(240)
        assertFalse(compose.warmUpShown(), "still warming up")
        // Under load, its painting can still be finishing off the main thread: wait until none is in hand and no more is
        // painted for a while.
        var painted = surfacesPaintedForTest()
        var still = 0
        while (still < SETTLED_FRAMES) {
            compose.frames(1)
            Thread.sleep(SETTLE_SLEEP_MILLIS)
            val now = surfacesPaintedForTest()
            still = if (now == painted && surfacesInHandForTest() == 0) still + 1 else 0
            painted = now
        }
        compose.onAllNodes(hasText("Continue"))[0].performClick()
        compose.frames(120)
        assertTrue(compose.onAllNodesWithContentDescription("Die", substring = true).fetchSemanticsNodes().isNotEmpty(), "no game shown")
        assertEquals(0, surfacesPaintedForTest() - painted, "Painted on opening the game")
        // Only read: the save is as it was.
        assertEquals(game.state, runBlocking { saved.peek() }?.state)
    }

    @Test
    fun `with no game to continue the menu draws none`() = uiTest {
        resetContinueWarmUpForTest()
        var hasGame by mutableStateOf<Boolean?>(false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            LudoPlusTheme {
                Box { ContinueWarmUp(InProgressGameRepository(InMemoryPreferences()), hasGame, picks = PICKS, width = 411.dp) }
            }
        }
        var drawn = false
        repeat(200) {
            compose.mainClock.advanceTimeByFrame()
            drawn = drawn || compose.warmUpShown()
        }
        assertFalse(drawn, "drawn with no game")
        // And none while the save is still being read.
        hasGame = null
        repeat(200) {
            compose.mainClock.advanceTimeByFrame()
            drawn = drawn || compose.warmUpShown()
        }
        assertFalse(drawn, "drawn before the save was read")
    }

    @Test
    fun `under New Game it draws the form's game, again for a new colour but not for a new name, out of a screen reader's reach`() = uiTest {
        val form = GameSetupForm()
        form.restore(runBlocking { SettingsRepository(InMemoryPreferences()).snapshot() }, houseRulesUnlocked = false)
        compose.mainClock.autoAdvance = false
        compose.setContent { LudoPlusTheme { Box { NewGameGameWarmUp(form, picks = PICKS, width = 411.dp) } } }

        /** Whether it's drawn in the next [frames] frames, checking a screen reader hears nothing of it while it is. */
        fun drawnWithin(frames: Int): Boolean {
            var drawn = false
            repeat(frames) {
                compose.mainClock.advanceTimeByFrame()
                if (compose.warmUpShown()) {
                    drawn = true
                    assertTrue(compose.onAllNodesWithText("Player 1", substring = true).fetchSemanticsNodes().isEmpty(), "heard")
                }
            }
            return drawn
        }
        assertTrue(drawnWithin(120), "never drawn")
        assertFalse(drawnWithin(120), "drawn again with nothing changed")
        compose.runOnIdle { form.setPlayerName(2, "Somebody") }
        assertFalse(drawnWithin(120), "drawn again for a name")
        val unused = PlayerColour.entries.first { colour -> form.setup.value.playerSlots.none { it.colour == colour } }
        compose.runOnIdle { form.setPlayerColour(2, unused) }
        assertTrue(drawnWithin(120), "not drawn again for a colour")
    }
}
