package net.zodac.ludoplus.data.records

import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import net.zodac.ludoplus.game.nowEpochMillis
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.LeaderboardRanking
import net.zodac.ludoplus.model.playerNameKey
import net.zodac.ludoplus.model.storedIdOf
import net.zodac.ludoplus.game.StartedGame

/** How many Leaderboard rows make up one page. */
const val LEADERBOARD_PAGE_SIZE = 100

/** Where a Leaderboard reads its boards: the game records, or a warm-up's made-up ones. */
interface LeaderboardSource {

    /** Changes whenever a board read before might have. */
    val writes: StateFlow<Long>

    /** A page of [gameMode]'s Leaderboard for games of [playerCount], best first. */
    suspend fun leaderboard(gameMode: GameMode, playerCount: Int, pageIndex: Int = 0, pageSize: Int = LEADERBOARD_PAGE_SIZE): List<GameResult>
}

/**
 * The game records: each finished game written once, and read back as each mode's Leaderboard and each player's
 * Statistics.
 */
class GameRecordRepository(
    private val dao: GameResultDao,
    /** Where [statistics] adds up the rows it has read: off the main thread in the app. */
    private val computeContext: CoroutineContext = EmptyCoroutineContext,
    /** Where the time of the last [reset] is kept: the settings file in the app, memory in a test. */
    private val resets: RecordsResetStore = InMemoryRecordsResetStore(),
) : LeaderboardSource {

    private val writeCount = MutableStateFlow(0L)

    /** How many writes this has made since the app started: a screen showing the records reads them again when it changes. */
    override val writes: StateFlow<Long> = writeCount.asStateFlow()

    /**
     * Records the finished [game]'s people at this phone, in one write: each one's place (their team's, in a team game),
     * finish time, turns, captures, times captured, pawns home, and squares, with the game's mode, length, and
     * [endedAtEpochMillis]. The computer's players and an online game's other phones' players aren't recorded, and a game
     * with no person in it writes nothing. On a guest's phone ([StartedGame.guestSeat]) only its own seat is, as the
     * device's own: elsewhere that's [StartedGame.mySeat].
     */
    suspend fun recordGame(game: StartedGame, endedAtEpochMillis: Long = nowEpochMillis()) {
        val state = game.state
        require(state.isFinished) { "Only a finished game is recorded" }
        val mySeat = game.guestSeat ?: game.mySeat
        val rows = game.players.mapIndexedNotNull { index, player ->
            if (!game.isPlayedHere(index)) return@mapIndexedNotNull null
            val side = state.players[index]
            val place = requireNotNull(state.placeOf(index)) { "Player $index isn't placed" }
            GameResult(
                playerName = player.name,
                playerKey = playerNameKey(player.name),
                isPrimaryPlayer = index == mySeat,
                gameModeId = game.mode.id,
                // A team's win is its players' together, not a race of one: team games stay off the Leaderboard, and so
                // do games with house rules, which stay out of Statistics too.
                playedUnmodified = state.rules.teams == null && !state.rules.hasHouseRules,
                houseRules = state.rules.hasHouseRules,
                playerCount = game.players.size,
                endedAtEpochMillis = endedAtEpochMillis,
                playMillis = game.playMillis,
                place = place,
                won = place == 1,
                finishMillis = game.finishMillis[index] ?: game.playMillis,
                turns = side.turns,
                captures = side.captures,
                timesCaptured = side.timesCaptured,
                pawnsHome = side.pawnsHome(state.board),
                squares = state.squaresOf(index),
                squaresMoved = side.squaresMoved,
            )
        }
        if (rows.isEmpty()) return
        dao.insertGame(rows)
        writeCount.update { it + 1 }
    }

    /**
     * Page [pageIndex] of [gameMode]'s Leaderboard for games of [playerCount]: its best wins, by its [GameMode.ranking]
     * (fewest turns, most squares walked, or most squares held), then most captures. Each player count has its own, as a bigger board's lap is longer.
     */
    override suspend fun leaderboard(gameMode: GameMode, playerCount: Int, pageIndex: Int, pageSize: Int): List<GameResult> =
        when (gameMode.ranking) {
            LeaderboardRanking.FEWEST_TURNS -> dao.leaderboard(gameMode.id, playerCount, limit = pageSize, offset = pageIndex * pageSize)
            LeaderboardRanking.MOST_SQUARES_MOVED -> dao.leaderboardBySquaresMoved(gameMode.id, playerCount, limit = pageSize, offset = pageIndex * pageSize)
            LeaderboardRanking.MOST_SQUARES -> dao.leaderboardBySquares(gameMode.id, playerCount, limit = pageSize, offset = pageIndex * pageSize)
        }

    /**
     * The best score on [gameMode]'s Leaderboard for games of [playerCount], by its [GameMode.ranking]: null if it has
     * none, or only wins from before the squares walked were kept.
     */
    suspend fun bestScore(gameMode: GameMode, playerCount: Int): Int? = leaderboard(gameMode, playerCount, pageIndex = 0, pageSize = 1).firstOrNull()?.let { row ->
        when (gameMode.ranking) {
            LeaderboardRanking.FEWEST_TURNS -> row.turns
            LeaderboardRanking.MOST_SQUARES_MOVED -> row.squaresMoved
            LeaderboardRanking.MOST_SQUARES -> row.squares
        }
    }

    /**
     * Opens the database with a read, so it is migrated to this build's schema now: throws whatever the opening does (a
     * migration missing or failing, a schema this build doesn't know).
     */
    suspend fun open() {
        dao.count()
    }

    /** How many of the modes player 1 has finished a game of, with no house rules on. */
    suspend fun modesFinished(): Int = finishedModes().size

    /** The modes player 1 has finished a game of, with no house rules on: Grand Tour's list. */
    suspend fun finishedModes(): Set<GameMode> = dao.modesFinished().let { finished -> GameMode.entries.filterTo(LinkedHashSet()) { it.id in finished } }

    /** Whether a person has finished a game: one is recorded, or the records have been [reset] since. */
    suspend fun hasFinishedGame(): Boolean = dao.hasAny() || resets.resetAt() > 0

    /**
     * Player 1's best win in [mode] with [playerCount] players under the mode's own rules, by its [GameMode.ranking], from
     * the games that ended after [afterEpochMillis], for its online leaderboard; null with none.
     */
    suspend fun unpostedWin(mode: GameMode, playerCount: Int, afterEpochMillis: Long): UnpostedWin? {
        val row = when (mode.ranking) {
            LeaderboardRanking.FEWEST_TURNS -> dao.unpostedFewestTurns(mode.id, playerCount, afterEpochMillis)
            LeaderboardRanking.MOST_SQUARES_MOVED -> dao.unpostedMostSquaresMoved(mode.id, playerCount, afterEpochMillis)
            LeaderboardRanking.MOST_SQUARES -> dao.unpostedMostSquares(mode.id, playerCount, afterEpochMillis)
        }
        return row.score?.let { UnpostedWin(it, checkNotNull(row.newestEpochMillis)) }
    }

    /** What changes whenever [cloudRecords] or [resetAt] would, read without reading the rows - see [GameResultDao.fingerprint]. */
    suspend fun fingerprint(): RecordsFingerprint = dao.fingerprint().copy(resetAt = resets.resetAt())

    /** Every record, oldest first: what the cloud save and a progress file hold. */
    suspend fun cloudRecords(): List<GameResult> = dao.all()

    /**
     * When the records were last [reset], here or on a device whose progress was merged in ([mergeCloud]), or 0 if they
     * never have been: every game that ended by then is gone, and no merge brings one back.
     */
    suspend fun resetAt(): Long = resets.resetAt()

    /**
     * Adds another device's [rows] (a merge's), in one write: a row already here (by [GameResult.uuid]) is kept as it is,
     * so merging the same rows twice adds nothing. Each row's [GameResult.playerKey] is worked out again here. A reset at
     * [resetAt] there, later than this device's, drops this device's games that ended by then; no row that ended by the
     * later of the two is added.
     */
    suspend fun mergeCloud(rows: List<GameResult>, resetAt: Long = 0) {
        val local = resets.resetAt()
        val through = maxOf(local, resetAt)
        if (through > local) {
            dao.deleteThrough(through)
            resets.setResetAt(through)
        }
        val kept = if (through > 0) rows.filter { it.endedAtEpochMillis > through } else rows
        if (kept.isNotEmpty()) dao.insertMerged(kept.map { it.copy(id = 0, playerKey = playerNameKey(it.playerName)) })
        if (through > local || kept.isNotEmpty()) writeCount.update { it + 1 }
    }

    /**
     * Forgets every game that ended by [atEpochMillis], which is every game: Settings' Reset leaderboard. The Leaderboard
     * and Statistics are both empty after, and the reset goes with this device's progress ([resetAt]), so a device it's
     * merged into forgets the same games, and none comes back from one that still has them.
     */
    suspend fun reset(atEpochMillis: Long = nowEpochMillis()) {
        dao.deleteThrough(atEpochMillis)
        resets.setResetAt(maxOf(resets.resetAt(), atEpochMillis))
        writeCount.update { it + 1 }
    }

    /** Forgets every game and every reset, as on a new device: for another account's progress to replace this one's. */
    suspend fun wipe() {
        dao.clearAll()
        resets.setResetAt(0)
        writeCount.update { it + 1 }
    }

    /** Every player's [Statistics], from one read of the records. A game with house rules is never in them. */
    suspend fun statistics(): Statistics {
        val rows = dao.allByPlayer()
        return withContext(computeContext) { statisticsFrom(rows) }
    }
}

