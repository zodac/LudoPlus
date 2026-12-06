package net.zodac.ludoplus.data.game

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.zodac.ludoplus.data.Stamped
import net.zodac.ludoplus.data.orNullOnFailure
import net.zodac.ludoplus.game.LogEntry
import net.zodac.ludoplus.game.MoveLog
import net.zodac.ludoplus.game.nowEpochMillis
import net.zodac.ludoplus.game.StartedGame

/**
 * Keeps at most one game in progress ([StartedGame], as [SavedGameJson]) so the menu's Continue can bring it back,
 * across process death too. Cleared once the game finishes, or when a new game takes its place.
 *
 * Writes are queued rather than awaited, and conflated: while one write is under way only the latest game waiting
 * behind it is kept, since it supersedes the ones before. The queue runs in [scope], which lives as long as this
 * repository (the process), not the screen that asked, so leaving a game can't strand its last move unwritten. A write
 * that fails is dropped and the queue carries on; [load] waits for every write already queued, so it never reads a move
 * older than the last one asked for.
 *
 * Every write, the clearing one too, is stamped with when it was written ([STAMP_KEY]): a merge keeps whichever device's
 * game is newest, and a finished game's clearing beats an older copy of it. A stamp is always later than the one before
 * it, even with the device's clock set back, and of two copies of the same game the one further on wins whatever their
 * stamps ([furtherOn]); a game finished here ([FINISHED_KEY]) is never taken from a merge again.
 *
 * A game the crash handler asked to be removed ([SavedGameDiscard]) goes before anything here reads or writes the save,
 * so the menu never offers it, and like a finished game no copy of it is taken from a merge again.
 *
 * The game's move log is kept apart from it ([log]), a line an entry, so each save adds only the entries new since the
 * last rather than writing the whole log again. With the game is how many entries it has ([LOG_SIZE_KEY]), and the log is
 * written first: one a write ahead of its game is cut back to it, and one left behind it (the app stopped between the
 * two) is kept as far as it goes. A game saved by an older app, or taken from a merge, has its log in it, and no count;
 * the cloud save is given the game with its log in it, as it always was.
 */
