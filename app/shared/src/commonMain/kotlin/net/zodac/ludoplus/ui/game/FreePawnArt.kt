package net.zodac.ludoplus.ui.game

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import net.zodac.ludoplus.ui.theme.BoardInk
import net.zodac.ludoplus.ui.theme.BoardIvory

/**
 * Each player's turns to a pawn out free ([net.zodac.ludoplus.game.GameState.turnsToFreePawn]), of [total], as a stopwatch at
 * their [places] in their yards ([BoardLayout.yardLoneBadge]), in their [colours], with the count at its top right as a power-up in force
 * has: its face filled in their colour with what's left, clockwise from the top. Where that's a power-up's place, it's free: a player waiting for
 * one has no power-up in force, as no pawn of theirs has been out to take one. None for a player with none coming (null).
 */
internal fun DrawScope.drawFreePawnTimers(places: List<YardBadge>, unit: Float, turnsLeft: List<Int?>, colours: List<Color>, total: Int, textMeasurer: TextMeasurer) {
    for ((player, badge) in places.withIndex()) {
        val left = turnsLeft[player] ?: continue
        val radius = yardBadgeRadius(badge) * unit
        val centre = badge.centre * unit
        drawStopwatch(centre, radius, colours[player], left.coerceAtMost(total).toFloat() / total, total)
        drawCount(textMeasurer, left, centre + Offset(radius, -radius) * YARD_COUNT_OUT, max(radius * YARD_COUNT_SIZE, unit * PAWN_COUNT_RADIUS))
    }
}

/** A stopwatch about [centre], its face [radius] across, rimmed in [colour] and inked, [left] of it in [colour] clockwise from the top, and an ivory tick for each of [ticks]. */
private fun DrawScope.drawStopwatch(centre: Offset, radius: Float, colour: Color, left: Float, ticks: Int) {
    // Its crown, above the face.
    val stem = Size(radius * 0.32f, radius * 0.34f)
    drawRect(BoardInk, centre + Offset(-stem.width / 2, -radius * 1.3f), stem)
    val button = Size(radius * 0.7f, radius * 0.3f)
    val buttonAt = centre + Offset(-button.width / 2, -radius * 1.46f)
    drawRoundRect(BoardInk, buttonAt - Offset(radius * 0.08f, radius * 0.08f), Size(button.width + radius * 0.16f, button.height + radius * 0.16f), CornerRadius(radius * 0.16f))
    drawRoundRect(colour, buttonAt, button, CornerRadius(radius * 0.1f))
    drawCircle(BoardInk, radius * 1.12f, centre)
    drawCircle(colour, radius * 1.02f, centre)
    drawCircle(BoardInk, radius * 0.9f, centre)
    if (left > 0f) {
        val hand = radius * 0.74f
        drawArc(colour, -90f, 360f * left, useCenter = true, topLeft = centre - Offset(hand, hand), size = Size(hand * 2, hand * 2))
    }
    for (i in 0..<ticks) {
        val angle = -PI / 2 + i * 2 * PI / ticks
        drawCircle(BoardIvory, radius * 0.07f, centre + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * (radius * 0.82f))
    }
}