/** Every player's figures, already added up for each mode and player count there are games of, and for all of either. */
class Statistics internal constructor(private val pages: Map<StatisticsPage, List<PlayerStatistics>>) {

    /** Whether there are no games at all. */
    val isEmpty: Boolean get() = pages.isEmpty()

    /**
     * Each player's figures, in name order, for games of [playerCount] and [mode], or of every count or mode for null:
     * names differing only by case are one player, shown by the spelling of their latest of those games.
     */
    fun players(playerCount: Int? = null, mode: GameMode? = null): List<PlayerStatistics> = pages[StatisticsPage(playerCount, mode)].orEmpty()

    companion object {
        /** With no games. */
        val NONE = Statistics(emptyMap())
    }
}

/** The games of a player count and mode, or of every one for null. */
internal data class StatisticsPage(val playerCount: Int?, val mode: GameMode?)

/** [rows], each player's together and oldest first, added up once for every page they're on. */
private fun statisticsFrom(rows: List<GameResult>): Statistics {
    val pages = HashMap<StatisticsPage, MutableList<PlayerStatistics>>()
    for (player in rows.filterNot { it.houseRules }.groupBy { it.playerKey }.values) {
        val games = LinkedHashMap<StatisticsPage, MutableList<GameResult>>()
        for (row in player) {
            // A mode this build doesn't know is on the pages of every mode only.
            for (mode in setOf(null, storedIdOf<GameMode>(row.gameModeId))) {
                for (count in listOf(null, row.playerCount)) games.getOrPut(StatisticsPage(count, mode)) { mutableListOf() }.add(row)
            }
        }
        games.forEach { (page, played) -> pages.getOrPut(page) { mutableListOf() }.add(statisticsOf(played)) }
    }
    return Statistics(pages)
}

