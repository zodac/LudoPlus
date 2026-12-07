package net.zodac.ludoplus.ui.game

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import net.zodac.ludoplus.data.settings.AnimationLevel
import net.zodac.ludoplus.data.settings.FrameRate
import net.zodac.ludoplus.data.settings.MotionGroup
import net.zodac.ludoplus.data.settings.MotionSettings
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.model.PowerUp
import net.zodac.ludoplus.ui.common.LocalMotionSettings
import net.zodac.ludoplus.ui.theme.LudoPlusTheme
import net.zodac.ludoplus.ui.theme.color

private const val BOARD = "board"
private const val Y = -1
private const val FRAME = 16

/** The power-ups in force for a player, on their yard: Double while their rolls count double, and Call Up while they have any banked. */
class YardPowerUpTest : UiTest() {

    private fun game(vararg doubledRolls: Int, powerUps: Map<Int, PowerUp> = emptyMap()): GameState {
        val new = GameState.new(GameMode.CHAOS, 4)
        return new.copy(
            current = 0,
            powerUps = powerUps,
            // None to come while a test plays.
            turnsToPowerUp = 5,
            players = new.players.mapIndexed { i, side -> side.copy(pawns = listOf(1, Y, Y, Y), doubledRolls = doubledRolls.getOrElse(i) { 0 }) },
        )
    }

    private fun GameState.banking(vararg callUps: Int) = copy(players = players.mapIndexed { i, side -> side.copy(callUps = callUps[i]) })

    @Test
    fun `Double is on the yards of those with rolls left to count double - and only theirs`() = uiTest {
        val state = show(game(0, 2, 0, 1))
        assertEquals(listOf(1, 3), yardsShown())
        state.value = game(3, 0, 0, 1)
        assertEquals(listOf(0, 3), frames(5 * FRAME).last())
    }

    @Test
    fun `Double comes as the pawn lands on the Double - not before`() = uiTest {
        val rolled = LudoEngine.applyRoll(game(powerUps = mapOf(3 to PowerUp.DOUBLE)), 2)
        val state = show(rolled)
        state.value = LudoEngine.move(rolled, 0)
        val along = frames(2 * PAWN_STEP_MILLIS + 100)
        assertTrue(along.indexOfFirst { it.isNotEmpty() } * FRAME >= 2 * PAWN_STEP_MILLIS - FRAME, "Too soon: $along")
        assertEquals(listOf(0), along.last())
    }

    @Test
    fun `Double stays while the pawn its last doubled roll moves is on its way`() = uiTest {
        val rolled = LudoEngine.applyRoll(game(1), 2)
        val state = show(rolled)
        state.value = LudoEngine.move(rolled, 0)
        val along = frames(4 * PAWN_STEP_MILLIS + 100)
        assertTrue(along.indexOfFirst { it.isEmpty() } * FRAME >= 4 * PAWN_STEP_MILLIS - FRAME, "Too soon: $along")
        assertEquals(emptyList(), along.last())
    }

    @Test
    fun `Call Up is on the yards of those with any banked - in a place of its own`() = uiTest {
        show(game(0, 2, 0, 1).banking(0, 1, 5, 0))
        assertEquals(listOf(1, 2), yardsShown(PowerUp.CALL_UP))
        assertEquals(listOf(1, 3), yardsShown())
    }

    @Test
    fun `one power-up in force is in the middle of its yard - and two share it - Double first`() = uiTest {
        val state = show(game(2, 0, 1).banking(0, 3, 1, 0))
        for (seat in 0..2) assertTrue(ClassicBoardLayout.yardLoneBadge(seat, 4).centre == ClassicBoardLayout.loneYardSpot(seat))
        // No bigger alone than one of two: clear just past a paired one's edge.
        for (seat in 0..1) assertTrue(isClearBelow(lone(seat)), "Seat $seat's is bigger alone")
        assertTrue(isDrawnAt(PowerUp.DOUBLE, lone(0)))
        assertTrue(isDrawnAt(PowerUp.CALL_UP, lone(1)))
        assertTrue(isDrawnAt(PowerUp.DOUBLE, pair(2)[0]))
        assertTrue(isDrawnAt(PowerUp.CALL_UP, pair(2)[1]))
        // A second one moves the first aside.
        state.value = game(2).banking(1, 0, 0, 0)
        frames(BADGE_ROOM_MILLIS + 5 * FRAME)
        assertTrue(isDrawnAt(PowerUp.DOUBLE, pair(0)[0]))
        assertTrue(isDrawnAt(PowerUp.CALL_UP, pair(0)[1]))
        assertTrue(!isDrawnAt(PowerUp.DOUBLE, lone(0)) && !isDrawnAt(PowerUp.CALL_UP, lone(0)))
        // And back to the middle as it goes.
        state.value = game().banking(1, 0, 0, 0)
        frames(BADGE_ROOM_MILLIS + 5 * FRAME)
        assertTrue(isDrawnAt(PowerUp.CALL_UP, lone(0)))
        assertTrue(!isDrawnAt(PowerUp.CALL_UP, pair(0)[1]))
    }

