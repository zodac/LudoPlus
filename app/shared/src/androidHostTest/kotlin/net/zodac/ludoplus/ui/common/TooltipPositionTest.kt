package net.zodac.ludoplus.ui.common

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertEquals

/** [TooltipPosition] puts a tooltip by its anchor, and keeps it clear of the window's edges. */
class TooltipPositionTest {
    private val position = TooltipPosition(gap = 4, edge = 8)
    private val window = IntSize(400, 800)
    private val popup = IntSize(200, 60)

    private fun place(anchor: IntRect) = position.calculatePosition(anchor, window, LayoutDirection.Ltr, popup)

    @Test
    fun `is centred above its anchor where there's room`() {
        assertEquals(IntOffset(100, 336), place(IntRect(180, 400, 220, 440)))
    }

    @Test
    fun `is below its anchor where there's no room above`() {
        assertEquals(IntOffset(100, 64), place(IntRect(180, 20, 220, 60)))
    }

    @Test
    fun `stays clear of the left edge for an anchor at it`() {
        assertEquals(IntOffset(8, 336), place(IntRect(0, 400, 25, 425)))
    }

    @Test
    fun `stays clear of the right edge for an anchor at it`() {
        assertEquals(IntOffset(192, 336), place(IntRect(375, 400, 400, 425)))
    }

    @Test
    fun `is at the edge for a tooltip as wide as the window`() {
        assertEquals(0, position.calculatePosition(IntRect(0, 400, 25, 425), window, LayoutDirection.Ltr, IntSize(400, 60)).x)
    }
}
