package net.zodac.ludoplus.game

import kotlin.math.abs

/**
 * One line of a game's move log: an [event] that changed the game (a move, a roll with no move, or a turn ended by a run of
 * roll-again rolls), when it happened ([atEpochMillis], on the phone's clock), and for a move that brought its owner's
 * last pawn home, the [place] they had then (null while their team wasn't yet placed). [ghostPushed] is how many squares back the ghost
 * its pawn landed on was pushed (0 for none), [haunted] the pawns a ghost caught as the turn ended, and [vanished] how many squares were
 * lost then. [turn] is which of its player's turns it was in, counted from 1, and so the
 * round of the table's turns (null where it isn't known).
 */
data class LogEntry(
    val event: GameEvent,
    val atEpochMillis: Long = 0,
    val place: Int? = null,
    val haunted: List<PawnRef> = emptyList(),
    val vanished: Int = 0,
    val turn: Int? = null,
    val ghostPushed: Int = 0,
)

/** What a [LogNote] tells of: an online game's players coming and going, not a move. */
enum class LogNoteKind {
    /** [LogNote.player]'s phone has left the game: the CPU plays their seat until it's back. */
    LEFT,

    /** [LogNote.player]'s phone is back in the game, playing their seat again. */
    BACK,

    /** Every other phone has left the game: the host's paused it until one comes back. */
    PAUSED,

    /** No phone came back to the paused game in time: it's no longer online, the CPU playing every seat that left. */
    ABANDONED,

    /**
     * The game is no longer online, the CPU playing the seats of other phones': carried on offline by a guest whose host is
     * gone, or by a host that couldn't open its room again.
     */
    OFFLINE,
}

/**
 * A line of an online game's log that isn't a move ([kind]): about [player] (null for the game as a whole), noted
 * [atEpochMillis] (on the phone's clock), when the log had [after] entries, so it's shown after the entry before that. Each
 * phone notes its own, and none is saved.
 */
data class LogNote(val kind: LogNoteKind, val player: Int?, val atEpochMillis: Long, val after: Int)

/** The game screen's log of every move in a game, built up one state at a time. */
object MoveLog {

    /**
     * [log], the log up to [before], carried on to [after]: empty at a game's start (no event yet), as it was where
     * [after]'s event is [before]'s, only a roll waiting for its move, or the choice not to swap, and otherwise with [after]'s event added, as
     * happening [at] (epoch millis).
     */
    fun next(log: List<LogEntry>, before: GameState?, after: GameState, at: Long): List<LogEntry> {
        val event = after.lastEvent ?: return emptyList()
        if (event is GameEvent.Rolled || event == before?.lastEvent || (event is GameEvent.Moved && event.keptPlace)) return log
        val place = (event as? GameEvent.Moved)?.takeIf { it.finished }?.let { after.placeOf(it.move.owner ?: it.player) }
        val turn = after.players[event.player].turns
        return log + LogEntry(event, at, place, after.ghostMove?.caught.orEmpty(), after.justLost.size, turn, after.ghostPush?.steps?.let(::abs) ?: 0)
    }

    /**
     * [log] with a turn for each entry that has none, counted back from [state], the game as the log leaves it: each player's
     * turns then, one fewer for each of their turns the log goes back over. For a game saved before entries kept their own.
     */
    fun withTurns(log: List<LogEntry>, state: GameState): List<LogEntry> {
        if (log.all { it.turn != null }) return log
        val turns = state.players.map { it.turns }.toIntArray()
        // A turn begun by a roll that is still waiting for its move has no entry yet.
        if (state.phase is TurnPhase.AwaitingMove && !state.phase.free && log.last().event.player != state.current) turns[state.current]--
        return log.indices.reversed().map { index ->
            val entry = log[index]
            val player = entry.event.player
            val turn = entry.turn ?: turns[player]
            // The same player's entries running on are one turn.
            if (index > 0 && log[index - 1].event.player != player) turns[player] = turn - 1
            entry.copy(turn = turn.takeIf { it > 0 })
        }.reversed()
    }
}
