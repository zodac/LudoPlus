package net.zodac.ludoplus.ui.game

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.game.TurnPhase
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.netplay.GuestAction
import net.zodac.ludoplus.netplay.HostSession
import net.zodac.ludoplus.netplay.HostedRoom
import net.zodac.ludoplus.netplay.Hosting
import net.zodac.ludoplus.netplay.LinkEvent
import net.zodac.ludoplus.netplay.LinkFailure
import net.zodac.ludoplus.netplay.LobbySeat
import net.zodac.ludoplus.netplay.NetCodec
import net.zodac.ludoplus.netplay.Netplay
import net.zodac.ludoplus.netplay.SeatKind

/**
 * This phone hosting an online game ([GameViewModel]'s; `.claude/NETPLAY.md`): the lobby, the guests' rolls and moves, a
 * guest's turn timed, and the seats whose phone is away. With every guest's phone gone the game is [paused], and after
 * [ABANDON_MILLIS] of that it stops being online ([onAbandoned]). The game itself is the [table]'s.
 *
 * A game under way keeps its room when this phone leaves it ([leave]), for Continue to open again ([reopen]): what that
 * takes is handed to [onRoomKept] as it changes, and null once the room is closed. A room that can't be opened again is
 * [onReopenFailed].
 */
internal class NetHosting(
    private val table: GameTable,
    private val onAbandoned: () -> Unit = {},
    private val onRoomKept: (HostedRoom?) -> Unit = {},
    private val onReopenFailed: () -> Unit = {},
) {


    private var session: HostSession? = null
    private var link: Hosting? = null

    /** What [open] runs for the session, cancelled by [close]: the lobby, the guests' actions, and a guest's turn timed. */
    private var sessionJob: Job? = null

    private val _awaySeats = MutableStateFlow<Set<Int>>(emptySet())

    /** The Online seats whose phone has dropped out of or left the game this phone hosts: the CPU plays them until they're back. */
    val awaySeats: StateFlow<Set<Int>> = _awaySeats.asStateFlow()

    /** The seat whose guest let its turn run out ([GUEST_TURN_MILLIS]): the CPU plays the rest of that turn for it. */
    private var timedOutSeat: Int? = null
    private var guestTurn: Job? = null
    private var guestTurnState: GameState? = null

    private val _paused = MutableStateFlow(false)

    /**
     * Whether the game this phone hosts is paused: every Online seat's phone has left it, so nobody plays (here or by the
     * CPU) until one comes back, or for [ABANDON_MILLIS], when the game stops being online, the CPU playing those seats.
     */
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    /** Ends the online game once it's been [paused] for [ABANDON_MILLIS]. */
    private var abandoning: Job? = null

    private val _lobby = MutableStateFlow<List<LobbySeat>?>(null)

    /** The lobby's table while this phone hosts, or null while it doesn't. */
    val lobby: StateFlow<List<LobbySeat>?> = _lobby.asStateFlow()

    private val _code = MutableStateFlow<String?>(null)

    /** The room's join code while this phone hosts, once it has one; null otherwise. */
    val code: StateFlow<String?> = _code.asStateFlow()

    private val _failure = MutableStateFlow<LinkFailure?>(null)

    /** Why the room couldn't be opened, while this phone is trying to host; null otherwise. */
    val failure: StateFlow<LinkFailure?> = _failure.asStateFlow()

    private val _offline = MutableStateFlow(false)

    /**
     * Whether this phone, hosting, has lost its own connection: its guests wait for it, and their turns aren't timed
     * until it's back.
     */
    val offline: StateFlow<Boolean> = _offline.asStateFlow()

    /** Whether this phone is hosting: from [open] until [close]. */
    val isOpen: Boolean get() = session != null

    private val started: HostSession? get() = session?.takeIf { it.started }

    /**
     * Opens a room over [netplay] for [hostName]'s game, with [players] at the table: each Online seat open until a guest
     * takes it ([lobby]), by the room's [code]. Until [close].
     */
    fun open(netplay: Netplay, hostName: String, players: List<PlayerConfig>) {
        if (session != null) return
        val seats = players.map { player ->
            val kind = when (player.type) {
                PlayerType.HUMAN -> SeatKind.HOST
                PlayerType.AI -> SeatKind.CPU
                PlayerType.ONLINE -> SeatKind.ONLINE
            }
            LobbySeat(kind, player.name.takeUnless { kind == SeatKind.ONLINE }, player.colour)
        }
        lateinit var hosting: Hosting
        follow(netplay, hostName, HostSession(seats) { endpoint, message -> hosting.send(endpoint, NetCodec.encode(message)) }, code = null) { hosting = it }
    }

    /**
     * Opens again the [room] this phone left ([leave]) for the game under way, [game] (the [table]'s), over [netplay] as
     * [hostName]: every Online seat away, the game [paused], until each phone comes back to its own.
     */
    fun reopen(netplay: Netplay, hostName: String, room: HostedRoom, game: StartedGame) {
        if (session != null) return
        lateinit var hosting: Hosting
        val resumed = HostSession.resumed(room) { endpoint, message -> hosting.send(endpoint, NetCodec.encode(message)) }
        follow(netplay, hostName, resumed, room.code) { hosting = it }
        _awaySeats.value = resumed.away.value
        gameChanged(game)
    }

    /** Links [opened] to a room over [netplay] (the one under [code], with one), handing [linked] its link, and follows it. */
    private fun follow(netplay: Netplay, hostName: String, opened: HostSession, code: String?, linked: (Hosting) -> Unit) {
        val hosting = netplay.host(hostName, code) { event ->
            when (event) {
                is LinkEvent.Connected -> opened.connected(event.endpoint)
                is LinkEvent.Received -> opened.received(event.endpoint, event.bytes)
                is LinkEvent.Disconnected -> opened.disconnected(event.endpoint)
            }
        }
        linked(hosting)
        session = opened
        link = hosting
        sessionJob = table.scope.launch {
            launch { combine(opened.claims, opened.seats, hosting.code) { _, _, _ -> }.collect { keepRoom() } }
            launch { opened.seats.collect { _lobby.value = it } }
            launch {
                opened.away.collect {
                    _awaySeats.value = it
                    updatePaused()
                }
            }
            launch { hosting.code.collect { _code.value = it } }
            launch {
                hosting.failure.collect {
                    _failure.value = it
                    if (it != null && code != null) onReopenFailed()
                }
            }
            launch { hosting.connected.collect(::connectionChanged) }
            opened.actions.collect(::onGuestAction)
        }
    }

    /** Starts the lobby's game, once every Online seat is taken: its seats, or null otherwise. */
    fun start(): List<LobbySeat>? {
        val opened = session ?: return null
        if (!opened.start()) return null
        keepRoom()
        return opened.seats.value
    }

    /** Hands [onRoomKept] what opening the room again would take, once the game has started. */
    private fun keepRoom() {
        val opened = started ?: return
        val code = link?.code?.value ?: return
        onRoomKept(opened.room(code))
    }

    /** Game Over's Play Again in a game this phone hosts: the same seats, or null when it hosts none. */
    fun playAgainSeats(): List<LobbySeat>? {
        val opened = started ?: return null
        timedOutSeat = null
        return opened.seats.value
    }

    /** Sends [game] to the guests. */
    fun send(game: StartedGame) {
        session?.gameChanged(game)
    }

    /** [game] is now the one being played: the guests are sent it, and a guest whose turn it is is timed. */
    fun gameChanged(game: StartedGame) {
        val opened = started ?: return
        opened.gameChanged(game)
        if (timedOutSeat != game.state.current) timedOutSeat = null
        updatePaused()
        if (!_paused.value) timeGuestTurn(game)
    }

    /**
     * Pauses the game once every Online seat's phone has left it, and carries it on as one comes back: while paused,
     * nobody plays, and after [ABANDON_MILLIS] of the game on screen it stops being online.
     */
    private fun updatePaused() {
        val game = table.game
        val online = game?.players?.indices?.filter { game.players[it].type == PlayerType.ONLINE }.orEmpty()
        val paused = started != null && game != null && !game.state.isFinished && online.isNotEmpty() && online.all { it in _awaySeats.value }
        if (paused == _paused.value) return
        _paused.value = paused
        if (paused) {
            guestTurn?.cancel()
            guestTurn = null
            guestTurnState = null
            table.stopCpuTurn()
            abandoning = table.scope.launch {
                table.pausableDelay(ABANDON_MILLIS)
                abandon()
            }
        } else {
            abandoning?.cancel()
            abandoning = null
            game?.let(::timeGuestTurn)
            table.playCpuTurn()
        }
    }

    /** Nobody came back to the paused game: it stops being online, its room closed, the CPU playing every Online seat for good. */
    private fun abandon() {
        abandoning = null
        val game = table.game ?: return
        table.commit(game.withoutOnlineSeats())
        onAbandoned()
        close()
        table.playCpuTurn()
    }

    /** Whether the computer plays the current player's turn for its guest: an Online seat whose phone is away, or whose turn has run out. */
    fun computerPlaysFor(game: StartedGame): Boolean {
        val seat = game.state.current
        val opened = started ?: return false
        return game.players[seat].type == PlayerType.ONLINE && (seat in opened.away.value || seat == timedOutSeat)
    }

    /** Stops hosting: every guest is told the session is over, and the room is closed. */
    fun close() {
        if (session != null) onRoomKept(null)
        session?.end()
        link?.close()
        stop()
    }

    /**
     * Stops hosting for now: a game under way keeps its room, its guests waiting for this phone, for Continue to open again
     * ([reopen]); anything else is [close]d.
     */
    fun leave() {
        val game = table.game
        if (started == null || game == null || game.state.isFinished) {
            close()
            return
        }
        link?.leave()
        stop()
    }

    private fun stop() {
        sessionJob?.cancel()
        sessionJob = null
        guestTurn?.cancel()
        guestTurn = null
        guestTurnState = null
        timedOutSeat = null
        abandoning?.cancel()
        abandoning = null
        _paused.value = false
        session = null
        link = null
        _lobby.value = null
        _code.value = null
        _failure.value = null
        _offline.value = false
        _awaySeats.value = emptySet()
    }

    /**
     * This phone's own connection is down ([connected] false) or back: a guest's turn isn't timed while it's down, as the
     * guest can't play it, and is timed afresh once it's back.
     */
    private fun connectionChanged(connected: Boolean) {
        _offline.value = !connected
        if (!connected) {
            guestTurn?.cancel()
            guestTurn = null
            guestTurnState = null
        } else {
            table.game?.let { if (started != null) timeGuestTurn(it) }
        }
    }

    /**
     * Gives a guest whose turn it is [GUEST_TURN_MILLIS] (while the game is on screen) for each roll and move, warning it
     * [TURN_WARNING_MILLIS] before the end: one it doesn't make by then, the CPU makes, and the rest of the turn with it.
     */
    private fun timeGuestTurn(game: StartedGame) {
        val waiting = !_offline.value && !_paused.value && !game.state.isFinished && game.players[game.state.current].type == PlayerType.ONLINE &&
            !computerPlaysFor(game)
        if (waiting && guestTurn?.isActive == true && guestTurnState == game.state) return
        guestTurn?.cancel()
        guestTurn = null
        if (!waiting) return
        guestTurnState = game.state
        guestTurn = table.scope.launch {
            table.pausableDelay(GUEST_TURN_MILLIS - TURN_WARNING_MILLIS)
            if (table.game?.state != game.state) return@launch
            session?.turnEnding(game.state.current)
            table.pausableDelay(TURN_WARNING_MILLIS)
            guestTurn = null
            if (table.game?.state != game.state) return@launch
            timedOutSeat = game.state.current
            table.playCpuTurn()
        }
    }

    /**
     * A guest's roll, move, leaving, or link dropping or coming back, checked as a tap at this phone is, from its own seat
     * on its own turn. A guest's roll or move takes back a turn that ran out.
     */
    private fun onGuestAction(action: GuestAction) {
        val game = table.game ?: return
        if (game.players.getOrNull(action.seat)?.type != PlayerType.ONLINE) return
        val theirTurn = game.state.current == action.seat
        when (action) {
            is GuestAction.Left, is GuestAction.Away -> {
                timeGuestTurn(game)
                table.playCpuTurn()
            }
            is GuestAction.Back -> {
                val named = if (game.players[action.seat].name == action.name) {
                    game
                } else {
                    game.copy(players = game.players.mapIndexed { seat, it -> if (seat == action.seat) it.copy(name = action.name) else it })
                }
                if (named !== game) table.commit(named)
                if (theirTurn) takeBackTurn(named)
            }
            is GuestAction.Roll -> {
                if (!theirTurn || game.state.phase != TurnPhase.AwaitingRoll) return
                takeBackTurn(game)
                table.update(table.rolled(game.state))
            }
            is GuestAction.Move -> {
                val phase = game.state.phase as? TurnPhase.AwaitingMove ?: return
                if (!theirTurn || phase.moves.none { it.pawn == action.pawn && it.owner == action.owner && (action.die == null || it.roll == action.die) && it.swap == action.swap }) return
                takeBackTurn(game)
                table.update(LudoEngine.move(game.state, action.pawn, action.owner, action.die, action.swap))
            }
        }
    }

    /** The current guest plays its own turn again: the CPU's, if it was playing it, stops, and the guest's time starts. */
    private fun takeBackTurn(game: StartedGame) {
        timedOutSeat = null
        table.stopCpuTurn()
        timeGuestTurn(game)
    }

    companion object {
        /** How long a guest has for each roll and move before the CPU makes it. */
        const val GUEST_TURN_MILLIS = 60_000L

        /** How long before a guest's turn runs out ([GUEST_TURN_MILLIS]) the host warns it. */
        const val TURN_WARNING_MILLIS = 15_000L

        /**
         * How long a game [paused] with every guest's phone gone waits for one to come back, while it's on screen, before
         * it stops being online.
         */
        const val ABANDON_MILLIS = 5 * 60_000L
    }
}
