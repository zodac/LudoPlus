package net.zodac.ludoplus.ui.game

import androidx.compose.foundation.layout.size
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
import kotlin.test.assertNotEquals
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PawnPosition.Companion.OUT_PROGRESS
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

private const val BOARD = "board"
private const val FRAME = 16
private const val O = OUT_PROGRESS

/** Survival's yard tally: a pawn knocked out greys its spot and is crossed through on it once it's back there, not before. */
class FallenSpotTest : UiTest() {

    @Test
    fun `a pawn knocked out keeps its spot's colour until it lands on it - then the spot greys and the pawn is crossed through`() = uiTest {
        val new = GameState.new(GameMode.SURVIVAL, 4, first = 0)
        // Red's pawn on 1 rolls a 3 onto green's on 43, the same tile; the rest are well away.
        val pawns = listOf(listOf(1, O, O, O, O, O), listOf(43, 30, 31, 32, 33, 34), listOf(20, O, O, O, O, O), listOf(20, O, O, O, O, O))
        val rolled = LudoEngine.applyRoll(new.copy(current = 0, players = new.players.mapIndexed { i, side -> side.copy(pawns = pawns[i]) }), 3)
        val moved = LudoEngine.move(rolled, 0)
        assertEquals(O, moved.players[1].pawns[0], "Green's pawn knocked out")

        val state = mutableStateOf(rolled)
        mainClock.autoAdvance = false
        setContent {
            LudoPlusTheme {
                LudoBoard(state.value, List(4) { PlayerColour.defaultFor(it) }, emptyList(), {}, Modifier.size(330.dp).testTag(BOARD))
            }
        }
        mainClock.advanceTimeByFrame()
        val layout = BoardLayout.of(rolled.board)
        val seat = rolled.players[1].seat
        // Inside the spot's edge, outside the pawn drawn on it.
        val point = layout.yardSpotOf(seat, 0, 6) + Offset(0f, -layout.yardSpotRadiusOf(6) * 0.86f)
        fun spot(): Color = pixelAt(point / layout.size)
        val before = spot()

        state.value = moved
        // Drawn each frame, as a screen is: the move's clock starts on its first drawn frame. The hops, then most of the flight back.
        val along = List((3 * PAWN_STEP_MILLIS + CAPTURE_FLIGHT_MILLIS - 100) / FRAME) { spot().also { mainClock.advanceTimeByFrame() } }
        assertEquals(List(along.size) { before }, along, "On its way back: the spot as it was")

        repeat(1000 / FRAME) { spot().also { mainClock.advanceTimeByFrame() } }
        assertNotEquals(before, spot(), "Back: the spot grey")
    }

    private fun ComposeUiTest.pixelAt(share: Offset): Color {
        val pixels = onNodeWithTag(BOARD).captureToImage().toPixelMap()
        return pixels[(share.x * pixels.width).toInt(), (share.y * pixels.height).toInt()]
    }
}