    @Test
    fun `a lone power-up moves aside for a second - then the second grows into its place`() = uiTest {
        val state = show(game(2))
        state.value = game(2).banking(1, 0, 0, 0)
        val along = List(BADGE_ROOM_MILLIS / FRAME + 5) {
            (doubleAcross(0) to isDrawnAt(PowerUp.CALL_UP, pair(0)[1])).also { mainClock.advanceTimeByFrame() }
        }
        val xs = along.map { it.first }
        val (from, to) = lone(0).centre.x to pair(0)[0].centre.x
        assertEquals(from, xs.first(), 0.05f, "Not from the middle: $xs")
        assertEquals(to, xs.last(), 0.05f, "Not aside: $xs")
        assertTrue(xs.any { it < from - 0.1f && it > to + 0.1f }, "Jumped: $xs")
        assertTrue(xs.zipWithNext().all { (a, b) -> b <= a + 0.01f }, "Went back: $xs")
        // The Call Up comes only once the Double is aside, and is in its place at the end.
        val aside = xs.indexOfFirst { it <= to + 0.05f }
        val comes = along.indexOfFirst { it.second }
        assertTrue(comes >= aside, "Came before there was room: $along")
        assertTrue(along.last().second, "Never came: $along")
    }

    @Test
    fun `one of two shrinks away - then the other moves back to the middle`() = uiTest {
        val state = show(game(2).banking(1, 0, 0, 0))
        state.value = game(2)
        val along = List(BADGE_ROOM_MILLIS / FRAME + 5) {
            (doubleAcross(0) to isDrawnAt(PowerUp.CALL_UP, pair(0)[1])).also { mainClock.advanceTimeByFrame() }
        }
        val xs = along.map { it.first }
        val (from, to) = pair(0)[0].centre.x to lone(0).centre.x
        assertTrue(along.first().second, "The Call Up went at once: $along")
        assertEquals(from, xs.first(), 0.05f, "Not from its place of two: $xs")
        assertEquals(to, xs.last(), 0.05f, "Not back in the middle: $xs")
        assertTrue(xs.any { it > from + 0.1f && it < to - 0.1f }, "Jumped: $xs")
        assertTrue(xs.zipWithNext().all { (a, b) -> b >= a - 0.01f }, "Went back: $xs")
        // The Double moves only once the Call Up has gone.
        val gone = along.indexOfFirst { !it.second }
        val moves = xs.indexOfFirst { it > from + 0.05f }
        assertTrue(gone in 1..moves, "Moved before the Call Up went: $along")
        assertTrue(along.drop(gone).none { it.second }, "The Call Up came back: $along")
    }

    @Test
    fun `power-ups move between one and two at once with pawn moves off`() = uiTest {
        val state = show(game(2), AnimationLevel.default.motion.with(MotionGroup.PAWN_MOVE, FrameRate.OFF))
        state.value = game(2).banking(1, 0, 0, 0)
        frames(2 * FRAME)
        assertTrue(isDrawnAt(PowerUp.DOUBLE, pair(0)[0]))
        assertTrue(isDrawnAt(PowerUp.CALL_UP, pair(0)[1]))
        state.value = game(2)
        frames(2 * FRAME)
        assertTrue(isDrawnAt(PowerUp.DOUBLE, lone(0)))
        assertTrue(!isDrawnAt(PowerUp.CALL_UP, pair(0)[1]))
    }

    @Test
    fun `Call Up stays till the pawn it brings back out is out`() = uiTest {
        // Red's pawn takes green's on square 3 (42 from its start).
        val start = game().banking(0, 1, 0, 0)
        val rolled = LudoEngine.applyRoll(start.copy(players = start.players.mapIndexed { i, side -> if (i == 1) side.copy(pawns = listOf(42, Y, Y, Y)) else side }), 2)
        val state = show(rolled)
        state.value = LudoEngine.move(rolled, 0)
        assertEquals(0, state.value.players[1].callUps)
        val length = 2 * PAWN_STEP_MILLIS + CAPTURE_FLIGHT_MILLIS + RECALL_MILLIS
        val along = frames(length + 100, PowerUp.CALL_UP)
        val shown = along.dropLastWhile { it.isEmpty() }
        assertTrue(shown.size * FRAME >= length - FRAME, "Too soon: $along")
        // There all along, but for the moment the captured pawn flies over it.
        assertTrue(shown.count { it.isEmpty() } * FRAME <= CAPTURE_FLIGHT_MILLIS / 4, "Gone and back: $along")
        assertEquals(emptyList(), along.last())
    }

