package net.zodac.ludoplus.ui.game

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sin
import net.zodac.ludoplus.data.settings.CaptureAnimation
import net.zodac.ludoplus.data.settings.MotionGroup
import net.zodac.ludoplus.game.GameEvent
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.GhostMove
import net.zodac.ludoplus.game.PawnRef
import net.zodac.ludoplus.ui.common.groupReduceMotion
import net.zodac.ludoplus.ui.style.PawnStyle
import net.zodac.ludoplus.ui.theme.BoardInk
import net.zodac.ludoplus.ui.theme.GhostGlow
import net.zodac.ludoplus.ui.theme.GhostWhite

/** How big a ghost is, in squares, and how high it floats as it drifts. */
private const val GHOST_SIZE = 1.1f
private const val GHOST_FLOAT = 0.12f

/** How high a caught pawn is thrown on its way back to its yard, in squares, and how much of that more a square of the way. */
private const val CAUGHT_ARC = 0.8f
private const val CAUGHT_ARC_PER_SQUARE = 0.18f

/**
 * A ghost's move being shown: [path] is its squares' centres, in board units, each [stepMillis] apart, and [caught] each pawn
 * it takes, with where its yard spot is, each thrown there in [flightMillis], or run back along the track by its rewind in
 * [rewinds] ([CaptureAnimation.REWIND]).
 */
internal class DriftingGhost(
    val move: GhostMove,
    val path: List<Offset>,
    val caught: Map<PawnRef, Offset>,
    val yardRadius: Float,
    val flightMillis: Int = CAPTURE_FLIGHT_MILLIS,
    val rewinds: Map<PawnRef, Rewind> = emptyMap(),
    val stepMillis: Int = GHOST_STEP_MILLIS,
) {
    val driftMillis: Int = (path.size - 1) * stepMillis
}

/**
 * The ghost's move under way on the board, if any, and its [clock], in milliseconds from its start, below zero while what
 * it comes after is still playing out; read only while drawing. A [waiting] ghost isn't drawn until its move starts: it's
 * drawn on its way there by another [GhostMotion].
 */
internal class GhostMotion(val drifting: DriftingGhost?, private val clock: State<Float>, private val waiting: Boolean = false) {
    /** Whether [pawn] is one it has yet to send home, or is sending: drawn here, not in its yard. */
    fun isCaught(pawn: PawnRef): Boolean = drifting != null && pawn in drifting.caught


    /** Each pawn being caught at this moment (but for [moving], the pawn whose move is still playing out), drawn by [draw] at its centre and as big as it is, in squares. */
    fun eachCaught(moving: PawnRef?, draw: (PawnRef, Offset, Float) -> Unit) {
        val drifting = drifting ?: return
        val landing = drifting.path.last()
        val since = (clock.value - drifting.driftMillis).coerceAtLeast(0f)
        val flight = (since / CAPTURE_FLIGHT_MILLIS).coerceIn(0f, 1f)
        for ((pawn, yard) in drifting.caught) {
            if (pawn == moving) continue
            val rewind = drifting.rewinds[pawn]
            if (rewind != null) {
                val (centre, radius) = rewind.pose(since)
                draw(pawn, centre, radius)
                continue
            }
            val ground = lerp(landing, yard, flight)
            val up = (CAUGHT_ARC + CAUGHT_ARC_PER_SQUARE * (yard - landing).getDistance()) * 4f * flight * (1f - flight)
            draw(pawn, ground - Offset(0f, up), PAWN_RADIUS + (drifting.yardRadius - PAWN_RADIUS) * flight)
        }
    }

