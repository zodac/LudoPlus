package net.zodac.ludoplus.game

import kotlin.test.Test
import kotlin.test.assertEquals
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.HouseRule
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.model.TeamMode
import net.zodac.ludoplus.model.withHouseRules

class NewTopScoreTest {

    /** A finished game of [mode]: [types] in their seats, placed in seat order, each with [turns]. */
    private fun game(
        vararg types: PlayerType,
        turns: List<Int> = listOf(30, 40, 50, 60),
        mode: GameMode = GameMode.CLASSIC,
        finished: Boolean = true,
    ): StartedGame {
        val new = GameState.new(mode, types.size)
        val state = new.copy(
            players = new.players.mapIndexed { seat, player -> player.copy(turns = turns[seat], squaresMoved = 300 - seat * 10) },
            phase = if (finished) TurnPhase.Finished else new.phase,
            finishingOrder = if (finished) types.indices.toList() else emptyList(),
        )
        val players = types.mapIndexed { seat, type -> PlayerConfig(seat + 1, type, "P${seat + 1}", colour = PlayerColour.entries[seat]) }
        return StartedGame(mode = mode, players = players, state = state, first = 0)
    }

    @Test
    fun `a person's win faster than the board's best is marked - a level one, a slower one, or a CPU's isn't`() {
        val game = game(PlayerType.HUMAN, PlayerType.AI, PlayerType.HUMAN, PlayerType.AI)
        assertEquals(setOf(0), newTopScoreSeats(game, best = 31))
        assertEquals(emptySet(), newTopScoreSeats(game, best = 30), "level with the best doesn't top it")
        assertEquals(emptySet(), newTopScoreSeats(game, best = 29))
        // The runner-up would top it too, but only a winner is marked.
        val cpuWon = game(PlayerType.AI, PlayerType.HUMAN, PlayerType.AI, PlayerType.AI)
        assertEquals(emptySet(), newTopScoreSeats(cpuWon, best = 99))
    }

    @Test
    fun `on a guest's phone only its own seat's win is marked`() {
        val hosted = game(PlayerType.ONLINE, PlayerType.HUMAN, PlayerType.AI, PlayerType.AI)
        assertEquals(setOf(0), newTopScoreSeats(hosted.copy(guestSeat = 0), best = 99))
        assertEquals(emptySet(), newTopScoreSeats(hosted.copy(guestSeat = 1), best = 99))
        assertEquals(emptySet(), newTopScoreSeats(hosted, best = 99), "the host's phone doesn't record the online seat")
    }

    @Test
    fun `a mode ranked by the most squares walked is topped by more of them`() {
        val game = game(PlayerType.HUMAN, PlayerType.AI, PlayerType.AI, PlayerType.AI, mode = GameMode.SURVIVAL)
        assertEquals(300, leaderboardScore(game, 0))
        assertEquals(setOf(0), newTopScoreSeats(game, best = 299))
        assertEquals(emptySet(), newTopScoreSeats(game, best = 300))
    }

    @Test
    fun `nothing is marked on an empty board - before the game is over - or in a game on no board`() {
        val game = game(PlayerType.HUMAN, PlayerType.AI, PlayerType.AI, PlayerType.AI)
        assertEquals(emptySet(), newTopScoreSeats(game, best = null))
        assertEquals(emptySet(), newTopScoreSeats(game(PlayerType.HUMAN, PlayerType.AI, PlayerType.AI, PlayerType.AI, finished = false), best = 99))
        val houseRules = game.copy(state = game.state.copy(rules = game.state.rules.withHouseRules(setOf(HouseRule.BLOCKADES))))
        assertEquals(emptySet(), newTopScoreSeats(houseRules, best = 99))
        val teams = game.copy(state = game.state.copy(rules = game.state.rules.copy(teams = TeamMode.TWO_TEAMS.teamsFor(4))))
        assertEquals(emptySet(), newTopScoreSeats(teams, best = 99))
    }
}
