package net.zodac.ludoplus.ui.game

import androidx.compose.runtime.mutableFloatStateOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Each stopwatch as it's drawn over a change: its face's sweep, and its growing into view and shrinking away. */
class FreeTimerFacesTest {

    private fun faces(from: List<Int?>, now: List<Int?>) = FreeTimerFaces(from, now, total = 5, millis = mutableFloatStateOf(0f))

    @Test
    fun `one going shrinks away - its face sweeping from its turns to 0 - its count the turns it had`() {
        val faces = faces(from = listOf(null, 1, 3), now = listOf(null, null, null))
        assertEquals(1, faces.shown(1))
        assertEquals(3, faces.shown(2))
        assertEquals(0.2f, faces.filled(1, 0f))
        assertEquals(0.6f, faces.filled(2, 0f))
        assertEquals(1f, faces.scale(2, 0f))
        val half = FREE_TIMER_SHRINK_MILLIS / 2f
        assertTrue(faces.filled(2, half) in 0f..0.6f && faces.filled(2, half) < 0.6f)
        assertTrue(faces.scale(2, half) in 0.5f..1f, "Slow at first, so it's there until the pawn out free lands: ${faces.scale(2, half)}")
        val end = FREE_TIMER_SHRINK_MILLIS.toFloat()
        assertEquals(0f, faces.filled(2, end))
        assertEquals(0f, faces.scale(2, end))
    }

    @Test
    fun `one coming grows into view - full from the start - and one staying sweeps to its turns left`() {
        val faces = faces(from = listOf(null, null, 4), now = listOf(null, 5, 3))
        assertEquals(0f, faces.scale(1, 0f))
        assertEquals(1f, faces.filled(1, 0f))
        assertEquals(1f, faces.scale(1, FREE_TIMER_GROW_MILLIS.toFloat()))
        assertEquals(1f, faces.scale(2, 0f))
        assertEquals(0.8f, faces.filled(2, 0f))
        assertEquals(0.6f, faces.filled(2, FREE_TIMER_MILLIS.toFloat()))
    }

    @Test
    fun `it shrinks away over the pause before a move made for the player - and the free pawn's hop out`() {
        assertEquals(GamePacing.THINK_MILLIS.toInt() + PAWN_STEP_MILLIS, FREE_TIMER_SHRINK_MILLIS)
    }
}
