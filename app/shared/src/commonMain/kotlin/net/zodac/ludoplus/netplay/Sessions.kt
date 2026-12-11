package net.zodac.ludoplus.netplay

import kotlin.uuid.Uuid
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import net.zodac.ludoplus.data.game.SavedGameJson
import net.zodac.ludoplus.game.PawnRef
import net.zodac.ludoplus.game.TurnPhase
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.model.sanitizePlayerName
import net.zodac.ludoplus.game.StartedGame

/** What a guest's player asked the host to do, from [seat]: the host checks it as it checks a tap. */
sealed interface GuestAction {
    val seat: Int

    data class Roll(override val seat: Int) : GuestAction

    data class Move(override val seat: Int, val pawn: Int, val owner: Int?, val die: Int?, val swap: PawnRef? = null) : GuestAction

    /** The guest at [seat] left a game under way: the CPU plays its seat until its phone is [Back]. */
    data class Left(override val seat: Int) : GuestAction

    /** The guest at [seat] lost its link to a game under way: the CPU plays its seat until it's [Back]. */
    data class Away(override val seat: Int) : GuestAction

    /** The guest at [seat], [Left] or [Away] until now, is linked again, and plays its seat, under [name]. */
    data class Back(override val seat: Int, val name: String) : GuestAction
}

/**
 * The host's side of an online session, as a state machine: the lobby filling its [SeatKind.ONLINE] seats from guests'
 * [NetMessage.Hello]s, then, once [start]ed, each guest's actions passed on ([actions]) and each new state of the game
 * sent to every guest ([gameChanged]). A guest whose link drops in the game, or who leaves it, is [away] until its phone
 * comes back, at any time before the session ends, to the seat it had, under the name it now gives. A seat is its phone's:
 * the one that took it gets it back, by the transport's id for it (the relay's anonymous uid, which another phone can't
 * use) or its [NetMessage.Welcome]'s token, and no other phone does, whatever name it gives. [send] hands a message to the
 * transport for one guest, by its id; [newToken] makes each seat's token. No network here: the transport ([Netplay])
 * calls [connected], [received], and [disconnected]. Main thread only. A game's session is kept as its [room], and made
 * again from it ([resumed]) when the host comes back to a room it left.
 */
