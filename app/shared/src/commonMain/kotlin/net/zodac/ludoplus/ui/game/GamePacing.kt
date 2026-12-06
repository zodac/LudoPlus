package net.zodac.ludoplus.ui.game

import kotlin.math.abs
import kotlin.math.min
import net.zodac.ludoplus.data.settings.CaptureAnimation
import net.zodac.ludoplus.game.GameEvent
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.GhostMove
import net.zodac.ludoplus.game.Move
import net.zodac.ludoplus.game.PowerUpEffect

/** How long a moving pawn takes to hop from one square to the next. */
const val PAWN_STEP_MILLIS = 140

/** How long a captured pawn takes to fly back to its yard, once the pawn that took it has landed ([CaptureAnimation.BOUNCE]). */
const val CAPTURE_FLIGHT_MILLIS = 480

/** How long a captured pawn that rewinds ([CaptureAnimation.REWIND]) takes to go back a tile: a quarter of a hop. */
const val REWIND_STEP_MILLIS = PAWN_STEP_MILLIS / 4

/** The longest a rewinding pawn's run back along the track takes: one from further round goes back faster. */
const val REWIND_RUN_MAX_MILLIS = 1400

/** How long a rewinding pawn takes from its start tile into its yard, once it has run back to it. */
const val REWIND_YARD_MILLIS = PAWN_STEP_MILLIS * 2

/** How long a pawn rewinding [tiles] back along the track ([CaptureAnimation.REWIND]) runs for, before it goes into its yard. */
fun rewindRunMillis(tiles: Int): Int = min(tiles * REWIND_STEP_MILLIS, REWIND_RUN_MAX_MILLIS)

/** How long a pawn rewinding [tiles] back along the track takes to reach its yard: its run, then into the yard. */
fun rewindMillis(tiles: Int): Int = rewindRunMillis(tiles) + REWIND_YARD_MILLIS

/**
 * How long the pawns captured in a turn take to go back to their yards: those its move took, or a power-up moved ([move]),
 * and those a ghost caught after it ([ghost]). Each is [CAPTURE_FLIGHT_MILLIS] while captures bounce.
 */
data class CaptureFlights(val move: Int = CAPTURE_FLIGHT_MILLIS, val ghost: Int = CAPTURE_FLIGHT_MILLIS) {
    companion object {
        /** [state]'s last turn's flights, captures going back as [animation] has them. */
        fun of(state: GameState, animation: CaptureAnimation): CaptureFlights = CaptureFlights(
            (state.lastEvent as? GameEvent.Moved)?.let { moveOf(state, it, animation) } ?: CAPTURE_FLIGHT_MILLIS,
            state.ghostMove?.let { ghostOf(state, it, animation) } ?: CAPTURE_FLIGHT_MILLIS,
        )

        /** [event]'s flight, [state] being the game after it: a rewind as long as its longest, but a pawn a power-up moves or calls up is thrown even so. */
        fun moveOf(state: GameState, event: GameEvent.Moved, animation: CaptureAnimation): Int {
            if (animation == CaptureAnimation.BOUNCE) return CAPTURE_FLIGHT_MILLIS
            val thrown = if (event.effect?.swapped != null || event.effect?.calledUp != null) CAPTURE_FLIGHT_MILLIS else 0
            val rewound = captureTiles(state, event).values.maxOfOrNull(::rewindMillis) ?: 0
            return maxOf(thrown, rewound).takeIf { it > 0 } ?: CAPTURE_FLIGHT_MILLIS
        }

        /** [move]'s flight, in [state]: a rewind as long as its longest. */
        fun ghostOf(state: GameState, move: GhostMove, animation: CaptureAnimation): Int =
            if (animation == CaptureAnimation.BOUNCE) CAPTURE_FLIGHT_MILLIS else ghostCatchTiles(state, move).values.maxOfOrNull(::rewindMillis) ?: CAPTURE_FLIGHT_MILLIS
    }
}

/** How long a captured pawn takes to come back out of its yard, once it has landed there, where a banked Call Up brings it. */
const val RECALL_MILLIS = PAWN_STEP_MILLIS * 2

/** How long the flourish round a pawn that reaches home lasts, once it has landed. */
const val HOME_FLOURISH_MILLIS = 720

/** How long a pawn takes to go in at a portal and come out at its pair, once it has landed on it. */
const val PORTAL_WARP_MILLIS = 520

/** How long a ghost takes to drift from one square to the next: half a pawn's speed. */
const val GHOST_STEP_MILLIS = PAWN_STEP_MILLIS * 2

/** How long squares take to vanish in the Cataclysm, once the turn they go after has played out. */
const val VANISH_MILLIS = 700

/** How long the die tumbles before it settles on a roll. */
const val DIE_TUMBLE_MILLIS = 420

/** How long a settled die shows a roll that passes the turn on, before the next player is asked for theirs. */
const val TURN_PASSED_MILLIS = 300