class InProgressGameRepository(
    private val dataStore: DataStore<Preferences>,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val now: () -> Long = ::nowEpochMillis,
    private val discard: SavedGameDiscard = SavedGameDiscard.None,
    /** Where the saved game's move log is kept: in memory alone by default, as for a test. */
    private val log: SavedGameLog = SavedGameLog.InMemory(),
) {

    /** Held over every read and write of [log] and of what [logWritten] says, and the save that goes with it. */
    private val logLock = Mutex()

    /** What [log] holds, as written by this process; null where it hasn't written it yet, so the next save writes it whole. */
    private var logWritten: WrittenLog? = null

    /** Done once a removal the crash handler asked for has been made, or there was none to make. */
    private val discardChecked: Deferred<Unit> =
        if (discard === SavedGameDiscard.None) CompletableDeferred(Unit) else scope.async { discardIfAsked() }

    /** Whether a game is saved: only when that changes, not on every move saved. */
    val hasInProgressGame: Flow<Boolean> = flow {
        discardChecked.await()
        emitAll(dataStore.data.map { it[GAME_KEY] != null }.distinctUntilChanged())
    }

    /** What should be on disk next, or null before anything's asked. */
    private val pending = MutableStateFlow<Pending?>(null)

    /** The [Pending.sequence] of the last write finished (or dropped), 0 before any. */
    private val written = MutableStateFlow(0)

    init {
        scope.launch {
            discardChecked.await()
            // A StateFlow's collector only ever sees the latest value, which is the conflation.
            pending.filterNotNull().collect { next ->
                // One lost save costs Continue a move or two, not the app: the queue stays alive for the next.
                orNullOnFailure {
                    when (next) {
                        is Pending.Save -> logLock.withLock {
                            // The log first. One that can't be written is kept as far as it goes, and written whole next time.
                            val written = orNullOnFailure { writeLog(next.game.id, next.game.log) }
                            dataStore.edit {
                                it[GAME_KEY] = SavedGameJson.encode(next.game, withLog = false)
                                it[LOG_SIZE_KEY] = next.game.log.size
                                it[STAMP_KEY] = nextStamp(it)
                            }
                            logWritten = written
                        }
                        is Pending.Clear -> logLock.withLock {
                            dataStore.edit {
                                it.remove(GAME_KEY)
                                it.remove(LOG_SIZE_KEY)
                                it[STAMP_KEY] = nextStamp(it)
                                next.finished?.let { id -> it[FINISHED_KEY] = id }
                            }
                            forgetLog()
                        }
                    }
                }
                written.value = next.sequence
            }
        }
    }

    /** A removal that fails leaves the request standing, for the next start to try again. */
    private suspend fun discardIfAsked() {
        orNullOnFailure {
            if (!discard.isRequested()) return
            logLock.withLock {
                dataStore.edit { prefs ->
                    prefs[GAME_KEY]?.let(::readableGame)?.id?.let { prefs[FINISHED_KEY] = it }
                    prefs.remove(GAME_KEY)
                    prefs.remove(LOG_SIZE_KEY)
                    prefs[STAMP_KEY] = nextStamp(prefs)
                }
                forgetLog()
            }
            discard.done()
        }
    }

    /**
     * Writes [entries], game [gameId]'s move log, to [log]: only the entries added since the last write where [log] holds
     * the ones before, or else all of them. Returns what [log] then holds. Only under [logLock].
     */
    private fun writeLog(gameId: String?, entries: List<LogEntry>): WrittenLog {
        val id = gameId.orEmpty()
        val before = logWritten
        // Not known again until the game is saved with it.
        logWritten = null
        if (before != null && before.gameId == id && entries.size >= before.size && entries.getOrNull(before.size - 1) == before.last) {
            if (entries.size > before.size) log.append(entries.subList(before.size, entries.size).map(SavedGameJson::encodeLogLine))
        } else {
            log.write(listOf(SavedGameJson.encodeLogHeader(gameId)) + entries.map(SavedGameJson::encodeLogLine))
        }
        return WrittenLog(id, entries.size, entries.lastOrNull())
    }

    /** Empties [log], for a game saved without it or none at all. A file that can't be removed is never read: no count says to. Only under [logLock]. */
    private fun forgetLog() {
        logWritten = null
        orNullOnFailure { log.delete() }
    }

    /**
     * [game], saved with [prefs], with its move log: the one in it, where it was saved with it (no [LOG_SIZE_KEY]), or else
     * as much of [log]'s as there is, up to the count saved with it. A log that can't be read is empty: it isn't needed to
     * play.
     */
    private suspend fun withLog(game: StartedGame, prefs: Preferences): StartedGame {
        val size = prefs[LOG_SIZE_KEY] ?: return game
        val lines = logLock.withLock { orNullOnFailure { log.read() } }.orEmpty()
        if (lines.isEmpty() || !SavedGameJson.isLogOf(lines.first(), game.id)) return game.copy(log = emptyList())
        val entries = lines.asSequence().drop(1).take(size)
            .map { line -> orNullOnFailure { SavedGameJson.decodeLogLine(line, game.players.size) } }
            .takeWhile { it != null }.filterNotNull().toList()
        return game.copy(log = orNullOnFailure { MoveLog.withTurns(entries, game.state) }.orEmpty())
    }

    /** Now, or just after the last stamp if the clock says earlier: a later write never looks older than the one before. */
    private fun nextStamp(prefs: Preferences): Long = maxOf(now(), (prefs[STAMP_KEY] ?: 0) + 1)

    /** Queues [game] to be saved, replacing whatever was still waiting to be. */
    fun save(game: StartedGame) {
        pending.update { current -> if (current is Pending.Save && current.game == game) current else Pending.Save(game, current.nextSequence()) }
    }

    /**
     * Queues the saved game to be removed, replacing whatever was still waiting to be saved. With [finished], the game
     * just over, no copy of that game is taken from a merge again.
     */
    fun clear(finished: StartedGame? = null) {
        pending.update { current ->
            if (current is Pending.Clear && current.finished == finished?.id) current else Pending.Clear(finished?.id, current.nextSequence())
        }
    }

    /**
     * The saved game, once every queued write is done, or null with none. One that can't be read (damaged, or from a
     * newer app) is removed, and is null too: offering it again would fail the same way.
     */
    suspend fun load(): StartedGame? {
        awaitWrites()
        val prefs = dataStore.data.first()
        val json = prefs[GAME_KEY] ?: return null
        // An ended game (only ever an online host's message) is nothing to continue.
        val game = runCatching { SavedGameJson.decode(json).also { require(!it.state.isFinished) { "An ended game" } } }.getOrElse {
            orNullOnFailure {
                logLock.withLock {
                    var removed = false
                    dataStore.edit { prefs ->
                        if (prefs[GAME_KEY] != json) return@edit
                        prefs.remove(GAME_KEY)
                        prefs.remove(LOG_SIZE_KEY)
                        removed = true
                    }
                    if (removed) forgetLog()
                }
            }
            return null
        }
        return withLog(game, prefs)
    }

    /**
     * The saved game, move log and all, as [load] has it, but only read: one that can't be read is null, and left for
     * [load] to remove.
     */
    suspend fun peek(): StartedGame? {
        awaitWrites()
        val prefs = dataStore.data.first()
        val game = prefs[GAME_KEY]?.let(::readableGame)?.takeUnless { it.state.isFinished } ?: return null
        return withLog(game, prefs)
    }

    /** The saved game (as [SavedGameJson]) and when it was written, for the cloud save, once every queued write is done. */
    suspend fun cloudGame(): Stamped<String?> {
        awaitWrites()
        val prefs = dataStore.data.first()
        // With its log in it, as the cloud save has always held it: one that can't be read goes as it is.
        val game = prefs[GAME_KEY]?.let { json -> orNullOnFailure { SavedGameJson.encode(withLog(SavedGameJson.decode(json), prefs)) } ?: json }
        return Stamped(game, prefs[STAMP_KEY] ?: 0)
    }

    /**
     * Takes [remote] (another device's game) in place of this device's if it's a copy of the same game further on
     * ([furtherOn]), or else was written later; but never a copy of a game finished here, and never one this app can't
     * read, rather than offering a Continue that can't load. One taken keeps its log in it.
     */
    suspend fun mergeCloud(remote: Stamped<String?>) {
        awaitWrites()
        val remoteGame = remote.value?.let { readableGame(it) ?: return }
        logLock.withLock {
            var taken = false
            dataStore.edit { prefs ->
                if (remoteGame?.id != null && remoteGame.id == prefs[FINISHED_KEY]) return@edit
                val local = Stamped(prefs[GAME_KEY], prefs[STAMP_KEY] ?: 0)
                val localGame = local.value?.let(::readableGame)
                if (!furtherOn(remoteGame, localGame) && (remote.atEpochMillis <= local.atEpochMillis || furtherOn(localGame, remoteGame))) return@edit
                remote.value?.let { prefs[GAME_KEY] = it } ?: prefs.remove(GAME_KEY)
                prefs.remove(LOG_SIZE_KEY)
                prefs[STAMP_KEY] = maxOf(remote.atEpochMillis, local.atEpochMillis)
                taken = true
            }
            if (taken) forgetLog()
        }
    }

    /** Forgets the saved game, its log, and its stamps, as on a device that never had one: for another account signing in. */
    suspend fun wipe() {
        awaitWrites()
        logLock.withLock {
            dataStore.edit { it.clear() }
            forgetLog()
        }
    }

    private suspend fun awaitWrites() {
        discardChecked.await()
        pending.value?.let { queued -> written.first { it >= queued.sequence } }
    }

    /** One queued write, numbered in the order asked for. */
    private sealed interface Pending {
        val sequence: Int

        data class Save(val game: StartedGame, override val sequence: Int) : Pending

        /** [finished]: the id of the game just over, or null. */
        data class Clear(val finished: String?, override val sequence: Int) : Pending
    }

    private fun Pending?.nextSequence(): Int = (this?.sequence ?: 0) + 1

    private companion object {
        val GAME_KEY = stringPreferencesKey("game")
        val STAMP_KEY = longPreferencesKey("saved_at")

        /** The [StartedGame.id] of the last game finished here. */
        val FINISHED_KEY = stringPreferencesKey("finished_id")

        /** How many entries the saved game's move log has, in [log]: none where the log is in the game. */
        val LOG_SIZE_KEY = intPreferencesKey("log_size")
    }

    /** [size] entries of game [gameId]'s log ("" for a game with no id), the [last] of them, null for none. */
    private class WrittenLog(val gameId: String, val size: Int, val last: LogEntry?)
}

