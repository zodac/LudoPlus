package net.zodac.ludoplus.game

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.GameRules
import net.zodac.ludoplus.model.HouseRule
import net.zodac.ludoplus.model.PawnPosition.Companion.YARD_PROGRESS
import net.zodac.ludoplus.model.withHouseRules

/** Red, green, yellow, and blue: players 0 to 3 at seats 0 to 3, so their start squares are 0, 13, 26, and 39. */
private const val RED = 0
private const val GREEN = 1
private const val YELLOW = 2
private const val BLUE = 3

private const val Y = YARD_PROGRESS

/** A classic game of four, every pawn in its yard, red to roll, under [houseRules]. */
private fun game(houseRules: Set<HouseRule> = emptySet(), mode: GameMode = GameMode.CLASSIC): GameState =
    GameState.new(mode, playerCount = 4, rules = mode.rules.withHouseRules(houseRules))

private val GameState.moves: List<Move> get() = (phase as TurnPhase.AwaitingMove).moves

/** The current player rolls [roll], and makes the first of its moves, if it has any: not their pawn out free as the turn ends. */
private fun GameState.play(roll: Int): GameState {
    val rolled = LudoEngine.applyRoll(this, roll)
    return if ((rolled.phase as? TurnPhase.AwaitingMove)?.free == false) LudoEngine.move(rolled, rolled.moves.first()) else rolled
}

/** Red brings the game's first pawn out with a 6, then moves it 1: green to play. */
private fun GameState.redOut(): GameState = play(6).play(1)

/** A round of 1s, green, yellow, then blue, each with no move (red's pawn moving 1), back round to green. */
private fun GameState.round(): GameState = play(1).play(1).play(1).play(1)

private val GameState.awaitsFree: Boolean get() = (phase as? TurnPhase.AwaitingMove)?.free == true

/**
 * The free pawn: 5 turns of their own after the game's first pawn comes out, a player who has never had one out gets one
 * out free as their 5th ends, before play passes on, to move on their next ([GameRules.pityRelease]).
 */
class PityReleaseEngineTest {

    @Test
    fun `on in every mode by default - after 5 turns - and off with No Free Release`() {
        assertEquals(5, GameRules.PITY_RELEASE_ROLLS)
        for (mode in GameMode.entries) assertEquals(5, mode.rules.pityRelease)
        assertNull(GameRules().withHouseRules(setOf(HouseRule.NO_PITY_RELEASE)).pityRelease)
    }

    @Test
    fun `the first pawn out starts every player's count - from the turns they had then`() {
        val before = game().play(1).play(1)
        assertNull(before.pityFrom)
        // Red has started 2 turns, green 1, and the others none.
        val out = before.play(1).play(1).redOut()
        assertEquals(listOf(2, 1, 1, 1), out.pityFrom)
        // A later pawn out changes nothing.
        assertEquals(listOf(2, 1, 1, 1), out.play(6).play(1).pityFrom)
    }

    @Test
    fun `a player with no pawn out after 5 turns gets one out free as their 5th ends - moving it on their next - and once`() {
        var state = game().redOut()
        repeat(4) {
            state = state.round()
            assertEquals(GREEN, state.current)
            assertFalse(state.awaitsFree)
        }
        // Green's 5th turn: a 1, with no move, ends it.
        state = LudoEngine.applyRoll(state, 1)
        assertEquals(GREEN, state.current)
        assertEquals(5, state.players[GREEN].turns)
        assertEquals(GameEvent.NoMove(GREEN, 1), state.lastEvent)
        val free = Move(0, Y, 0, free = true)
        assertEquals(listOf(free, free.copy(pawn = 1), free.copy(pawn = 2), free.copy(pawn = 3)), state.moves)
        assertEquals(free, LudoEngine.automaticMove(state))

        val out = LudoEngine.move(state, free)
        assertEquals(listOf(0, Y, Y, Y), out.players[GREEN].pawns)
        assertEquals(GameEvent.Moved(GREEN, 0, free, finished = false), out.lastEvent)
        // Then play passes on, with no roll for green.
        assertEquals(YELLOW, out.current)
        assertEquals(TurnPhase.AwaitingRoll, out.phase)
        assertFalse(out.rollingAgain)

        // Yellow and blue, no pawn out either, get theirs as their 5th turns end; red, who brought the first out, none.
        val yellow = LudoEngine.applyRoll(out, 1)
        assertEquals(YELLOW, yellow.current)
        assertTrue(yellow.awaitsFree)
        val blue = LudoEngine.applyRoll(LudoEngine.move(yellow, yellow.moves.first()), 1)
        assertEquals(BLUE, blue.current)
        assertTrue(blue.awaitsFree)
        val red = LudoEngine.move(blue, blue.moves.first())
        assertEquals(RED, red.current)
        assertEquals(TurnPhase.AwaitingRoll, red.phase)
        // Green's next turn moves the pawn out free.
        val green = red.play(1).play(2)
        assertEquals(6, green.players[GREEN].turns)
        assertEquals(listOf(2, Y, Y, Y), green.players[GREEN].pawns)
        // And no second one: they've had one out.
        assertEquals(YELLOW, green.current)
        assertFalse(green.play(1).play(1).play(1).play(1).awaitsFree)
    }

