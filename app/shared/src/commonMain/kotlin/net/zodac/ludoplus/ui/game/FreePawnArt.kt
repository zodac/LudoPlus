package net.zodac.ludoplus.ui.game

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.TextMeasurer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import net.zodac.ludoplus.ui.theme.BoardInk
import net.zodac.ludoplus.ui.theme.BoardIvory

/** How long a stopwatch's face takes to sweep to its turns left. */
internal const val FREE_TIMER_MILLIS = 500

/** How long a stopwatch takes to grow into view. */
internal const val FREE_TIMER_GROW_MILLIS = 400

/**
 * How long a stopwatch takes to shrink away, from the roll that ends it being shown until a pawn out free has landed: the
 * pause before a move is made for its player ([GamePacing.THINK_MILLIS]), and the pawn's one hop out of the yard.
 */
internal const val FREE_TIMER_SHRINK_MILLIS = GamePacing.THINK_MILLIS.toInt() + PAWN_STEP_MILLIS

/**
 * Each player's stopwatch, of [total] turns: [turnsLeft] now (null for none), coming from [from] over [millis]. A face
 * sweeps from its turns before; one that comes grows into view, and one that goes shrinks away, its count the turns it had
 * and its face sweeping to 0.
 * Each one shown first is there as it is.
 */
internal class FreeTimerFaces(val from: List<Int?>, val turnsLeft: List<Int?>, val total: Int, val millis: State<Float>) {
    /** The turns left drawn for [player]: theirs, or, while it shrinks away, what they were; null for no stopwatch. */
    fun shown(player: Int): Int? = turnsLeft[player] ?: from.getOrNull(player)

    /** How much of [player]'s face is filled [millis] in: 0 to 1. One shrinking away sweeps to 0 as it goes. */
    fun filled(player: Int, millis: Float): Float {
        val was = from.getOrNull(player)
        val now = turnsLeft[player]
        val turns = if (now == null) {
            (was ?: return 0f) * (1f - eased(millis, FREE_TIMER_SHRINK_MILLIS))
        } else {
            val start = was ?: now
            start + (now - start) * eased(millis, FREE_TIMER_MILLIS)
        }
        return turns.coerceIn(0f, total.toFloat()) / total
    }

    /** How large [player]'s stopwatch is [millis] in: 0 to 1, growing as it comes and shrinking as it goes. */
    fun scale(player: Int, millis: Float): Float {
        val was = from.getOrNull(player)
        val now = turnsLeft[player]
        return when {
            was == null && now != null -> eased(millis, FREE_TIMER_GROW_MILLIS, LinearOutSlowInEasing)
            // Slow at first, then quickly away, so it's still there as the pawn out free sets off.
            was != null && now == null -> 1f - eased(millis, FREE_TIMER_SHRINK_MILLIS, FastOutLinearInEasing)
            else -> 1f
        }
    }

    /** Whether any stopwatch is drawn. */
    val any: Boolean get() = turnsLeft.indices.any { shown(it) != null }

    private fun eased(millis: Float, of: Int, easing: Easing = FastOutSlowInEasing): Float = easing.transform((millis / of).coerceIn(0f, 1f))

    companion object {
        /** How long the longest of a change takes. */
        val LONGEST: Int = maxOf(FREE_TIMER_MILLIS, FREE_TIMER_GROW_MILLIS, FREE_TIMER_SHRINK_MILLIS)
    }
}

/**
 * Each player's turns to a pawn out free ([net.zodac.ludoplus.game.GameState.turnsToFreePawn]), of [FreeTimerFaces.total], as a stopwatch at
 * their [places] in their yards ([BoardLayout.yardLoneBadge]), in their [colours], with the count at its top right as a power-up in force
 * has: its face filled in their colour with what's left, clockwise from the top. Where that's a power-up's place, it's free: a player waiting for
 * one has no power-up in force, as no pawn of theirs has been out to take one. None for a player with none coming (null). Each
 * is as [faces] shows it: its face sweeping from what it was, and growing into view or shrinking away about its middle, count and all.
 */
internal fun DrawScope.drawFreePawnTimers(places: List<YardBadge>, unit: Float, faces: FreeTimerFaces, colours: List<Color>, textMeasurer: TextMeasurer) {
    val millis = faces.millis.value
    for ((player, badge) in places.withIndex()) {
        val left = faces.shown(player) ?: continue
        val size = faces.scale(player, millis)
        if (size <= 0f) continue
        val radius = yardBadgeRadius(badge) * unit
        val centre = badge.centre * unit
        scale(size, pivot = centre) {
            drawStopwatch(centre, radius, colours[player], faces.filled(player, millis), faces.total)
            drawCount(textMeasurer, left, centre + Offset(radius, -radius) * YARD_COUNT_OUT, max(radius * YARD_COUNT_SIZE, unit * PAWN_COUNT_RADIUS))
        }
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