/**
 * The best [score] of the wins not yet sent to an online leaderboard (by the mode's [GameMode.ranking]), and when the
 * [newestEpochMillis] of those games ended.
 */
data class UnpostedWin(val score: Int, val newestEpochMillis: Long)

/** [GameResultDao.unpostedFewestTurns]'s and the like's one row: both null with no such win. */
data class UnpostedWinRow(val score: Int?, val newestEpochMillis: Long?)

/** One player's Statistics: their games on a page ([Statistics.players]) added up. */
data class PlayerStatistics(
    /** The name of their latest game. */
    val playerName: String,
    val totals: RecordTotals,
)

/** A run of games added up. */
data class RecordTotals(
    val gamesPlayed: Int,
    val gamesWon: Int,
    /** The wins in a row at the end of their games: 0 if the latest wasn't a win. */
    val currentWinStreak: Int,
    /** The most wins in a row. */
    val bestWinStreak: Int,
    val captures: Int,
    val timesCaptured: Int,
    val pawnsHome: Int,
    /** The fewest turns of any win, or null with no win. */
    val fewestTurnsToWin: Int?,
) {
    /** The share of games won, from 0 to 1. Zero with no games. */
    val winRate: Double get() = if (gamesPlayed == 0) 0.0 else gamesWon.toDouble() / gamesPlayed
}

/** [rows], one player's, oldest first, added up. */
private fun statisticsOf(rows: List<GameResult>): PlayerStatistics = PlayerStatistics(playerName = rows.last().playerName, totals = totalsOf(rows))

/** The ids of the modes whose win isn't a race home. */
private val NO_RACE_IDS = GameMode.entries.filter { it.ranking != LeaderboardRanking.FEWEST_TURNS }.map { it.id }.toSet()

/** [rows], oldest first, added up. */
internal fun totalsOf(rows: List<GameResult>): RecordTotals {
    var run = 0
    var best = 0
    for (row in rows) {
        run = if (row.won) run + 1 else 0
        best = maxOf(best, run)
    }
    return RecordTotals(
        gamesPlayed = rows.size,
        gamesWon = rows.count { it.won },
        currentWinStreak = run,
        bestWinStreak = best,
        captures = rows.sumOf { it.captures },
        timesCaptured = rows.sumOf { it.timesCaptured },
        pawnsHome = rows.sumOf { it.pawnsHome },
        // Only a race's: outlasting everyone, or claiming the most, takes as long as it takes.
        fewestTurnsToWin = rows.filter { it.won && it.gameModeId !in NO_RACE_IDS }.minOfOrNull { it.turns },
    )
}
