package net.zodac.ludoplus.data.game

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.Stamped
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LogEntry
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.game.MoveLog
import net.zodac.ludoplus.game.TurnPhase
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.ui.game.StartedGame

/** The saved game's move log, kept apart from it a line an entry ([SavedGameLog]). */
class InProgressGameLogTest {

    private val players = listOf(PlayerConfig(1, PlayerType.HUMAN, "Ada"), PlayerConfig(2, PlayerType.AI, "Bot"))

    /** Game [id] as it stands after each of 60 steps, each with its log so far. */
    private fun played(id: String = "a".repeat(32)): List<StartedGame> {
        val random = Random(7)
        var state = GameState.new(GameMode.CLASSIC, 2)
        var log = emptyList<LogEntry>()
        return List(60) { step ->
            val next = when (val phase = state.phase) {
                is TurnPhase.AwaitingMove -> LudoEngine.move(state, phase.moves.random(random))
                else -> LudoEngine.roll(state, random)
            }
            log = MoveLog.next(log, state, next, 1_763_000_000_000 + step * 1_500L)
            state = next
            StartedGame(GameMode.CLASSIC, players, state, first = 0, id = id, steps = step + 1, log = log)
        }.filterNot { it.state.isFinished }
    }

    /** A [SavedGameLog] that counts what it's asked to write, and whose appends fail while [failAppends]. */
    private class RecordingLog : SavedGameLog {
        private val kept = SavedGameLog.InMemory()
        var wholeWrites = 0
        val appended = mutableListOf<Int>()
        var failAppends = false

        override fun read(): List<String> = kept.read()

        override fun write(lines: List<String>) {
            wholeWrites++
            kept.write(lines)
        }

        override fun append(lines: List<String>) {
            check(!failAppends) { "Disk full" }
            appended += lines.size
            kept.append(lines)
        }

        override fun delete() = kept.delete()
    }

    @Test
    fun `each save adds only the log's new entries - and Continue brings the whole log back`() = runTest {
        val games = played()
        val preferences = InMemoryPreferences()
        val log = RecordingLog()
        val repository = InProgressGameRepository(preferences, backgroundScope, log = log)
        val (first, second, third) = games.filter { it.log.isNotEmpty() }.let { listOf(it[0], it[10], it[25]) }

        repository.save(first)
        assertEquals(first, repository.load())
        assertEquals(1, log.wholeWrites)
        assertEquals(1 + first.log.size, log.read().size)

        repository.save(second)
        assertEquals(second, repository.load())
        repository.save(third)
        assertEquals(third, repository.load())
        // Written whole once, then only what each save added.
        assertEquals(1, log.wholeWrites)
        assertEquals(listOf(second.log.size - first.log.size, third.log.size - second.log.size), log.appended)
        assertEquals(third.log.map(SavedGameJson::encodeLogLine), log.read().drop(1))
        // The game is saved without it.
        assertFalse("\"log\"" in preferences.data.first()[stringPreferencesKey("game")]!!)
    }

    @Test
    fun `a log a save ahead of its game is cut back to it - one behind it is kept as far as it goes - and written whole next time`() = runTest {
        val games = played().filter { it.log.size >= 2 }
        val (older, newer, newest) = listOf(games[0], games[15], games[30])
        val preferences = InMemoryPreferences()
        val log = RecordingLog()
        InProgressGameRepository(preferences, backgroundScope, log = log).run {
            save(older)
            load()
        }
        // The app stopped after the log's write, before its game's.
        log.append(newer.log.drop(older.log.size).map(SavedGameJson::encodeLogLine))
        val restarted = InProgressGameRepository(preferences, backgroundScope, log = log)
        assertEquals(older, restarted.load())

        // A write that fails: the game is saved, and its log is kept as far as it went.
        restarted.save(newer)
        restarted.load()
        log.failAppends = true
        restarted.save(newest)
        assertEquals(newest.copy(log = newer.log), restarted.load())
        // And then written whole.
        log.failAppends = false
        val wholeWrites = log.wholeWrites
        val last = games.last()
        restarted.save(last)
        assertEquals(last, restarted.load())
        assertEquals(wholeWrites + 1, log.wholeWrites)
    }

    @Test
    fun `a game saved with its log in it keeps it - and another game's log is never shown`() = runTest {
        val games = played()
        val game = games[20]
        val log = RecordingLog()
        // An older app's save.
        val preferences = InMemoryPreferences()
        preferences.edit { it[stringPreferencesKey("game")] = SavedGameJson.encode(game) }
        val repository = InProgressGameRepository(preferences, backgroundScope, log = log)
        assertEquals(game, repository.load())
        val later = games[30]
        repository.save(later)
        assertEquals(later, repository.load())
        assertEquals(1, log.wholeWrites)

        // The log of the game saved before, beside another.
        val other = played(id = "b".repeat(32))[20]
        preferences.edit {
            it[stringPreferencesKey("game")] = SavedGameJson.encode(other, withLog = false)
            it[intPreferencesKey("log_size")] = other.log.size
        }
        assertEquals(other.copy(log = emptyList()), InProgressGameRepository(preferences, backgroundScope, log = log).load())
    }

    @Test
    fun `the cloud save is given the game with its log - and a game taken from one keeps its own`() = runTest {
        val log = RecordingLog()
        val repository = InProgressGameRepository(InMemoryPreferences(), backgroundScope, log = log)
        val game = played()[20]
        repository.save(game)
        assertEquals(game, SavedGameJson.decode(repository.cloudGame().value!!))

        val other = played(id = "b".repeat(32))[30]
        repository.mergeCloud(Stamped(SavedGameJson.encode(other), Long.MAX_VALUE))
        assertEquals(other, repository.load())
        assertEquals(emptyList(), log.read())
        // Then kept apart from it again, written whole.
        val wholeWrites = log.wholeWrites
        val later = played(id = "b".repeat(32))[40]
        repository.save(later)
        assertEquals(later, repository.load())
        assertEquals(wholeWrites + 1, log.wholeWrites)
    }

    @Test
    fun `a game cleared or wiped takes its log with it`() = runTest {
        val log = RecordingLog()
        val repository = InProgressGameRepository(InMemoryPreferences(), backgroundScope, log = log)
        val games = played()
        repository.save(games[20])
        repository.load()
        assertTrue(log.read().isNotEmpty())
        repository.clear()
        repository.load()
        assertEquals(emptyList(), log.read())

        repository.save(games[30])
        repository.load()
        repository.wipe()
        assertEquals(emptyList(), log.read())
    }
}
