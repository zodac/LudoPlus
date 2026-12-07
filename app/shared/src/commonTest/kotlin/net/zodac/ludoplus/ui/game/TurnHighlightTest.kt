package net.zodac.ludoplus.ui.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.TurnPhase
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PawnPosition.Companion.OUT_PROGRESS
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.ui.theme.BoardEmptySeat
import net.zodac.ludoplus.ui.theme.GoldAccent
import net.zodac.ludoplus.ui.theme.LeaderboardBronze
import net.zodac.ludoplus.ui.theme.LeaderboardSilver
import net.zodac.ludoplus.ui.theme.LudoPlusTheme
import net.zodac.ludoplus.ui.theme.color

private const val ART = "art"

class TurnHighlightTest : UiTest() {

    @Test
    fun `the yard of the player whose turn it is has a white ring round its inside edge, until the game is over`() = uiTest {
        val red = PlayerColour.defaultFor(0).color
        var state by mutableStateOf(GameState.new(GameMode.CLASSIC, 4, first = 0))
        var held by mutableStateOf<Int?>(null)
        compose.setContent {
            LudoPlusTheme {
                LudoBoard(state, List(4) { PlayerColour.defaultFor(it) }, emptyList(), {}, Modifier.size(300.dp).testTag(ART), turn = held ?: state.current)
            }
        }
        // Red's yard is the bottom-left six squares; this point is a tenth of a square in from its left edge.
        fun redYardEdge(): Color = pixel(0.1f / 15, 12f / 15)

        assertClose(Color.White, redYardEdge(), "Red's turn: the ring")
        state = state.copy(current = 1)
        assertClose(red, redYardEdge(), "Another's turn: red's yard as it is")
        held = 0
        assertClose(Color.White, redYardEdge(), "Another's turn, red's move not yet shown: the ring")
        held = null
        state = state.copy(current = 0, phase = TurnPhase.Finished)
        assertClose(red, redYardEdge(), "Game over: no ring")
    }

    @Test
    fun `a finished game's last move keeps the turn's ring until the game is shown as over`() = uiTest {
        val red = PlayerColour.defaultFor(0).color
        val finished = GameState.new(GameMode.CLASSIC, 4, first = 0).copy(phase = TurnPhase.Finished)
        var over by mutableStateOf(false)
        compose.setContent {
            LudoPlusTheme {
                LudoBoard(finished, List(4) { PlayerColour.defaultFor(it) }, emptyList(), {}, Modifier.size(300.dp).testTag(ART), turn = 0, over = over)
            }
        }
        fun redYardEdge(): Color = pixel(0.1f / 15, 12f / 15)

        assertClose(Color.White, redYardEdge(), "The last move playing out: the ring")
        over = true
        assertClose(red, redYardEdge(), "Shown as over: no ring")
    }

    @Test
    fun `a knocked-out player's yard fades most of the way to grey - some of its colour kept - once the move has played out`() = uiTest {
        val red = PlayerColour.defaultFor(0).color
        val new = GameState.new(GameMode.SURVIVAL, 4, first = 1)
        val out = new.copy(players = new.players.mapIndexed { i, it -> if (i == 0) it.copy(pawns = List(6) { OUT_PROGRESS }) else it }, knockedOut = listOf(0))
        var state by mutableStateOf(new)
        compose.setContent {
            LudoPlusTheme {
                LudoBoard(state, List(4) { PlayerColour.defaultFor(it) }, emptyList(), {}, Modifier.size(300.dp).testTag(ART))
            }
        }
        fun redYardEdge(): Color = pixel(0.1f / 15, 12f / 15)

        assertClose(red, redYardEdge(), "In the game: red's yard as it is")
        state = out
        val faded = redYardEdge()
        assertClose(lerp(red, BoardEmptySeat, 0.75f), faded, "Knocked out: faded")
        assertTrue(faded.red - faded.blue > 0.05f, "Still reddish, was $faded")
    }

