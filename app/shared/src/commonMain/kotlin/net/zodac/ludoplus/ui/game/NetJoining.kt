package net.zodac.ludoplus.ui.game

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.zodac.ludoplus.game.PawnRef
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.netplay.GuestSession
import net.zodac.ludoplus.netplay.GuestState
import net.zodac.ludoplus.netplay.Joining
import net.zodac.ludoplus.netplay.LinkEvent
import net.zodac.ludoplus.netplay.LinkFailure
import net.zodac.ludoplus.netplay.NetCodec
import net.zodac.ludoplus.netplay.Netplay

/**
 * This phone in an online game another hosts ([GameViewModel]'s; `.claude/NETPLAY.md`): joining its room by code, its
 * rolls and moves sent to the host, and joining the room again when the link drops. Each of the host's games is handed to
 * [onGame], with this phone's seat; [pausableDelay] doesn't run while the game is off screen. [onOver] is called as a join
 * ends with no way back to its seat (refused, never linked, the host's game ended or gone): not as this phone leaves it.
 */
internal class NetJoining(
    private val scope: CoroutineScope,
    private val pausableDelay: suspend (millis: Long) -> Unit,
    private val onGame: (StartedGame) -> Unit,
    private val onOver: () -> Unit = {},
) {

    private var session: GuestSession? = null
    private var link: Joining? = null

    /** Follows the session's state, from [join] until [leave]. */
    private var following: Job? = null

    private val _guestState = MutableStateFlow<GuestState?>(null)

    /** Where this phone is in a game it joined, or null while it hasn't joined one. */
    val guestState: StateFlow<GuestState?> = _guestState.asStateFlow()

    private val _away = MutableStateFlow<Set<Int>>(emptySet())

    /** The seats whose phone has left the game this phone joined, as the host last said: the CPU plays them until they're back. */
    val away: StateFlow<Set<Int>> = _away.asStateFlow()

    private val _code = MutableStateFlow<String?>(null)

    /** The join code of the room this phone joined, from [join] until [clear]; null otherwise. */
    val code: StateFlow<String?> = _code.asStateFlow()

    /** Whether this phone has joined a game: from [join] until [leave]. Its rolls and moves are then the host's to make. */
    val isJoined: Boolean get() = session != null

    /** While reconnecting: the time left before giving up, and the wait before joining the room again. */
    private var reconnectTimeout: Job? = null
    private var retry: Job? = null

    /** While reconnecting: links to the room again, after a wait. */
    private var relink: (() -> Unit)? = null

    /** Joins the room under [code] over [netplay] as [name] in [colour] (the host may give another): see [guestState]. */
    fun join(netplay: Netplay, code: String, name: String, colour: PlayerColour?) {
        if (session != null) return
        // A host that won't have this phone back has given its seat up: there's no other room to try.
        val joined = GuestSession(onRejoinRefused = { session?.giveUp() }) { message -> link?.send(NetCodec.encode(message)) }
        session = joined
        _code.value = code
        link(netplay, joined, code, name) { joined.hello(name, colour) }
        following = scope.launch {
            joined.state.collect { state ->
                _guestState.value = state
                if (state is GuestState.Playing) {
                    onGame(state.game.copy(guestSeat = state.seat))
                    _away.value = state.away
                }
                if (state is GuestState.Reconnecting) reconnect(netplay, joined, code, name) else stopReconnecting()
                // Leaving stops this following before its Ended is seen: an Ended here is the host's.
                if (state is GuestState.Refused || state is GuestState.Failed || state == GuestState.Lost || state == GuestState.Ended) onOver()
            }
        }
    }

    /** Asks the host for this phone's roll. */
    fun roll() {
        session?.roll()
    }

    /** Asks the host for this phone's move of [pawn] ([owner]'s, with [die], landed on [swap]). */
    fun move(pawn: Int, owner: Int?, die: Int?, swap: PawnRef?) {
        session?.move(pawn, owner, die, swap)
    }

    /** Leaves the game joined, telling its host. */
    fun leave() {
        session?.leave()
        // The session's last state, Ended, is shown before it stops being followed.
        session?.let { _guestState.value = it.state.value }
        following?.cancel()
        following = null
        stopReconnecting()
        link?.close()
        session = null
        link = null
    }

    /** Forgets a join that's over (left, refused, failed, or lost), so another can be made: [guestState] back to null. */
    fun clear() {
        if (session != null) leave()
        _guestState.value = null
        _code.value = null
        _away.value = emptySet()
    }

    /** Links [joined] to the room under [code] as [name], [onConnected] once it's up: its events count only while it's the link of the moment. */
    private fun link(netplay: Netplay, joined: GuestSession, code: String, name: String, onConnected: () -> Unit) {
        var made: Joining? = null
        made = netplay.join(code, name) { event ->
            if (link !== made) return@join
            when (event) {
                is LinkEvent.Connected -> onConnected()
                is LinkEvent.Received -> joined.received(event.bytes)
                is LinkEvent.Disconnected -> {
                    link = null
                    joined.lost(event.failure)
                    // A room gone is a game over: no host to wait for, as is a phone the relay won't let in. Otherwise
                    // a new link that failed is tried again, after a wait (the host may be away for a moment, or this phone).
                    if (event.failure in FINAL_FAILURES) joined.giveUp() else relink?.invoke()
                }
            }
        }
        link = made
    }

    /**
     * Joins the room under [code] again, and, once linked, asks for [joined]'s seat back: a link that fails is tried again
     * every [REJOIN_RETRY_MILLIS], for [RECONNECT_MILLIS] at most (each while the game is on screen), then it gives up.
     */
    private fun reconnect(netplay: Netplay, joined: GuestSession, code: String, name: String) {
        if (reconnectTimeout != null) return
        link?.close()
        link = null
        val tryLink = { link(netplay, joined, code, name, joined::rejoin) }
        relink = {
            retry?.cancel()
            retry = scope.launch {
                pausableDelay(REJOIN_RETRY_MILLIS)
                if (link == null) tryLink()
            }
        }
        tryLink()
        reconnectTimeout = scope.launch {
            pausableDelay(RECONNECT_MILLIS)
            joined.giveUp()
        }
    }

    private fun stopReconnecting() {
        relink = null
        retry?.cancel()
        retry = null
        reconnectTimeout?.cancel()
        reconnectTimeout = null
    }

    companion object {
        /**
         * How long a guest whose link dropped tries to join its room again before giving up (while the game is on screen):
         * long enough for a host that left to come back to it ([NetHosting.ABANDON_MILLIS], as long as a host waits for its guests).
         */
        const val RECONNECT_MILLIS = NetHosting.ABANDON_MILLIS

        /** How long a guest reconnecting waits after a failed link before trying again. */
        const val REJOIN_RETRY_MILLIS = 3_000L

        /** The failures a guest reconnecting doesn't try again after: no room left, or a phone the relay won't let in. */
        private val FINAL_FAILURES = setOf(LinkFailure.NO_ROOM, LinkFailure.UNVERIFIED)
    }
}