class HostSession(
    seats: List<LobbySeat>,
    private val newToken: () -> String = { Uuid.random().toHexString() },
    private val send: (endpoint: String, NetMessage) -> Unit,
) {

    private val mutableSeats = MutableStateFlow(seats)

    /** The table as it stands: every seat, a guest's named once taken. */
    val seats: StateFlow<List<LobbySeat>> = mutableSeats.asStateFlow()

    /** Each guest's seat, by its id: a guest is here from its [NetMessage.Welcome] until it leaves. */
    private val guests = LinkedHashMap<String, Int>()

    /** Each taken seat's token, by seat: forgotten as its seat opens again in the lobby. */
    private val tokens = HashMap<Int, String>()

    /** Each taken seat's phone, by the transport's id for it: forgotten as its seat opens again in the lobby. */
    private val owners = HashMap<Int, String>()

    private val mutableClaims = MutableStateFlow<Map<Int, SeatClaim>>(emptyMap())

    /** Each taken seat's token and phone, by seat, as they change. */
    val claims: StateFlow<Map<Int, SeatClaim>> = mutableClaims.asStateFlow()

    private fun claimsChanged() {
        mutableClaims.value = tokens.mapValues { (seat, token) -> SeatClaim(token, owners[seat].orEmpty()) }
    }

    /** What a host keeps of this session, for the room under [code], to make it again ([resumed]). */
    fun room(code: String): HostedRoom = HostedRoom(code, mutableSeats.value, mutableClaims.value)

    private val mutableAway = MutableStateFlow<Set<Int>>(emptySet())

    /** The seats whose guest's phone dropped out of or left the game, and hasn't come back yet: the CPU plays them meanwhile. */
    val away: StateFlow<Set<Int>> = mutableAway.asStateFlow()

    /** The last game sent, for a guest coming back. */
    private var lastGame: NetMessage.Game? = null

    private val mutableActions = MutableSharedFlow<GuestAction>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Each guest's roll, move, or leaving, once the game has started, in the order they arrived. */
    val actions: SharedFlow<GuestAction> = mutableActions.asSharedFlow()

    /** Whether the game has started: no guest joins after, and a leaving guest's seat goes to the CPU. */
    var started: Boolean = false
        private set

    private var gameNumber = 0

    /** Whether every Online seat has a guest in it: the host can start only then. */
    val full: Boolean get() = mutableSeats.value.none { it.open }

    /** The seats a guest is playing, while they're connected. */
    val guestSeats: Set<Int> get() = guests.values.toSet()

    /** A guest's link is up: it isn't seated until its [NetMessage.Hello]. */
    fun connected(endpoint: String) = Unit

    fun received(endpoint: String, bytes: ByteArray) {
        NetCodec.decode(bytes)?.let { handle(endpoint, it) }
    }

    fun handle(endpoint: String, message: NetMessage) {
        when (message) {
            is NetMessage.Hello -> hello(endpoint, message)
            NetMessage.Roll -> guests[endpoint]?.takeIf { started }?.let { mutableActions.tryEmit(GuestAction.Roll(it)) }
            is NetMessage.Move -> guests[endpoint]?.takeIf { started }?.let {
                mutableActions.tryEmit(GuestAction.Move(it, message.pawn, message.owner, message.die, message.swap))
            }
            NetMessage.Leave -> left(endpoint)
            // A host's message, sent to a host: nothing to do.
            else -> Unit
        }
    }

    private fun hello(endpoint: String, hello: NetMessage.Hello) {
        val returning = hello.token?.let { token -> tokens.entries.firstOrNull { it.value == token }?.key }
            ?: owners.entries.firstOrNull { it.value == endpoint }?.key
        if (started && returning != null && hello.protocol == PROTOCOL_VERSION) {
            rejoin(endpoint, returning, hello.name)
            return
        }
        val refusal = when {
            hello.protocol != PROTOCOL_VERSION -> RefusedReason.VERSION
            // Coming back to a seat this host never gave: the room's an older one's, or the seat was given up.
            started || hello.token != null -> RefusedReason.STARTED
            endpoint in guests -> null
            mutableSeats.value.none { it.open } -> RefusedReason.FULL
            else -> null
        }
        if (refusal != null) {
            send(endpoint, NetMessage.Refused(refusal))
            return
        }
        val seat = guests[endpoint] ?: mutableSeats.value.indexOfFirst { it.open }.also { guests[endpoint] = it }
        val token = tokens.getOrPut(seat, newToken)
        owners[seat] = endpoint
        claimsChanged()
        val name = guestName(hello.name)
        mutableSeats.value = mutableSeats.value.mapIndexed { index, lobbySeat ->
            if (index != seat) return@mapIndexed lobbySeat
            // The guest's colour where no other seat has it; the seat's own otherwise.
            val colour = hello.colour?.takeIf { wanted -> mutableSeats.value.withIndex().none { (other, it) -> other != seat && it.colour == wanted } }
            lobbySeat.copy(name = name, colour = colour ?: lobbySeat.colour)
        }
        send(endpoint, NetMessage.Welcome(seat, token))
        broadcast(NetMessage.Lobby(mutableSeats.value))
    }

    /**
     * The guest at [endpoint] comes back to [seat] under [name] (its name as it now gives it), the game under way sent it at
     * once. A link of the seat's that the transport hasn't yet seen drop is forgotten.
     */
    private fun rejoin(endpoint: String, seat: Int, name: String) {
        guests.entries.removeAll { it.value == seat && it.key != endpoint }
        guests[endpoint] = seat
        owners[seat] = endpoint
        claimsChanged()
        val named = guestName(name)
        mutableSeats.value = mutableSeats.value.mapIndexed { index, it -> if (index == seat) it.copy(name = named) else it }
        send(endpoint, NetMessage.Welcome(seat, checkNotNull(tokens[seat])))
        if (seat in mutableAway.value) {
            mutableAway.value -= seat
            // The game it's sent comes with the seat no longer away, and the host's next carries the name.
            mutableActions.tryEmit(GuestAction.Back(seat, named))
            resend()
        } else {
            lastGame?.let { send(endpoint, it) }
        }
    }

    /** [name], as a guest gave it, made a player's name. */
    private fun guestName(name: String) = sanitizePlayerName(name).trim().ifEmpty { DEFAULT_GUEST_NAME }

    /**
     * A guest's link is gone: its seat opens again in the lobby; in the game, it's [away], the CPU playing it until the
     * guest comes back.
     */
    fun disconnected(endpoint: String) {
        val seat = guests.remove(endpoint) ?: return
        if (!started) {
            open(seat)
            return
        }
        mutableAway.value += seat
        mutableActions.tryEmit(GuestAction.Away(seat))
        resend()
    }

    /** A guest left: its seat opens again in the lobby; in the game, the CPU plays it until its phone comes back. */
    private fun left(endpoint: String) {
        val seat = guests.remove(endpoint) ?: return
        if (!started) {
            open(seat)
            return
        }
        mutableAway.value += seat
        mutableActions.tryEmit(GuestAction.Left(seat))
        resend()
    }

    private fun open(seat: Int) {
        tokens.remove(seat)
        owners.remove(seat)
        claimsChanged()
        mutableSeats.value = mutableSeats.value.mapIndexed { index, it -> if (index == seat) it.copy(name = null) else it }
        broadcast(NetMessage.Lobby(mutableSeats.value))
    }

    /** Starts the game, once every Online seat is [full]: false otherwise, and nothing changes. */
    fun start(): Boolean {
        if (!full) return false
        started = true
        return true
    }

    /** Sends every guest the game as it now stands. */
    fun gameChanged(game: StartedGame) {
        val message = NetMessage.Game(++gameNumber, SavedGameJson.encode(game, withLog = false), mutableAway.value.sorted())
        lastGame = message
        broadcast(message)
    }

    /** Sends every guest the last game again, under a new number, with the seats away as they now are. */
    private fun resend() {
        val game = lastGame ?: return
        val message = game.copy(number = ++gameNumber, away = mutableAway.value.sorted())
        lastGame = message
        broadcast(message)
    }

    /** Tells the guest at [seat] that its turn is nearly up (`NetHosting.GUEST_TURN_MILLIS`). */
    fun turnEnding(seat: Int) {
        for ((endpoint, guestSeat) in guests) if (guestSeat == seat) send(endpoint, NetMessage.TurnEnding)
    }

    /** Ends the session for every guest. */
    fun end() {
        broadcast(NetMessage.Ended)
        guests.clear()
        tokens.clear()
        owners.clear()
        claimsChanged()
        mutableAway.value = emptySet()
    }

    private fun broadcast(message: NetMessage) {
        for (endpoint in guests.keys) send(endpoint, message)
    }

    companion object {
        /** A guest whose name is nothing but what [sanitizePlayerName] removes. */
        private const val DEFAULT_GUEST_NAME = "Guest" // i18n: not translated - a fallback name, as a typed one would be

        /**
         * The session of the game in [room], made again for its host coming back: started, and every Online seat away until
         * the phone that had it comes back to it. The game is the host's to send ([gameChanged]).
         */
        fun resumed(room: HostedRoom, newToken: () -> String = { Uuid.random().toHexString() }, send: (endpoint: String, NetMessage) -> Unit): HostSession =
            HostSession(room.seats, newToken, send).apply {
                for ((seat, claim) in room.claims) {
                    tokens[seat] = claim.token
                    if (claim.owner.isNotEmpty()) owners[seat] = claim.owner
                }
                claimsChanged()
                started = true
                mutableAway.value = room.seats.indices.filter { room.seats[it].kind == SeatKind.ONLINE }.toSet()
            }
    }
}