    @Test
    fun `none for a player who has had a pawn out - even one captured since - nor for the one who brought the first out`() {
        var state = game().redOut()
        state = state.round()
        // Yellow rolls a 6 in its second turn.
        state = state.play(1).play(6).play(1).play(1).play(1)
        // Blue's pawn, out and then captured: back in its yard, but it has been out.
        state = state.copy(players = state.players.mapIndexed { i, it -> if (i == BLUE) it.copy(timesCaptured = 1) else it })
        // Red's own pawn, captured too.
        state = state.copy(players = state.players.mapIndexed { i, it -> if (i == RED) it.copy(pawns = listOf(Y, Y, Y, Y), timesCaptured = 1) else it })
        assertTrue(state.players[BLUE].haveLeftYard)
        assertTrue(state.players[RED].haveLeftYard)
        assertFalse(state.players[GREEN].haveLeftYard)
        repeat(2) { state = state.round() }
        // Green's 5th turn ends: theirs comes out.
        assertEquals(GREEN, state.current)
        state = LudoEngine.applyRoll(state, 1)
        assertTrue(state.awaitsFree)
        state = LudoEngine.move(state, state.moves.first())
        // Yellow, blue, and red roll as ever, their turns ending with none.
        for (player in listOf(YELLOW, BLUE, RED)) {
            assertEquals(player, state.current)
            state = state.play(1)
            assertFalse(state.awaitsFree)
        }
    }

    @Test
    fun `out free it captures as a pawn brought out does`() {
        // Guarded Starts: red's pawn on green's start square, which isn't safe for it.
        var state = game(setOf(HouseRule.GUARDED_STARTS)).redOut()
        repeat(4) { state = state.round() }
        state = state.copy(players = state.players.mapIndexed { i, it -> if (i == RED) it.copy(pawns = listOf(13, Y, Y, Y)) else it })
        state = LudoEngine.applyRoll(state, 1)
        val free = state.moves.first()
        assertEquals(listOf(PawnRef(RED, 0)), free.captures)
        val out = LudoEngine.move(state, free)
        assertEquals(listOf(Y, Y, Y, Y), out.players[RED].pawns)
        // It earns no roll: play passes on.
        assertEquals(YELLOW, out.current)
        assertEquals(TurnPhase.AwaitingRoll, out.phase)
    }

    @Test
    fun `a blockade on the start square keeps the pawn in - until a turn ends with it gone`() {
        var state = game(setOf(HouseRule.BLOCKADES)).redOut()
        repeat(4) { state = state.round() }
        // Red's two pawns 13 on stand on green's start square.
        state = state.copy(players = state.players.mapIndexed { i, it -> if (i == RED) it.copy(pawns = listOf(13, 13, 20, Y)) else it })
        // Green's 5th turn ends with the blockade there: play passes on, theirs still due.
        state = state.play(1)
        assertEquals(YELLOW, state.current)
        assertEquals(TurnPhase.AwaitingRoll, state.phase)
        assertEquals(0, state.turnsToFreePawn(GREEN))
        // Yellow and blue get theirs.
        for (player in listOf(YELLOW, BLUE)) {
            state = LudoEngine.applyRoll(state, 1)
            assertEquals(player, state.current)
            assertTrue(state.awaitsFree)
            state = LudoEngine.move(state, state.moves.first())
        }
        // Red's pawn 0 moves off: green's next turn rolls as ever, and ends with theirs.
        state = LudoEngine.move(LudoEngine.applyRoll(state, 1), 0)
        assertEquals(listOf(14, 13, 20, Y), state.players[RED].pawns)
        assertEquals(GREEN, state.current)
        assertEquals(TurnPhase.AwaitingRoll, state.phase)
        state = LudoEngine.applyRoll(state, 1)
        assertEquals(GREEN, state.current)
        assertTrue(state.awaitsFree)
    }