    /** The pawns being caught ([eachCaught]), and the ghost drifting onto them. */
    fun DrawScope.drawDrift(unit: Float, pawns: PawnStyle, colourOf: (Int) -> Color, moving: PawnRef?) {
        val drifting = drifting ?: return
        val millis = clock.value
        if (waiting && millis < 0) return
        val step = (millis / drifting.stepMillis).coerceIn(0f, (drifting.path.size - 1).toFloat())
        val index = step.toInt().coerceAtMost(drifting.path.size - 2)
        val fraction = step - index
        eachCaught(moving) { pawn, centre, size -> with(pawns) { drawPawn(centre * unit, size * unit, colourOf(pawn.player), ringed = false) } }
        val at = lerp(drifting.path[index], drifting.path[index + 1], fraction) - Offset(0f, GHOST_FLOAT * sin(PI * fraction).toFloat())
        drawGhost(at * unit, unit)
    }
}

/** The ghosts' moves under way on the board: the [push] of the one a pawn landed on, then the [move] after the turn. */
internal class GhostMotions(val push: GhostMotion, val move: GhostMotion) {
    /** Whether [pawn] is one a ghost has yet to send home, or is sending: drawn here, not in its yard. */
    fun isCaught(pawn: PawnRef): Boolean = move.isCaught(pawn)

    /** Each pawn a ghost is catching at this moment ([GhostMotion.eachCaught]). */
    fun eachCaught(moving: PawnRef?, draw: (PawnRef, Offset, Float) -> Unit) = move.eachCaught(moving, draw)

    /** Whether a ghost is on its way anywhere. */
    val drifting: Boolean get() = push.drifting != null || move.drifting != null

    /** The ghosts of [state], on a board of [unit] per square, but for those drifting. */
    fun DrawScope.drawStill(state: GameState, layout: BoardLayout, unit: Float) {
        val moving = listOfNotNull(push.drifting?.move?.ghost, move.drifting?.move?.ghost)
        state.ghosts.forEachIndexed { ghost, square ->
            if (ghost !in moving) drawGhost(layout.trackSquare(square).centre * unit, unit)
        }
    }

    /** The ghosts drifting, and the pawns being caught ([GhostMotion.drawDrift]). */
    fun DrawScope.drawDrift(unit: Float, pawns: PawnStyle, colourOf: (Int) -> Color, moving: PawnRef?) {
        with(push) { drawDrift(unit, pawns, colourOf, moving) }
        with(move) { drawDrift(unit, pawns, colourOf, moving) }
    }
}

/**
 * Follows [state]'s last ghost push ([GameState.ghostPush]) and move ([GameState.ghostMove]): the push drifting its ghost back
 * once the move that landed on it has played out, then the move from where it started; the first state seen is shown as
 * it is. The pawns it catches go back as [capture] has them, a rewind's tiles as pawns whose style takes [lift] stand on them.
 */
@Composable
internal fun rememberGhostMotions(state: GameState, capture: CaptureAnimation, lift: Float): GhostMotions {
    val reduce = groupReduceMotion(MotionGroup.PAWN_MOVE)
    val dieAnimated = !groupReduceMotion(MotionGroup.DIE_ROLL)
    val push = rememberDrift(state.ghostPush, reduce) { pushed ->
        Triple(turnMillis(state, dieAnimated, capture), driftingGhost(state, pushed, capture, lift, GHOST_PUSH_STEP_MILLIS), false)
    }
    val move = rememberDrift(state.ghostMove, reduce) { moved ->
        val pushed = state.ghostPush
        Triple(turnMillis(state, dieAnimated, capture) + (pushed?.let(::ghostPushMillis) ?: 0), driftingGhost(state, moved, capture, lift), pushed?.ghost == moved.ghost)
    }
    return GhostMotions(push, move)
}

/**
 * Follows the last of [current], a ghost's move, drifting it once [start] says: how long until then, how it's drawn, and
 * whether it waits unseen till then. The first seen, and any with motion [reduce]d, aren't drifted.
 */