/** How long [event]'s roll takes to show: the die's tumble, and where it passed the turn on, [TURN_PASSED_MILLIS] on its face. None for a move. */
fun rollMillis(event: GameEvent): Int = when (event) {
    is GameEvent.Moved -> 0
    is GameEvent.Rolled -> DIE_TUMBLE_MILLIS
    is GameEvent.NoMove -> DIE_TUMBLE_MILLIS + if (event.triesLeft > 0) 0 else TURN_PASSED_MILLIS
    is GameEvent.RollAgainLimit -> DIE_TUMBLE_MILLIS + TURN_PASSED_MILLIS
}

/** How many hops [move]'s pawn makes: one a square, and one out of the yard. */
private fun hops(move: Move): Int = if (move.from < 0) 1 else move.squares

/** How many hops back [move]'s pawn makes, off a shield. */
private fun hopsBack(move: Move): Int = move.bouncedFrom?.let { it - move.to } ?: 0

/**
 * How long [move]'s pawn travels: [PAWN_STEP_MILLIS] a hop, on and back off a shield, and [PORTAL_WARP_MILLIS] through a
 * portal, or where a power-up it ends on takes it, as [effect] says.
 */
fun travelMillis(move: Move, effect: PowerUpEffect? = null): Int =
    (hops(move) + hopsBack(move)) * PAWN_STEP_MILLIS + if (move.via != null || effect?.movedTo != null) PORTAL_WARP_MILLIS else 0

/**
 * How long [event]'s move plays for, on a board whose home is [homeProgress]: its pawn's travel, and what follows its
 * landing, any pawns it sends back taking [flightMillis] ([CaptureFlights.move]).
 */
fun moveMillis(event: GameEvent.Moved, homeProgress: Int, flightMillis: Int = CAPTURE_FLIGHT_MILLIS): Int =
    travelMillis(event.move, event.effect) + afterLandingMillis(event.move, homeProgress, event.effect, recalled = event.recalled.isNotEmpty(), flightMillis)

/** How long a ghost a pawn landed on takes to drift back a square ([GameState.ghostPush]): quicker than its own moves, as it flees. */
const val GHOST_PUSH_STEP_MILLIS = PAWN_STEP_MILLIS / 2

/** How long [push], a ghost pushed back by a pawn landing on it, drifts for. */
fun ghostPushMillis(push: GhostMove): Int = abs(push.steps) * GHOST_PUSH_STEP_MILLIS

/** How long [move]'s ghost drifts for, before any pawn it caught goes back. */
fun ghostDriftMillis(move: GhostMove): Int = abs(move.steps) * GHOST_STEP_MILLIS

/** How long [move] plays for: the ghost's drift, then the [flightMillis] ([CaptureFlights.ghost]) of any pawn it caught. */
fun ghostMillis(move: GhostMove, flightMillis: Int = CAPTURE_FLIGHT_MILLIS): Int = ghostDriftMillis(move) + if (move.caught.isEmpty()) 0 else flightMillis

/**
 * What follows [move]'s landing, on a board whose home is [homeProgress]: a capture's [flightMillis] back to its yard (or
 * another pawn's, where a power-up moves it, as [effect] says), and back out where it's [recalled], or a pawn home's flourish.
 */
fun afterLandingMillis(
    move: Move,
    homeProgress: Int,
    effect: PowerUpEffect? = null,
    recalled: Boolean = false,
    flightMillis: Int = CAPTURE_FLIGHT_MILLIS,
): Int = when {
    (effect?.movedTo ?: move.to) == homeProgress -> HOME_FLOURISH_MILLIS
    move.captures.isNotEmpty() || effect?.captures.orEmpty().isNotEmpty() -> flightMillis + if (recalled) RECALL_MILLIS else 0
    effect?.swapped != null || effect?.calledUp != null -> flightMillis
    else -> 0
}

/**
 * What a CPU's turn waits on so the player can follow it: [thinkMillis] before each roll and move, on top of whatever
 * the screen is still animating from the action before. [pawnsAnimated] and [dieAnimated] say whether the screen
 * animates a move and a roll at all (their motion groups on), so a CPU has nothing to wait for when they're off, and
 * [captureAnimation] how a captured pawn goes back ([CaptureFlights]).
 */