    @Test
    fun `No Free Release - nothing comes out free`() {
        var state = game(setOf(HouseRule.NO_PITY_RELEASE)).redOut()
        repeat(8) {
            state = state.round()
            assertFalse(state.awaitsFree)
            for (player in state.players.indices) assertNull(state.turnsToFreePawn(player))
        }
    }

    @Test
    fun `the turns to a pawn out free - from the first pawn out - one fewer as each of the player's turns starts - gone as it reaches 0`() {
        var state = game().play(1)
        // Before the first pawn out, none is coming.
        for (player in state.players.indices) assertNull(state.turnsToFreePawn(player))
        state = state.play(1).play(1).play(1).redOut()
        assertEquals(listOf(null, 5, 5, 5), state.players.indices.map(state::turnsToFreePawn))
        // Green's roll starts their first turn: a 1, with no move.
        state = state.play(1)
        assertEquals(YELLOW, state.current)
        assertEquals(listOf(null, 4, 5, 5), state.players.indices.map(state::turnsToFreePawn))
        state = state.play(1).play(1).play(1)
        assertEquals(GREEN, state.current)
        assertEquals(listOf(null, 4, 4, 4), state.players.indices.map(state::turnsToFreePawn))
        repeat(3) { state = state.round() }
        assertEquals(listOf(null, 1, 1, 1), state.players.indices.map(state::turnsToFreePawn))
        // Green's 5th turn ends with theirs coming out: none is coming any more.
        state = LudoEngine.applyRoll(state, 1)
        assertTrue(state.awaitsFree)
        assertEquals(listOf(null, null, 1, 1), state.players.indices.map(state::turnsToFreePawn))
        state = LudoEngine.move(state, state.moves.first())
        assertEquals(listOf(null, null, 1, 1), state.players.indices.map(state::turnsToFreePawn))
    }

    @Test
    fun `no turns to a pawn out free - for a player who has had one out - nor one knocked out`() {
        var state = game().redOut()
        state = state.copy(players = state.players.mapIndexed { i, it -> if (i == BLUE) it.copy(timesCaptured = 1) else it }, knockedOut = listOf(YELLOW))
        assertEquals(listOf(null, 5, null, null), state.players.indices.map(state::turnsToFreePawn))
    }

    @Test
    fun `no turns to a pawn out free - for a player whose roll brings one out - before they move it`() {
        val rolled = LudoEngine.applyRoll(game().redOut(), 6)
        assertEquals(GREEN, rolled.current)
        assertTrue(rolled.moves.all { it.from == Y })
        assertEquals(listOf(null, null, 5, 5), rolled.players.indices.map(rolled::turnsToFreePawn))
        // A roll that brings none out counts the turn down as ever.
        val none = LudoEngine.applyRoll(LudoEngine.applyRoll(game().redOut(), 1), 1)
        assertEquals(listOf(null, 4, 4, 5), none.players.indices.map(none::turnsToFreePawn))
    }

    @Test
    fun `two dice - the pawn out free has no dice - and play passes on to a roll of both`() {
        fun GameState.playDice(vararg dice: Int): GameState {
            var state = LudoEngine.applyDice(this, dice.toList())
            while (state.phase is TurnPhase.AwaitingMove && !state.awaitsFree) state = LudoEngine.move(state, state.moves.first())
            return state
        }
        // Red's 6 brings the first pawn out, and its 1 moves it.
        var state = GameState.new(GameMode.TWO_DICE, playerCount = 4).playDice(6, 1)
        assertEquals(GREEN, state.current)
        repeat(4) { state = state.playDice(1, 2).playDice(1, 2).playDice(1, 2).playDice(1, 2) }
        state = state.playDice(1, 2)
        assertEquals(GREEN, state.current)
        assertTrue(state.awaitsFree)
        assertEquals(emptyList(), (state.phase as TurnPhase.AwaitingMove).dice)
        val out = LudoEngine.move(state, state.moves.first())
        assertEquals(YELLOW, out.current)
        assertEquals(TurnPhase.AwaitingRoll, out.phase)
        // Yellow rolls both: no move, and theirs out free as their 5th turn ends.
        val yellow = LudoEngine.applyDice(out, listOf(3, 4))
        assertEquals(GameEvent.NoMove(YELLOW, 3, second = 4), yellow.lastEvent)
        assertTrue(yellow.awaitsFree)
    }

}
