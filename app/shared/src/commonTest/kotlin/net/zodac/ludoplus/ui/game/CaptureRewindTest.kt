package net.zodac.ludoplus.ui.game

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import net.zodac.ludoplus.data.settings.CaptureAnimation
import net.zodac.ludoplus.game.GameEvent
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.GhostMove
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.game.PawnRef
import net.zodac.ludoplus.model.GameMode

private const val Y = -1

/** A captured pawn that rewinds ([CaptureAnimation.REWIND]): back along the track, sped up, then into its yard. */
class CaptureRewindTest {

    /** Red, on 18, takes Green's pawn on Green's 7 (the tile 20 is to Red) with a roll of 2. */
    private fun capture(): GameState {
        val new = GameState.new(GameMode.CLASSIC, 4)
        val before = new.copy(
            current = 0,
            players = new.players.mapIndexed { i, side -> side.copy(pawns = listOf(if (i == 0) 18 else if (i == 1) 7 else Y, Y, Y, Y)) },
        )
        return LudoEngine.move(LudoEngine.applyRoll(before, 2), 0)
    }

    @Test
    fun `a captured pawn's tiles are its own progress where it was taken`() {
        val after = capture()
        val moved = after.lastEvent as GameEvent.Moved
        assertEquals(listOf(PawnRef(1, 0)), moved.allCaptures)
        assertEquals(mapOf(PawnRef(1, 0) to 7), captureTiles(after, moved))
    }

    @Test
    fun `a rewind takes a quarter of a hop a tile - then its way into the yard - and bounce keeps the throw`() {
        val after = capture()
        val moved = after.lastEvent as GameEvent.Moved
        assertEquals(PAWN_STEP_MILLIS / 4, REWIND_STEP_MILLIS)
        assertEquals(7 * REWIND_STEP_MILLIS + REWIND_YARD_MILLIS, rewindMillis(7))
        assertEquals(CaptureFlights(), CaptureFlights.of(after, CaptureAnimation.BOUNCE))
        assertEquals(rewindMillis(7), CaptureFlights.of(after, CaptureAnimation.REWIND).move)

        // A CPU waits for the move's hops, then the rewind; with captures bouncing, the throw, as ever.
        val think = GamePacing.THINK_MILLIS
        assertEquals(think + 2 * PAWN_STEP_MILLIS + rewindMillis(7), GamePacing(captureAnimation = CaptureAnimation.REWIND).waitAfter(after))
        assertEquals(think + 2 * PAWN_STEP_MILLIS + CAPTURE_FLIGHT_MILLIS, GamePacing().waitAfter(after))
        // Nothing to wait for with pawns not animated, however captures go back.
        assertEquals(0L, GamePacing(pawnsAnimated = false, captureAnimation = CaptureAnimation.REWIND).actionMillis(after))

        // The step as it lands in its yard comes when the rewind ends.
        val landed = 2L * PAWN_STEP_MILLIS
        assertEquals(
            listOf(PAWN_STEP_MILLIS.toLong() to MoveSound.STEP, landed to MoveSound.CAPTURE, landed + rewindMillis(7) to MoveSound.STEP),
            moveSoundCues(moved.move, after.board.homeProgress, animated = true, flightMillis = rewindMillis(7)),
        )
    }

    @Test
    fun `a pawn from further round rewinds faster - its run never longer than the most`() {
        assertEquals(0, rewindRunMillis(0))
        assertEquals(REWIND_RUN_MAX_MILLIS, rewindRunMillis(REWIND_RUN_MAX_MILLIS / REWIND_STEP_MILLIS))
        assertEquals(REWIND_RUN_MAX_MILLIS, rewindRunMillis(100))
        assertEquals(REWIND_RUN_MAX_MILLIS + REWIND_YARD_MILLIS, rewindMillis(100))
    }

    @Test
    fun `a ghost's catch rewinds from the ghost's tile - as long as its longest`() {
        val after = capture()
        // A ghost from Red's 22 back 2, to the tile Green's pawn was on.
        val ghost = GhostMove(0, from = 22, steps = -2, caught = listOf(PawnRef(1, 0)))
        assertEquals(mapOf(PawnRef(1, 0) to 7), ghostCatchTiles(after, ghost))
        assertEquals(rewindMillis(7), CaptureFlights.of(after.copy(ghostMove = ghost), CaptureAnimation.REWIND).ghost)
        assertEquals(CAPTURE_FLIGHT_MILLIS, CaptureFlights.of(after.copy(ghostMove = ghost), CaptureAnimation.BOUNCE).ghost)
        assertEquals(2 * GHOST_STEP_MILLIS + rewindMillis(7), ghostMillis(ghost, rewindMillis(7)))
    }

    @Test
    fun `a rewinding pawn runs back tile by tile to its start - then into its yard spot`() {
        // Taken on the first, three tiles to its start tile (the fourth), and its yard spot last.
        val route = listOf(Offset(10f, 0f), Offset(9f, 0f), Offset(8f, 0f), Offset(7f, 0f), Offset(0f, 5f))
        val rewind = Rewind(route, fromRadius = 0.24f, toRadius = 0.5f)
        assertEquals(3, rewind.tiles)
        assertEquals(rewindRunMillis(3), rewind.runMillis)

        assertEquals(route[0] to 0.24f, rewind.pose(0f))
        assertEquals(route[3] to PAWN_RADIUS, rewind.pose(rewind.runMillis.toFloat()))
        assertEquals(route[4] to 0.5f, rewind.pose(rewindMillis(3).toFloat()))
        assertEquals(route[4] to 0.5f, rewind.pose(rewindMillis(3) + 500f))

        // Along the track, never forward, until it reaches its start tile.
        val along = (0..rewind.runMillis step 5).map { rewind.pose(it.toFloat()).first }
        assertTrue(along.all { it.y == 0f && it.x in 7f..10f }, "Off the track: $along")
        assertTrue(along.zipWithNext().all { (a, b) -> b.x <= a.x }, "Went forward: $along")
    }

    @Test
    fun `one taken on its own start tile goes straight into its yard`() {
        val rewind = Rewind(listOf(Offset(7f, 0f), Offset(0f, 5f)), fromRadius = PAWN_RADIUS, toRadius = 0.5f)
        assertEquals(0, rewind.tiles)
        assertEquals(Offset(7f, 0f) to PAWN_RADIUS, rewind.pose(0f))
        assertEquals(Offset(0f, 5f) to 0.5f, rewind.pose(REWIND_YARD_MILLIS.toFloat()))
    }
}