    @Test
    fun `the power-up that replaces one taken shows as the pawn that took it lands - not before`() = uiTest {
        // One of each other kind, so only Shield's is replaced.
        val others = (PowerUp.entries - PowerUp.SHIELD).withIndex().associate { (i, kind) -> 40 + i to kind }
        val rolled = LudoEngine.applyRoll(game(powerUps = others + (3 to PowerUp.SHIELD)), 2)
        val state = show(rolled)
        state.value = LudoEngine.move(rolled, 0)
        val square = (state.value.powerUps.keys - others.keys).single()
        val along = List((2 * PAWN_STEP_MILLIS + 100) / FRAME) { isDrawn(PowerUp.SHIELD, square).also { mainClock.advanceTimeByFrame() } }
        assertTrue(along.indexOf(true) * FRAME >= 2 * PAWN_STEP_MILLIS - FRAME, "Too soon: $along")
        assertTrue(along.last(), "Never shown")
    }

    /** Whether [powerUp] is drawn on track [square]: its colour under its symbol. */
    private fun ComposeUiTest.isDrawn(powerUp: PowerUp, square: Int): Boolean {
        val pixels = onNodeWithTag(BOARD).captureToImage().toPixelMap()
        val at = (ClassicBoardLayout.trackSquare(square).centre + Offset(0f, POWER_UP_RADIUS * 0.72f)) * (pixels.width / ClassicBoardLayout.size)
        return pixels[at.x.toInt(), at.y.toInt()] == powerUp.color
    }

    private fun ComposeUiTest.show(start: GameState, motion: MotionSettings = AnimationLevel.default.motion): MutableState<GameState> {
        val state = mutableStateOf(start)
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalMotionSettings provides motion) {
                LudoPlusTheme {
                    LudoBoard(state.value, List(4) { PlayerColour.defaultFor(it) }, emptyList(), {}, Modifier.size(330.dp).testTag(BOARD))
                }
            }
        }
        mainClock.advanceTimeByFrame()
        yardsShown()
        return state
    }

    /** The yards [powerUp] is on, on each frame of the next [millis]. */
    private fun ComposeUiTest.frames(millis: Int, powerUp: PowerUp = PowerUp.DOUBLE): List<List<Int>> = List(millis / FRAME) {
        // Drawn each frame, as a screen is: the move's clock starts on its first drawn frame.
        yardsShown(powerUp).also { mainClock.advanceTimeByFrame() }
    }

    private fun lone(seat: Int) = YardBadge(ClassicBoardLayout.yardLoneBadge(seat, 4).centre, pair(seat).first().room)

    private fun pair(seat: Int) = ClassicBoardLayout.yardBadges(seat, 4)

    /** The seats whose yards [powerUp] is drawn on, alone in its middle or in its place of two. */
    private fun ComposeUiTest.yardsShown(powerUp: PowerUp = PowerUp.DOUBLE): List<Int> =
        (0..3).filter { isDrawnAt(powerUp, lone(it)) || isDrawnAt(powerUp, pair(it)[if (powerUp == PowerUp.DOUBLE) 0 else 1]) }

    /** Whether the board's yard court shows just below where a power-up's edge is at [badge], nothing of it drawn there. */
    private fun ComposeUiTest.isClearBelow(badge: YardBadge): Boolean {
        val pixels = onNodeWithTag(BOARD).captureToImage().toPixelMap()
        val unit = pixels.width / ClassicBoardLayout.size
        val near = (badge.centre + Offset(yardBadgeRadius(badge) * 1.25f, 0f)) * unit
        val below = (badge.centre + Offset(0f, yardBadgeRadius(badge) * 1.25f)) * unit
        // The hexagon's point is straight down, its flat sides left and right: beside it is the court, so below it is too, if clear.
        return pixels[below.x.toInt(), below.y.toInt()] == pixels[near.x.toInt(), near.y.toInt()]
    }

    /** Where across [seat]'s yard its Double is, in squares: halfway between the first and last of its colour, along the row its colour is tested on. */
    private fun ComposeUiTest.doubleAcross(seat: Int): Float {
        val pixels = onNodeWithTag(BOARD).captureToImage().toPixelMap()
        val unit = pixels.width / ClassicBoardLayout.size
        val badge = lone(seat)
        val y = ((badge.centre.y + yardBadgeRadius(badge) * 0.72f) * unit).toInt()
        val court = (0..<(6 * unit).toInt()).filter { pixels[it, y] == PowerUp.DOUBLE.color }
        return (court.first() + court.last()) / 2f / unit
    }

    /** Whether [powerUp] is drawn at [badge]: its colour under its symbol. */
    private fun ComposeUiTest.isDrawnAt(powerUp: PowerUp, badge: YardBadge): Boolean {
        val pixels = onNodeWithTag(BOARD).captureToImage().toPixelMap()
        val at = (badge.centre + Offset(0f, yardBadgeRadius(badge) * 0.72f)) * (pixels.width / ClassicBoardLayout.size)
        return pixels[at.x.toInt(), at.y.toInt()] == powerUp.color
    }
}