    @Test
    fun `a player with every pawn home has their yard faded as if knocked out - their place in its middle - gold - silver - bronze - then ivory`() = uiTest {
        val red = PlayerColour.defaultFor(0).color
        val new = GameState.new(GameMode.CLASSIC, 4, first = 3)
        val home = new.board.homeProgress
        var state by mutableStateOf(new)
        compose.setContent {
            LudoPlusTheme {
                LudoBoard(state, List(4) { PlayerColour.defaultFor(it) }, emptyList(), {}, Modifier.size(300.dp).testTag(ART))
            }
        }
        fun redYardEdge(): Color = pixel(0.1f / 15, 12f / 15)
        // Each seat's yard, by its top-left square: red's bottom-left, then clockwise.
        val yards = listOf(0 to 9, 0 to 0, 9 to 0, 9 to 9)

        fun finished(vararg order: Int) = new.copy(
            players = new.players.mapIndexed { i, it -> if (i in order) it.copy(pawns = List(4) { home }) else it },
            finishingOrder = order.toList(),
        )

        assertTrue(yards.all { (column, row) -> count(GoldAccent, column, row) == 0 }, "Nobody home: no place shown")
        fun blueYard() = listOf(GoldAccent, LeaderboardSilver, LeaderboardBronze).map { count(it, 9, 9) }
        val racing = blueYard()
        state = finished(0)
        assertClose(lerp(red, BoardEmptySeat, 0.75f), redYardEdge(), "Red home: faded as if knocked out")
        assertTrue(count(GoldAccent, 0, 9) > 50, "Red's yard: 1st in gold")
        state = finished(0, 2, 1)
        assertTrue(count(LeaderboardSilver, 9, 0) > 50, "Yellow's yard: 2nd in silver")
        assertTrue(count(LeaderboardBronze, 0, 0) > 50, "Green's yard: 3rd in bronze")
        assertEquals(racing, blueYard(), "Blue, still racing: no place")
        assertClose(PlayerColour.defaultFor(3).color, pixel(14.5f / 15, 12f / 15), "Blue, still racing: not faded")
    }

    @Test
    fun `the die is ringed in the turn's colour - in full while it can be rolled, faintly the rest of the turn`() = uiTest {
        val green = PlayerColour.defaultFor(1).color
        var canRoll by mutableStateOf(true)
        var turnRing by mutableStateOf(true)
        compose.setContent {
            LudoPlusTheme {
                Box(Modifier.background(Color.Black).testTag(ART)) {
                    GameDie(value = 4, roll = null, canRoll = canRoll, onRoll = {}, ringColour = green, turnRing = turnRing, modifier = Modifier.size(64.dp))
                }
            }
        }
        // Halfway down the ring's left side.
        fun ring(): Color = pixel(1.5f / 64, 0.5f)

        assertClose(green, ring(), "Rollable: the ring in full")
        canRoll = false
        val faint = ring()
        assertTrue(faint.green in 0.15f..green.green - 0.2f, "Not rollable: a faint ring, was $faint")
        turnRing = false
        assertClose(Color.Black, ring(), "No turn ring: none")
    }

    @Test
    fun `before the first roll the die is an empty slot - the table seen through it, ringed faintly in white`() = uiTest {
        val table = Color(0xFF2050A0)
        var value by mutableStateOf<Int?>(null)
        compose.setContent {
            LudoPlusTheme {
                Box(Modifier.background(table).testTag(ART)) {
                    GameDie(value = value, roll = null, canRoll = false, onRoll = {}, modifier = Modifier.size(64.dp))
                }
            }
        }
        // The slot sits 5dp in from the art's edge; its ring is 2dp wide.
        fun slotRing(): Color = pixel(6f / 64, 0.5f)

        assertClose(table, pixel(0.5f, 0.5f), "No roll yet: the table in the middle")
        val ring = slotRing()
        assertTrue(ring.red > table.red + 0.2f && ring.green > table.green + 0.2f, "No roll yet: a light ring, was $ring")
        value = 4
        val middle = pixel(0.5f, 0.5f)
        assertTrue(middle.red > 0.8f && middle.green > 0.8f, "Rolled: the die's face in the middle, was $middle")
    }

    /** The colour at ([x], [y]), each a share of the art's width and height. */
    private fun ComposeUiTest.pixel(x: Float, y: Float): Color {
        val map = compose.onNodeWithTag(ART).captureToImage().toPixelMap()
        return map[(x * map.width).toInt(), (y * map.height).toInt()]
    }

    /** How many pixels of the six-square yard whose top-left square is ([column], [row]) are within a little of [colour]. */
    private fun ComposeUiTest.count(colour: Color, column: Int, row: Int): Int {
        val map = compose.onNodeWithTag(ART).captureToImage().toPixelMap()
        val square = map.width / 15f
        var found = 0
        for (x in (column * square).toInt()..<((column + 6) * square).toInt()) {
            for (y in (row * square).toInt()..<((row + 6) * square).toInt()) {
                val pixel = map[x, y]
                if (abs(colour.red - pixel.red) < 0.03f && abs(colour.green - pixel.green) < 0.03f && abs(colour.blue - pixel.blue) < 0.03f) found++
            }
        }
        return found
    }

    private fun assertClose(expected: Color, actual: Color, message: String) {
        val close = abs(expected.red - actual.red) < 0.04f && abs(expected.green - actual.green) < 0.04f && abs(expected.blue - actual.blue) < 0.04f
        assertTrue(close, "$message: expected $expected, was $actual")
    }
}
