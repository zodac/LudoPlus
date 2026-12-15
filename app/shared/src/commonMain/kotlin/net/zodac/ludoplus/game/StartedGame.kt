package net.zodac.ludoplus.game

import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType

/**
 * A game being played: its [mode], its [players] in seat order (each sits at the seat of their index), its [state], and
 * the player who went [first]. It started at [startedAtEpochMillis], and has been on screen for [playMillis].
 * [finishMillis] holds, for each player placed, the [playMillis] when they were: when they brought every pawn home, or
 * for the last, when the game ended.
 */
data class StartedGame(
    val mode: GameMode,
    val players: List<PlayerConfig>,
    val state: GameState,
    val first: Int = 0,
    val startedAtEpochMillis: Long = 0,
    val playMillis: Long = 0,
    val finishMillis: Map<Int, Long> = emptyMap(),
    /** The name of the custom mode a game saved before they were removed was started in, shown as its title: null for any other game. */
    val customName: String? = null,
    /**
     * The game's own id, random and kept by every copy of it: a merge of two saves tells two copies of one game from two
     * games by it. Null for a game with none (the tutorial's).
     */
    val id: String? = null,
    /** How many times its [state] has changed since it started: of two copies of one game, the one with more is further on. */
    val steps: Int = 0,
    /**
     * The seat this phone plays, on a guest's phone in an online game (`.claude/NETPLAY.md`): every other seat is played
     * elsewhere. Null on the host and in a game on one phone. Never saved.
     */
    val guestSeat: Int? = null,
    /**
     * The seat of this phone's own player (its records' and achievements' player) in a game played on it: 0, but in an
     * online game a guest's phone carried on offline, where it's the seat the guest had. Saved with the game.
     */
    val mySeat: Int = 0,
    /**
     * Every move in the game so far, first first ([MoveLog]): saved with it, but not sent to an online guest, whose phone
     * builds its own from the host's states as they come.
     */
    val log: List<LogEntry> = emptyList(),
    /** An online game's players coming and going ([LogNote]), shown in its log among the moves: each phone's own, never saved or sent. */
    val notes: List<LogNote> = emptyList(),
    /**
     * What player 1's [AchievementTracker] had kept of the game as it was saved: only on the game's way to and from its save,
     * null on the one being played (so never sent to an online guest), and on a game saved without it.
     */
    val achievements: AchievementMemory? = null,
) {
    /**
     * Whether the player whose turn it is isn't played by a person at this phone: the computer, an Online seat on the
     * host, or, on a guest's phone, anyone but its own seat. The screen takes no roll or move for them.
     */
    val currentPlaysElsewhere: Boolean
        get() = if (guestSeat != null) state.current != guestSeat else players[state.current].type != PlayerType.HUMAN

    /**
     * The move made for the player whose turn it is while they have no choice to make ([LudoEngine.automaticMove]), so
     * the screen asks for no pick: null on a turn not played at this phone. Outside the tutorial, which makes none.
     */
    val automaticMove: Move? get() = if (currentPlaysElsewhere) null else LudoEngine.automaticMove(state)

    /**
     * Whether [seat] is played by a person at this phone, whose result its records keep: on a guest's phone only its own
     * seat ([guestSeat]), elsewhere every human seat.
     */
    fun isPlayedHere(seat: Int): Boolean = if (guestSeat != null) seat == guestSeat else players[seat].type == PlayerType.HUMAN

    /** Whether the player whose turn it is is the computer, which the host plays. */
    val currentIsComputer: Boolean get() = guestSeat == null && players[state.current].type == PlayerType.AI

    /** This game no longer online: the CPU plays every Online seat (another phone's) from now on. */
    fun withoutOnlineSeats(): StartedGame = copy(players = players.map { if (it.type == PlayerType.ONLINE) it.copy(type = PlayerType.AI) else it })

    /** Whether [other] is a copy of this game, maybe further on or behind: the same [id], started at the same moment. */
    fun isSameGameAs(other: StartedGame?): Boolean = other != null && other.id == id && other.startedAtEpochMillis == startedAtEpochMillis
}
