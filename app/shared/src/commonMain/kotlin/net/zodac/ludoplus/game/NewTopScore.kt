package net.zodac.ludoplus.game

import net.zodac.ludoplus.model.LeaderboardRanking

/**
 * The finished [game]'s winners whose score tops its board (its mode's Leaderboard for its player count), for Game Over
 * to mark: each winner played at this phone ([StartedGame.isPlayedHere]) whose [leaderboardScore] is better, by the
 * mode's [LeaderboardRanking], than [best] - that board's best score as the game ended, before its own row. A score
 * level with the best doesn't top it, and an empty board ([best] null) has nothing to top. Nothing is marked before the
 * game is over, or for a game on no board: a team game, or one with house rules.
 */
fun newTopScoreSeats(game: StartedGame, best: Int?): Set<Int> {
    val state = game.state
    if (best == null || !state.isFinished || state.rules.teams != null || state.rules.hasHouseRules) return emptySet()
    val ranking = state.mode.ranking
    return state.players.indices.filterTo(HashSet()) { seat ->
        state.placeOf(seat) == 1 && game.isPlayedHere(seat) && leaderboardScore(game, seat).let { if (ranking.largerIsBetter) it > best else it < best }
    }
}

/** [seat]'s score by its mode's [LeaderboardRanking], as its Leaderboard row would have it: turns, squares walked, or squares held. */
fun leaderboardScore(game: StartedGame, seat: Int): Int = when (game.state.mode.ranking) {
    LeaderboardRanking.FEWEST_TURNS -> game.state.players[seat].turns
    LeaderboardRanking.MOST_SQUARES_MOVED -> game.state.players[seat].squaresMoved
    LeaderboardRanking.MOST_SQUARES -> game.state.squaresOf(seat)
}