data class GamePacing(
    val thinkMillis: Long = THINK_MILLIS,
    val pawnsAnimated: Boolean = true,
    val dieAnimated: Boolean = true,
    val captureAnimation: CaptureAnimation = CaptureAnimation.default,
) {
    /**
     * How long to wait after [event], on a board whose home is [homeProgress], before the next action: the pause, plus
     * its animation's length (a move's travel, then its capture's flight or its home flourish), and that of the [ghostMove]
     * or of squares [vanishing] after it.
     */
    fun waitAfter(event: GameEvent?, homeProgress: Int, ghostMove: GhostMove? = null, vanishing: Boolean = false): Long =
        thinkMillis + playOutMillis(event, homeProgress, ghostMove, vanishing)

    /** [waitAfter] the last action of [state], and what came after it. */
    fun waitAfter(state: GameState): Long = thinkMillis + playOutMillis(state)

    /**
     * How long the screen animates [event] for, on a board whose home is [homeProgress]: the roll's showing ([rollMillis]), or a move's
     * travel and what follows its landing, then the [ghostPush] of a ghost it landed on and the [ghostMove] that came after it, or squares
     * [vanishing], captured pawns going back for their [flights].
     */
    fun playOutMillis(
        event: GameEvent?,
        homeProgress: Int,
        ghostMove: GhostMove? = null,
        vanishing: Boolean = false,
        flights: CaptureFlights = CaptureFlights(),
        ghostPush: GhostMove? = null,
    ): Long = afterTurnMillis(ghostPush, ghostMove, vanishing, flights) + when (event) {
        null -> 0L
        is GameEvent.Moved -> if (pawnsAnimated) moveMillis(event, homeProgress, flights.move).toLong() else 0L
        is GameEvent.Rolled, is GameEvent.NoMove, is GameEvent.RollAgainLimit -> rollShownMillis(event)
    }

    /** How long the screen animates the last action of [state] for, but not what came after it ([playOutMillis]); none for no game. */
    fun actionMillis(state: GameState?): Long =
        if (state == null) 0L else playOutMillis(state.lastEvent, state.board.homeProgress, flights = flights(state))

    /** How long [state]'s last turn's captured pawns take to go back, as [captureAnimation] has them. */
    fun flights(state: GameState): CaptureFlights = CaptureFlights.of(state, captureAnimation)

    /** How long the screen takes to show [event]'s roll ([rollMillis]): none with the die not animated, or for a move. */
    fun rollShownMillis(event: GameEvent?): Long = if (dieAnimated && event != null) rollMillis(event).toLong() else 0L

    /** [playOutMillis] for the last action of [state], and what came after it. */
    fun playOutMillis(state: GameState): Long =
        playOutMillis(state.lastEvent, state.board.homeProgress, state.ghostMove, state.justLost.isNotEmpty(), flights(state), state.ghostPush)

    private fun afterTurnMillis(ghostPush: GhostMove?, ghostMove: GhostMove?, vanishing: Boolean, flights: CaptureFlights): Long =
        if (!pawnsAnimated) {
            0
        } else {
            (ghostPush?.let(::ghostPushMillis) ?: 0) + (ghostMove?.let { ghostMillis(it, flights.ghost) } ?: 0) + if (vanishing) VANISH_MILLIS.toLong() else 0
        }

    companion object {
        /** How long a CPU pauses before each roll and move, so each can be followed. */
        const val THINK_MILLIS = 500L
    }
}

/** A sound a move makes: a step onto a square, or what its landing does. */
enum class MoveSound { STEP, CAPTURE, HOME }

/**
 * When [move]'s sounds play, in milliseconds from its start, for a board whose home is [homeProgress]: a step as the pawn
 * lands on each square (one hop out of the yard), in time with its move (all at once with [animated] off), the landing's
 * step taken by a capture's sound or a pawn home's chime when it does either; and, [animated], a step as each captured
 * pawn lands back in its yard, [flightMillis] after the landing, and another as any [recalled] comes back out. [effect] is
 * what a power-up it ended on did.
 */
fun moveSoundCues(
    move: Move,
    homeProgress: Int,
    animated: Boolean,
    effect: PowerUpEffect? = null,
    recalled: Boolean = false,
    flightMillis: Int = CAPTURE_FLIGHT_MILLIS,
): List<Pair<Long, MoveSound>> {
    // A pawn that keeps its place (GameEvent.Moved.keptPlace) goes nowhere.
    if (move.squares == 0 && move.bouncedFrom == null && effect == null) return emptyList()
    // Coming out of a portal is a landing of its own, after its hops.
    val hopped = (1..hops(move) + hopsBack(move)).map { it * PAWN_STEP_MILLIS.toLong() }
    val warps = move.via != null || effect?.movedTo != null
    val captures = move.captures + effect?.captures.orEmpty()
    val steps = if (!animated) listOf(0L) else if (!warps) hopped else hopped + travelMillis(move, effect).toLong()
    val landing = when {
        captures.isNotEmpty() -> MoveSound.CAPTURE
        (effect?.movedTo ?: move.to) == homeProgress -> MoveSound.HOME
        else -> MoveSound.STEP
    }
    val backInYard = if (animated && captures.isNotEmpty()) listOf(steps.last() + flightMillis) else emptyList()
    val backOut = if (recalled) backInYard.map { it + RECALL_MILLIS } else emptyList()
    return steps.dropLast(1).map { it to MoveSound.STEP } + (steps.last() to landing) + (backInYard + backOut).map { it to MoveSound.STEP }
}
