package net.zodac.ludoplus.ui.game

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.HouseRule
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.model.withHouseRules
import net.zodac.ludoplus.ui.theme.BoardInk
import net.zodac.ludoplus.ui.theme.LudoPlusTheme
import net.zodac.ludoplus.ui.theme.color

private const val BOARD = "board"
private const val Y = -1
private const val FRAME = 16

/** The turns to a pawn out free, as a stopwatch on the yards of those with one coming, once another player's pawn is out. */
class FreePawnTimerTest : UiTest() {

    /** A classic game of four, red's first pawn out (the game's first, unless [first] is false), green to play, under [houseRules]. */
    private fun game(houseRules: Set<HouseRule> = emptySet(), first: Boolean = true): GameState {
        val new = GameState.new(GameMode.CLASSIC, 4, rules = GameMode.CLASSIC.rules.withHouseRules(houseRules))
        return new.copy(
            current = 1,
            pityFrom = listOf(0, 0, 0, 0).takeIf { first },
            players = new.players.mapIndexed { i, side -> if (i == 0) side.copy(pawns = listOf(1, Y, Y, Y), turns = 1) else side },
        )
    }

    @Test
    fun `on the yards of those with no pawn ever out - growing into view from the game's first pawn out - not on its player's`() = uiTest {
        val state = show(game(first = false))
        assertEquals(emptyList(), yardsShown())
        state.value = game()
        waitForIdle()
        val along = yardsAlong(FREE_TIMER_GROW_MILLIS)
        assertEquals(emptyList(), along.first())
        assertTrue(along.indexOfFirst { it == listOf(1, 2, 3) } > 1, "Never grew, or there at once: $along")
        assertEquals(listOf(1, 2, 3), along.last())
    }

    @Test
    fun `its face is filled in its player's colour - never gold`() = uiTest {
        show(game())
        assertEquals(listOf(1, 2, 3).map { PlayerColour.defaultFor(it).color }, listOf(1, 2, 3).map { faceAt(it) })
    }

    @Test
    fun `never with No Free Release`() = uiTest {
        show(game(setOf(HouseRule.NO_PITY_RELEASE)))
        assertEquals(emptyList(), yardsShown())
    }

    @Test
    fun `it shrinks away as the roll ending the 5th turn is shown - the pawn then coming out free - not before`() = uiTest {
        val fifth = game().let { it.copy(players = it.players.mapIndexed { i, side -> if (i == 1) side.copy(turns = 4) else side }) }
        val shown = mutableStateOf(true)
        val state = show(fifth, shown)
        shown.value = false
        state.value = LudoEngine.applyRoll(fifth, 1)
        waitForIdle()
        repeat(10) { mainClock.advanceTimeByFrame() }
        assertEquals(listOf(1, 2, 3), yardsShown())
        shown.value = true
        waitForIdle()
        val along = yardsAlong(FREE_TIMER_SHRINK_MILLIS)
        assertEquals(listOf(1, 2, 3), along.first())
        assertTrue(along.indexOfFirst { it == listOf(2, 3) } > 1, "Never shrank away, or gone at once: $along")
        assertEquals(listOf(2, 3), along.last())
    }

    @Test
    fun `it shrinks away as a roll brings out a pawn - once the roll is shown - not before`() = uiTest {
        val shown = mutableStateOf(true)
        val state = show(game(), shown)
        shown.value = false
        state.value = LudoEngine.applyRoll(game(), 6)
        waitForIdle()
        repeat(10) { mainClock.advanceTimeByFrame() }
        assertEquals(listOf(1, 2, 3), yardsShown())
        shown.value = true
        waitForIdle()
        val along = yardsAlong(FREE_TIMER_SHRINK_MILLIS)
        assertEquals(listOf(1, 2, 3), along.first())
        assertTrue(along.indexOfFirst { it == listOf(2, 3) } > 1, "Never shrank away, or gone at once: $along")
        assertEquals(listOf(2, 3), along.last())
    }

    @Test
    fun `its face sweeps to the turns left - not at once`() = uiTest {
        // Green's from 4 turns left to 3: the face's low left, filled at 4, is ink at 3.
        fun GameState.greenTurns(turns: Int) = copy(players = players.mapIndexed { i, side -> if (i == 1) side.copy(turns = turns) else side })
        val green = PlayerColour.defaultFor(1).color
        val state = show(game().greenTurns(1))
        assertEquals(green, faceAt(1))
        state.value = game().greenTurns(2)
        val along = List((FREE_TIMER_MILLIS + 100) / FRAME) { faceAt(1).also { mainClock.advanceTimeByFrame() } }
        assertEquals(green, along.first())
        assertTrue(along.indexOfFirst { it == BoardInk } > 1, "Never swept, or swept at once: $along")
        assertEquals(BoardInk, along.last())
    }

    private fun ComposeUiTest.show(start: GameState, actionShown: MutableState<Boolean> = mutableStateOf(true)): MutableState<GameState> {
        val state = mutableStateOf(start)
        mainClock.autoAdvance = false
        setContent {
            LudoPlusTheme {
                LudoBoard(state.value, List(4) { PlayerColour.defaultFor(it) }, emptyList(), {}, Modifier.size(330.dp).testTag(BOARD), actionShown = actionShown.value)
            }
        }
        mainClock.advanceTimeByFrame()
        return state
    }

    /** The seats whose yards show the stopwatch ([yardsShown]) each frame for [millis], and a little after. */
    private fun ComposeUiTest.yardsAlong(millis: Int): List<List<Int>> = List((millis + 100) / FRAME) { yardsShown().also { mainClock.advanceTimeByFrame() } }

    /** The seats whose yards show the stopwatch: its face, ink or the player's colour of turns left, where the yard's court is ivory. */
    private fun ComposeUiTest.yardsShown(): List<Int> = (0..3).filter { seat -> faceAt(seat) in setOf(BoardInk, PlayerColour.defaultFor(seat).color) }

    /** The colour of the stopwatch's face on [seat]'s yard, low on its left. */
    private fun ComposeUiTest.faceAt(seat: Int): Color {
        val pixels = onNodeWithTag(BOARD).captureToImage().toPixelMap()
        val unit = pixels.width / ClassicBoardLayout.size
        val badge = ClassicBoardLayout.yardLoneBadge(seat, 4)
        val at = (badge.centre + Offset(-0.5f, 0.2f) * yardBadgeRadius(badge)) * unit
        return pixels[at.x.toInt(), at.y.toInt()]
    }
}
