package net.zodac.ludoplus.netplay

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the shared app needs from a platform's way of linking phones over the internet (a relay: Firebase's Realtime
 * Database in the play app), and nothing that names it. A host opens a room under a join code ([JoinCode]); a guest
 * joins it by that code. Each platform implements it once; [NoNetplay] is the version for previews, tests, and builds
 * with none (the github app). It only moves bytes: what they say is [HostSession]'s and [GuestSession]'s. Every callback
 * comes on the main thread, and never before the call that set it off has returned. See `.claude/NETPLAY.md`.
 */
interface Netplay {

    /** Whether this device and build can play over it at all: Netplay's buttons show only where it can. */
    val available: Boolean

    /**
     * Opens a room for [name]'s game, telling [events] of each guest's link, by the guest's id: until [Hosting.close]. With
     * [code], opens again the room under it that this phone hosted and left ([Hosting.leave]), its guests linking again as
     * they come back; [Hosting.failure] [LinkFailure.NO_ROOM] if it's gone or another's.
     */
    fun host(name: String, code: String? = null, events: (LinkEvent) -> Unit): Hosting

    /**
     * Joins the room under [code] as [name], telling [events] of the link to its host: until [Joining.close]. A room that
     * isn't there, or can't be reached, is a [LinkEvent.Disconnected] with no [LinkEvent.Connected] before it, saying why.
     */
    fun join(code: String, name: String, events: (LinkEvent) -> Unit): Joining

    /** Removes the room this phone hosted and left ([Hosting.leave]), if there is one, once nobody will open it again. */
    fun tidy() = Unit
}

/** What happens on a link, by the other side's id: a guest's, on the host; the host's, on a guest. */
sealed interface LinkEvent {
    val endpoint: String

    data class Connected(override val endpoint: String) : LinkEvent

    data class Received(override val endpoint: String, val bytes: ByteArray) : LinkEvent {
        override fun equals(other: Any?): Boolean = other is Received && endpoint == other.endpoint && bytes.contentEquals(other.bytes)

        override fun hashCode(): Int = 31 * endpoint.hashCode() + bytes.contentHashCode()
    }

    /** The link is gone; or, with a [failure], it was never made. */
    data class Disconnected(override val endpoint: String, val failure: LinkFailure? = null) : LinkEvent
}

/**
 * How long a host whose own connection has come back waits for each guest that dropped meanwhile to join again, before
 * telling its session that guest is gone ([Hosting.connected]). A guest tries again every few seconds
 * (`NetJoining.REJOIN_RETRY_MILLIS`), so one still there is back well within it.
 */
const val HOST_RETURN_GRACE_MILLIS = 10_000L

/** Why a link was never made, or a room never opened. */
enum class LinkFailure {
    /** No room open under the code: never one, or closed. */
    NO_ROOM,

    /** The room is there, but its host has lost its connection: it may be back in a moment. */
    HOST_AWAY,

    /** This phone isn't on the internet. */
    OFFLINE,

    /** The relay can't be reached, or won't take another phone just now, though this phone is online. */
    BUSY,

    /** Google Play wouldn't vouch for this phone or this copy of the app, so the relay won't let it in. */
    UNVERIFIED,
}

/** A phone hosting: its room's [code], once it has one, and its links to its guests until [close]. */
interface Hosting {
    /** The room's join code: null until the room is open. */
    val code: StateFlow<String?>

    /** Why the room couldn't be opened, once that's known; null while it's opening or open. */
    val failure: StateFlow<LinkFailure?>

    /**
     * Whether the host's own connection is up. While it's down its guests aren't told apart as gone: they're waiting for
     * it, and each one not back soon after it returns is a [LinkEvent.Disconnected] then.
     */
    val connected: StateFlow<Boolean>

    fun send(endpoint: String, bytes: ByteArray)

    /** Closes the room: its guests' links drop, and it's gone. */
    fun close()

    /**
     * Leaves the room without closing it: its guests see the host gone away, as if its connection had dropped, until it's
     * opened again ([Netplay.host] with its code) or removed ([Netplay.tidy]).
     */
    fun leave()
}

/** A phone's link to the game it joined. */
interface Joining {
    fun send(bytes: ByteArray)

    fun close()
}

/** No netplay: previews, tests, and the github app. */
object NoNetplay : Netplay {
    override val available: Boolean = false

    override fun host(name: String, code: String?, events: (LinkEvent) -> Unit): Hosting = object : Hosting {
        override val code: StateFlow<String?> = MutableStateFlow(null)

        override val failure: StateFlow<LinkFailure?> = MutableStateFlow(null)

        override val connected: StateFlow<Boolean> = MutableStateFlow(true)

        override fun send(endpoint: String, bytes: ByteArray) = Unit

        override fun close() = Unit

        override fun leave() = Unit
    }

    override fun join(code: String, name: String, events: (LinkEvent) -> Unit): Joining = object : Joining {
        override fun send(bytes: ByteArray) = Unit

        override fun close() = Unit
    }
}

val LocalNetplay = staticCompositionLocalOf<Netplay> { NoNetplay }
