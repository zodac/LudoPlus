package net.zodac.ludoplus.game

import kotlin.random.Random
import net.zodac.ludoplus.model.Portal
import net.zodac.ludoplus.model.canHavePortal
import net.zodac.ludoplus.model.firstPortal
import net.zodac.ludoplus.model.isWithinStretch

/**
 * The portals on the track ([net.zodac.ludoplus.model.GameRules.portals]): where they open. A game starts with one pair
 * ([net.zodac.ludoplus.model.BoardGeometry.firstPortal]) open at random, and a pair a pawn goes through closes and opens
 * again at once somewhere else. A game's first [GUARDED_OPENINGS] openings, its start's included, are each within one
 * player's stretch of the track ([net.zodac.ludoplus.model.BoardGeometry.isWithinStretch]). Pure, as [LudoEngine] is: every
 * chance is drawn from the state's [GameState.seed], which the draw moves on.
 */
internal object Portals {

    /** How many of a game's openings of a pair, its first included, are within one player's stretch of the track. */
    const val GUARDED_OPENINGS = 4

    /** [state], a game's start, with its one pair open. */
    fun start(state: GameState): GameState = open(state.copy(portals = emptyList(), portalOpenings = 0), state.board.firstPortal)

    /**
     * [state] with [used], one of its portals that a pawn has just gone through, closed and open again ([open]). Where
     * [chances] are off, as for weighing a move, nobody knows where it will open: it's closed, and opens nowhere.
     */
    fun reopen(state: GameState, used: Portal, chances: Boolean): GameState =
        if (chances) open(state, used) else state.copy(portals = state.portals.filterNot { it.isPair(used) })

    /**
     * [state] with [pair] open anywhere on the track, as long as ever, in place of where it was, if it was: never where a
     * portal may not be ([net.zodac.ludoplus.model.BoardGeometry.canHavePortal]), on a lost square, a pawn's, another pair's,
     * or either of its own ends, and within one player's stretch for the first [GUARDED_OPENINGS] where it can be. As it is
     * with nowhere free.
     */
    private fun open(state: GameState, pair: Portal): GameState {
        val board = state.board
        val others = state.portals.filterNot { it.isPair(pair) }
        val old = state.portals.firstOrNull { it.isPair(pair) }?.let { listOf(it.first, it.second) }.orEmpty()
        val taken = state.players.flatMap { side -> side.pawns.filter { it in 0..<board.trackSteps }.map { board.trackSquare(side.seat, it) } }.toSet() +
            others.flatMap { listOf(it.first, it.second) } + old + state.lostSquares
        fun free(square: Int) = board.canHavePortal(square) && square !in taken
        val places = (0..<board.trackLength).filter { free(it) && free((it + pair.steps) % board.trackLength) }
        val seats = state.players.map { it.seat }
        val guarded = places.filter { board.isWithinStretch(pair.openAt(board, it), seats) }
        val choices = if (state.portalOpenings < GUARDED_OPENINGS && guarded.isNotEmpty()) guarded else places
        if (choices.isEmpty()) return state
        val random = Random(state.seed)
        val next = random.nextLong()
        val opened = pair.openAt(board, choices.random(random))
        return state.copy(portals = if (old.isEmpty()) state.portals + opened else state.portals.map { if (it.isPair(pair)) opened else it }, seed = next, portalOpenings = state.portalOpenings + 1)
    }
}
