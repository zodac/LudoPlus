package net.zodac.ludoplus.ui.game

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import kotlin.math.PI
import kotlin.math.sin
import net.zodac.ludoplus.data.settings.CaptureAnimation
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.PawnRef
import net.zodac.ludoplus.model.PawnPosition

/** The player's "Captures" setting ([CaptureAnimation]), provided once at the root: how the board sends a captured pawn back. */
val LocalCaptureAnimation = staticCompositionLocalOf { CaptureAnimation.default }

/** How much a rewinding pawn swells on its way from its start tile into its yard, as one leaving it does. */
private const val REWIND_YARD_SWELL = 0.18f

/**
 * A captured pawn's way back to its yard as it rewinds ([CaptureAnimation.REWIND]): from where it was taken, [fromRadius]
 * across ([route]'s first point), back along the track tile by tile to its start tile, gathering speed and slowing as it
 * gets there ([rewindRunMillis]), then on into its yard spot (the last), where it's [toRadius] across.
 */
internal class Rewind(val route: List<Offset>, val fromRadius: Float, val toRadius: Float) {
    init {
        require(route.size >= 2) { "a rewind runs from where it's taken to its yard" }
    }

    /** How many tiles it goes back. */
    val tiles: Int get() = route.size - 2

    val runMillis: Int get() = rewindRunMillis(tiles)

    /** Where it is, and how big, [millis] after it sets off: on its yard spot from [rewindMillis] on. */
    fun pose(millis: Float): Pair<Offset, Float> {
        if (tiles > 0 && millis < runMillis) {
            val run = smooth((millis / runMillis).coerceIn(0f, 1f)) * tiles
            val index = run.toInt().coerceAtMost(tiles - 1)
            // To a lone pawn's size over its first tile, from its share of the tile it was taken on.
            val radius = fromRadius + (PAWN_RADIUS - fromRadius) * run.coerceAtMost(1f)
            return lerp(route[index], route[index + 1], run - index) to radius
        }
        val glide = smooth(((millis - runMillis) / REWIND_YARD_MILLIS).coerceIn(0f, 1f))
        val start = if (tiles > 0) PAWN_RADIUS else fromRadius
        val swell = 1f + REWIND_YARD_SWELL * sin(PI * glide).toFloat()
        return lerp(route[tiles], route.last(), glide) to (start + (toRadius - start) * glide) * swell
    }

    companion object {
        /**
         * [pawn]'s rewind in [state] (after it's captured), from [from], [fromRadius] across, [tiles] along the track from its
         * start tile, to [to], [toRadius] across, on a board of pawns whose style takes [lift].
         */
        fun of(state: GameState, pawn: PawnRef, tiles: Int, from: Offset, fromRadius: Float, to: Offset, toRadius: Float, lift: Float): Rewind {
            val layout = BoardLayout.of(state.board)
            val seat = state.players[pawn.player].seat
            val pawns = state.rules.pawnsPerPlayer
            val back = (tiles - 1 downTo 0).map { layout.centreOf(seat, PawnPosition.of(it, state.board), pawn.pawn, pawns, lift) }
            return Rewind(listOf(from) + back + to, fromRadius, toRadius)
        }
    }
}

/** [t] (0 to 1) eased in and out. */
private fun smooth(t: Float): Float = t * t * (3f - 2f * t)