/** A taken seat's [token] ([NetMessage.Welcome]'s) and its [owner], the transport's id for the phone that took it. */
data class SeatClaim(val token: String, val owner: String)

/**
 * What a host keeps of its online game's room under [code], to open it again after leaving it (`.claude/NETPLAY.md`): the
 * [seats], and each taken seat's [claims], so each phone comes back to its own.
 */
data class HostedRoom(val code: String, val seats: List<LobbySeat>, val claims: Map<Int, SeatClaim>)

/** Where a guest is in a session. */
sealed interface GuestState {
    /** Its [NetMessage.Hello] sent, waiting for the host's answer. */
    data object Joining : GuestState

    /** Seated at [seat], waiting for the host to start; [seats] the table as the host last sent it. */
    data class Seated(val seat: Int, val seats: List<LobbySeat>) : GuestState

    /**
     * In the game, at [seat]: [game] as the host last sent it, and [away], the seats whose phone has left it (the CPU
     * playing them). [turnEnding] once the host has said this guest's turn is nearly up, until it sends the next game.
     */
    data class Playing(val seat: Int, val game: StartedGame, val turnEnding: Boolean = false, val away: Set<Int> = emptySet()) : GuestState

    /**
     * The link to the host dropped in the game, at [seat]: finding it again to take the seat back ([game] the last sent).
     * [hostAway] once the room is found with its host gone from it (left, or its connection lost): waiting for it to come back.
     */
    data class Reconnecting(val seat: Int, val game: StartedGame, val hostAway: Boolean = false) : GuestState