/**
 * The crash handler's request, which outlives the process it was made in, to remove a saved game that can't be resumed
 * ([net.zodac.ludoplus.app.ResumeAttempt]).
 */
interface SavedGameDiscard {

    fun isRequested(): Boolean

    /** The saved game has gone: the request is over. */
    fun done()

    /** No such request is ever made. */
    object None : SavedGameDiscard {
        override fun isRequested(): Boolean = false

        override fun done() = Unit
    }
}

/**
 * Of [a] and [b], the one that is a copy of the same game as the other (the same [StartedGame.id]) further on: more
 * [StartedGame.steps]. Of two copies of one game the further one wins whatever their stamps, so a copy set back by a
 * device's clock, or kept on another device, never takes back a move. Null when they're as far on, either is cleared,
 * can't be read, or has no id. Each is read once.
 */
internal fun furtherOn(a: Stamped<String?>, b: Stamped<String?>): Stamped<String?>? {
    val ours = a.value?.let(::readableGame)
    val theirs = b.value?.let(::readableGame)
    return when {
        furtherOn(ours, theirs) -> a
        furtherOn(theirs, ours) -> b
        else -> null
    }
}

/** Whether [a] is a copy of the same game as [b] further on ([furtherOn]): false when either is null or has no id. */
private fun furtherOn(a: StartedGame?, b: StartedGame?): Boolean = a?.id != null && b != null && a.id == b.id && a.steps > b.steps

private fun readableGame(json: String): StartedGame? = runCatching { SavedGameJson.decode(json) }.getOrNull()