@Composable
private fun rememberDrift(current: GhostMove?, reduce: Boolean, start: (GhostMove) -> Triple<Int, DriftingGhost, Boolean>): GhostMotion {
    val latest = remember { arrayOf(current) }
    val firstSeen = remember { latest[0] }
    val move = current?.also { latest[0] = it } ?: latest[0]
    val begun = remember(move) { if (move == null || move === firstSeen || reduce) null else start(move) }
    val before = begun?.first ?: 0
    val drifting = begun?.second
    val clock = remember(move) { Animatable(-before.toFloat()) }
    var done by remember(move) { mutableStateOf(drifting == null) }
    LaunchedEffect(move) {
        if (drifting == null) return@LaunchedEffect
        val end = drifting.driftMillis + if (drifting.caught.isEmpty()) 0 else drifting.flightMillis
        clock.animateTo(end.toFloat(), tween(before + end, easing = LinearEasing))
        done = true
    }
    return GhostMotion(if (done) null else drifting, clock.asState(), waiting = begun?.third == true)
}

/**
 * How long the turn that [state]'s ghost move came after takes to play out: its pawn's move, any captures going back as
 * [capture] has them, or its roll's showing, where the die is animated.
 */
internal fun turnMillis(state: GameState, dieAnimated: Boolean, capture: CaptureAnimation): Int = when (val event = state.lastEvent) {
    is GameEvent.Moved -> moveMillis(event, state.board.homeProgress, CaptureFlights.moveOf(state, event, capture))
    null -> 0
    else -> if (dieAnimated) rollMillis(event) else 0
}

private fun driftingGhost(state: GameState, move: GhostMove, capture: CaptureAnimation, lift: Float, stepMillis: Int = GHOST_STEP_MILLIS): DriftingGhost {
    val layout = BoardLayout.of(state.board)
    val path = (0..abs(move.steps)).map { layout.trackSquare((move.from + it * move.steps.sign).mod(state.board.trackLength)).centre }
    val pawns = state.rules.pawnsPerPlayer
    val yards = move.caught.associateWith { layout.yardSpotOf(state.players[it.player].seat, it.pawn, pawns) }
    val yardRadius = layout.yardPawnRadiusOf(pawns)
    // Each from the ghost's square, where it's drawn as the ghost comes onto it.
    val rewinds = if (capture != CaptureAnimation.REWIND) emptyMap() else ghostCatchTiles(state, move).mapValues { (pawn, tiles) ->
        Rewind.of(state, pawn, tiles, path.last(), PAWN_RADIUS, yards.getValue(pawn), yardRadius, lift)
    }
    return DriftingGhost(move, path, yards, yardRadius, CaptureFlights.ghostOf(state, move, capture), rewinds, stepMillis)
}

/** A ghost, a little see-through so a pawn on its square shows, in a violet glow, centred on [centre]: the same on every board. */
internal fun DrawScope.drawGhost(centre: Offset, unit: Float) {
    val size = unit * GHOST_SIZE
    drawCircle(Brush.radialGradient(listOf(GhostGlow.copy(alpha = 0.75f), Color.Transparent), centre, size * 0.85f), size * 0.85f, centre)
    fun body(grow: Float) = Path().apply {
        val half = size * (0.36f + grow)
        val top = centre.y - size * (0.48f + grow)
        val bottom = centre.y + size * (0.42f + grow)
        moveTo(centre.x - half, bottom)
        lineTo(centre.x - half, centre.y - size * 0.1f)
        cubicTo(centre.x - half, top, centre.x + half, top, centre.x + half, centre.y - size * 0.1f)
        lineTo(centre.x + half, bottom)
        for (wave in 0..2) {
            quadraticTo(centre.x + half - 2 * half * (wave + 0.5f) / 3, bottom - size * 0.26f, centre.x + half - 2 * half * (wave + 1f) / 3, bottom)
        }
        close()
    }
    drawPath(body(0.05f), BoardInk.copy(alpha = 0.85f))
    drawPath(body(0f), GhostWhite.copy(alpha = 0.88f))
    for (side in listOf(-1f, 1f)) drawOval(BoardInk, centre + Offset(side * size * 0.14f - size * 0.06f, -size * 0.2f), Size(size * 0.12f, size * 0.18f))
    drawOval(BoardInk, centre + Offset(-size * 0.07f, size * 0.06f), Size(size * 0.14f, size * 0.12f))
}