    data class Refused(val reason: RefusedReason) : GuestState

    /** The link to the host was never made: [failure] says why (no game under the code, or no way through to it). */
    data class Failed(val failure: LinkFailure) : GuestState

    /** The host ended the session. */
    data object Ended : GuestState

    /** The link to the host is gone, for good. */
    data object Lost : GuestState
}

/**
 * A guest's side of an online session, as a state machine: its [NetMessage.Hello], then the host's answers ([state]), and
 * its player's roll and move sent while it's their turn. A link [lost] in a game under way is [GuestState.Reconnecting]
 * until a new one [rejoin]s or it [giveUp]; a host that won't have it back calls [onRejoinRefused], and it stays
 * reconnecting until told to [giveUp]. [send] hands a message to the transport for the host, over the link of the
 * moment. No network here: the transport ([Netplay]) calls [received] and [lost]. Main thread only.
 */
class GuestSession(private val onRejoinRefused: () -> Unit = {}, private val send: (NetMessage) -> Unit) {

    private val mutableState = MutableStateFlow<GuestState>(GuestState.Joining)
    val state: StateFlow<GuestState> = mutableState.asStateFlow()

    /** The number of the last game the host sent: an older one, arriving late, is ignored. */
    private var gameNumber = 0

    /** The host's [NetMessage.Welcome] token: the way back to this guest's seat. */
    private var token: String? = null

    private var name = ""
    private var colour: PlayerColour? = null

    /** Asks the host for a seat, for a player called [name] in [colour], if it's free. */
    fun hello(name: String, colour: PlayerColour?) {
        this.name = name
        this.colour = colour
        send(NetMessage.Hello(PROTOCOL_VERSION, name, colour))
    }

    /** Asks the host, over a new link, for this guest's seat back, while [GuestState.Reconnecting]. */
    fun rejoin() {
        if (mutableState.value !is GuestState.Reconnecting) return
        send(NetMessage.Hello(PROTOCOL_VERSION, name, colour, token))
    }

    /** No longer looking for the host: the link is [GuestState.Lost] for good. */
    fun giveUp() {
        if (mutableState.value is GuestState.Reconnecting) mutableState.value = GuestState.Lost
    }

