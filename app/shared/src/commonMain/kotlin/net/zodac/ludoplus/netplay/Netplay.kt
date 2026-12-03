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

    /** Opens a room for [name]'s game, telling [events] of each guest's link, by the guest's id: until [Hosting.close]. */
    fun host(name: String, events: (LinkEvent) -> Unit): Hosting

    /**
     * Joins the room under [code] as [name], telling [events] of the link to its host: until [Joining.close]. A room that
     * isn't there, or can't be reached, is a [LinkEvent.Disconnected] with no [LinkEvent.Connected] before it, saying why.
     */
    fun join(code: String, name: String, events: (LinkEvent) -> Unit): Joining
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

/** Why a link was never made, or a room never opened. */
enum class LinkFailure {
    /** No room open under the code: never one, or closed, or its host offline. */
    NO_ROOM,

    /** This phone isn't on the internet. */
    OFFLINE,

    /** The relay can't be reached, or won't take another phone just now, though this phone is online. */
    BUSY,
}

/** A phone hosting: its room's [code], once it has one, and its links to its guests until [close]. */
interface Hosting {
    /** The room's join code: null until the room is open. */
    val code: StateFlow<String?>

    /** Why the room couldn't be opened, once that's known; null while it's opening or open. */
    val failure: StateFlow<LinkFailure?>

    fun send(endpoint: String, bytes: ByteArray)

    fun close()
}

/** A phone's link to the game it joined. */
interface Joining {
    fun send(bytes: ByteArray)

    fun close()
}

/** No netplay: previews, tests, and the github app. */
object NoNetplay : Netplay {
    override val available: Boolean = false

    override fun host(name: String, events: (LinkEvent) -> Unit): Hosting = object : Hosting {
        override val code: StateFlow<String?> = MutableStateFlow(null)

        override val failure: StateFlow<LinkFailure?> = MutableStateFlow(null)

        override fun send(endpoint: String, bytes: ByteArray) = Unit

        override fun close() = Unit
    }

    override fun join(code: String, name: String, events: (LinkEvent) -> Unit): Joining = object : Joining {
        override fun send(bytes: ByteArray) = Unit

        override fun close() = Unit
    }
}

val LocalNetplay = staticCompositionLocalOf<Netplay> { NoNetplay }