    fun received(bytes: ByteArray) {
        NetCodec.decode(bytes)?.let(::handle)
    }

    fun handle(message: NetMessage) {
        val now = mutableState.value
        mutableState.value = when (message) {
            is NetMessage.Welcome -> {
                if (now is GuestState.Reconnecting) {
                    // Back in its seat, the game it's sent next carrying on, whatever its number (a host that left counts
                    // afresh); or seated afresh, by a host that isn't its own.
                    if (message.token != token) onRejoinRefused() else gameNumber = 0
                    return
                }
                token = message.token
                GuestState.Seated(message.seat, (now as? GuestState.Seated)?.seats.orEmpty())
            }
            is NetMessage.Lobby -> (now as? GuestState.Seated)?.copy(seats = message.seats) ?: now
            is NetMessage.Game -> {
                val seat = seatOf(now) ?: return
                // The host resends its last game to a guest coming back: that one ends the reconnecting.
                if (message.number < gameNumber || (message.number == gameNumber && now !is GuestState.Reconnecting)) return
                val game = runCatching { SavedGameJson.decode(message.json) }.getOrNull() ?: return
                gameNumber = message.number
                GuestState.Playing(seat, game, away = message.away.toSet())
            }
            is NetMessage.Refused -> {
                if (now is GuestState.Reconnecting) {
                    onRejoinRefused()
                    return
                }
                GuestState.Refused(message.reason)
            }
            NetMessage.Ended -> GuestState.Ended
            NetMessage.TurnEnding -> {
                val playing = now as? GuestState.Playing ?: return
                if (playing.game.state.isFinished || playing.game.state.current != playing.seat) return
                playing.copy(turnEnding = true)
            }
            // A guest's message, sent to a guest: nothing to do.
            else -> now
        }
    }

    /**
     * The link to the host is gone, unless the session had already ended: in a game under way, until it's found again
     * ([GuestState.Reconnecting], [GuestState.Reconnecting.hostAway] once a try finds the host away); for good otherwise.
     * A link never made, while still joining, is [GuestState.Failed] for its [failure].
     */
    fun lost(failure: LinkFailure? = null) {
        mutableState.value = when (val now = mutableState.value) {
            is GuestState.Reconnecting -> if (failure == LinkFailure.HOST_AWAY && !now.hostAway) now.copy(hostAway = true) else return
            GuestState.Ended, is GuestState.Refused, is GuestState.Failed -> return
            GuestState.Joining -> if (failure != null) GuestState.Failed(failure) else GuestState.Lost
            is GuestState.Playing -> if (now.game.state.isFinished) GuestState.Lost else GuestState.Reconnecting(now.seat, now.game)
            else -> GuestState.Lost
        }
    }

    /** Rolls, while it's this guest's player's turn to. */
    fun roll() {
        val playing = mutableState.value as? GuestState.Playing ?: return
        if (playing.game.state.current == playing.seat && playing.game.state.phase == TurnPhase.AwaitingRoll) send(NetMessage.Roll)
    }

    /** Moves [pawn] (of [owner], a partner's) with [die], or landed on a Swap, swaps it with [swap], while it's this guest's player's turn to. */
    fun move(pawn: Int, owner: Int? = null, die: Int? = null, swap: PawnRef? = null) {
        val playing = mutableState.value as? GuestState.Playing ?: return
        if (playing.game.state.current == playing.seat && playing.game.state.phase is TurnPhase.AwaitingMove) send(NetMessage.Move(pawn, owner, die, swap))
    }

    /** Leaves the session. */
    fun leave() {
        send(NetMessage.Leave)
        mutableState.value = GuestState.Ended
    }

    private fun seatOf(state: GuestState): Int? = when (state) {
        is GuestState.Seated -> state.seat
        is GuestState.Playing -> state.seat
        is GuestState.Reconnecting -> state.seat
        else -> null
    }
}
