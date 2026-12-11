package net.zodac.ludoplus.netplay

import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow

/**
 * The relay's semantics in memory (`.claude/NETPLAY.md`, "The relay's shape"), for tests: rooms under join codes, each
 * claimed afresh on a clash; each side's inbox, read in order; and presence, a phone's going offline seen by the other
 * side as [LinkEvent.Disconnected]. Each phone is a [phone], under its own id (the relay's anonymous uid). Events are
 * delivered on [dispatcher] (the main thread's, by default) in the order they're sent, never before the call that set
 * them off returns. Every message sent is kept, decoded, in [sent].
 */
internal class InMemoryRelay(private val random: Random = Random(0), dispatcher: CoroutineDispatcher = Dispatchers.Main) {

    /** A message through the relay: [from] and [to] are phones' ids. */
    data class Sent(val from: String, val to: String, val message: NetMessage)

    val sent = mutableListOf<Sent>()

    private class Room(val code: String, val host: String, var hostEvents: (LinkEvent) -> Unit) {
        val guests = LinkedHashMap<String, (LinkEvent) -> Unit>()
        var hostOnline = true

        /** Left by its host ([Hosting.leave]), not closed: there to open again, or tidy away. */
        var left = false
        val connected = MutableStateFlow(true)

        /** The guests whose link dropped while the host was offline: the host isn't told unless they're not back in time. */
        val waitedFor = mutableSetOf<String>()
    }

    private val rooms = LinkedHashMap<String, Room>()
    private val offline = mutableSetOf<String>()
    private val unverified = mutableSetOf<String>()

    /** The rooms open, by code. */
    val codes: Set<String> get() = rooms.keys

    private val scope = CoroutineScope(dispatcher)

    private fun post(event: () -> Unit) {
        scope.launch { event() }
    }

    /** The phone [id]'s way onto the relay. */
    fun phone(id: String): Netplay = object : Netplay {
        override val available = true

        override fun host(name: String, code: String?, events: (LinkEvent) -> Unit): Hosting {
            if (id in unverified) return failedHosting(LinkFailure.UNVERIFIED)
            if (code != null) {
                val left = rooms[code]?.takeIf { it.host == id && it.left } ?: return failedHosting(if (id in offline) LinkFailure.OFFLINE else LinkFailure.NO_ROOM)
                if (id in offline) return failedHosting(LinkFailure.OFFLINE)
                left.left = false
                left.hostOnline = true
                left.hostEvents = events
                return hosting(left)
            }
            var claimed = JoinCode.generate(random)
            while (claimed in rooms) claimed = JoinCode.generate(random)
            val room = Room(claimed, id, events)
            rooms[claimed] = room
            return hosting(room)
        }

        private fun failedHosting(why: LinkFailure): Hosting = object : Hosting {
            override val code: StateFlow<String?> = MutableStateFlow(null)
            override val failure: StateFlow<LinkFailure?> = MutableStateFlow(why)
            override val connected: StateFlow<Boolean> = MutableStateFlow(true)

            override fun send(endpoint: String, bytes: ByteArray) = Unit

            override fun close() = Unit

            override fun leave() = Unit
        }

        private fun hosting(room: Room): Hosting {
            val code = room.code
            val codeFlow = MutableStateFlow<String?>(code)
            return object : Hosting {
                override val code: StateFlow<String?> = codeFlow

                override val failure: StateFlow<LinkFailure?> = MutableStateFlow(null)

                override val connected: StateFlow<Boolean> = room.connected

                override fun send(endpoint: String, bytes: ByteArray) {
                    val guest = room.guests[endpoint] ?: return
                    if (!room.hostOnline) return
                    sent += Sent(id, endpoint, checkNotNull(NetCodec.decode(bytes)))
                    post { guest(LinkEvent.Received(id, bytes)) }
                }

                override fun close() {
                    if (rooms[code] !== room || room.left) return
                    rooms -= code
                    codeFlow.value = null
                    val guests = room.guests.values.toList()
                    room.guests.clear()
                    for (guest in guests) post { guest(LinkEvent.Disconnected(id)) }
                }

                override fun leave() {
                    if (rooms[code] !== room || room.left) return
                    room.left = true
                    room.hostOnline = false
                    room.hostEvents = {}
                    codeFlow.value = null
                    val guests = room.guests.values.toList()
                    room.guests.clear()
                    room.waitedFor.clear()
                    for (guest in guests) post { guest(LinkEvent.Disconnected(id)) }
                }
            }
        }

        override fun tidy() {
            rooms.entries.removeAll { (_, room) -> room.host == id && room.left }
        }

        override fun join(code: String, name: String, events: (LinkEvent) -> Unit): Joining {
            val room = rooms[code]?.takeIf { it.hostOnline && id !in offline && id !in unverified }
            if (room == null) {
                val failure = when {
                    id in unverified -> LinkFailure.UNVERIFIED
                    id in offline -> LinkFailure.OFFLINE
                    code in rooms -> LinkFailure.HOST_AWAY
                    else -> LinkFailure.NO_ROOM
                }
                post { events(LinkEvent.Disconnected(code, failure)) }
                return object : Joining {
                    override fun send(bytes: ByteArray) = Unit

                    override fun close() = Unit
                }
            }
            room.guests[id] = events
            // One the host waited for is still linked, as far as the host knows.
            if (!room.waitedFor.remove(id)) post { room.hostEvents(LinkEvent.Connected(id)) }
            post { events(LinkEvent.Connected(room.host)) }
            return object : Joining {
                private val linked get() = room.guests[id] === events

                override fun send(bytes: ByteArray) {
                    if (!linked) return
                    sent += Sent(id, room.host, checkNotNull(NetCodec.decode(bytes)))
                    post { room.hostEvents(LinkEvent.Received(id, bytes)) }
                }

                override fun close() {
                    if (!linked) return
                    room.guests -= id
                    post { room.hostEvents(LinkEvent.Disconnected(id)) }
                }
            }
        }
    }

    /** The phone [id]'s connection drops for a moment: every link it has is cut, each side told, and it can link again. */
    fun drop(id: String) {
        for (room in rooms.values) {
            if (room.host == id) {
                val guests = room.guests.toList()
                room.guests.clear()
                for ((guest, events) in guests) {
                    post { events(LinkEvent.Disconnected(id)) }
                    post { room.hostEvents(LinkEvent.Disconnected(guest)) }
                }
            } else {
                val events = room.guests.remove(id) ?: continue
                post { room.hostEvents(LinkEvent.Disconnected(id)) }
                post { events(LinkEvent.Disconnected(room.host)) }
            }
        }
    }

    /** The phone [id] is one the relay won't let in from now on (Google Play wouldn't vouch for it): it can't host or join. */
    fun unverified(id: String) {
        unverified += id
    }

    /**
     * The phone [id] goes offline, and can't link again until it's [online]. A guest's links are cut, each side told
     * ([drop]). A host's rooms take no guests meanwhile, and its guests are cut off and told, but the host isn't: it's
     * [Hosting.connected] false, waiting.
     */
    fun offline(id: String) {
        offline += id
        for (room in rooms.values) {
            if (room.host != id) continue
            room.hostOnline = false
            room.connected.value = false
            for ((guest, events) in room.guests) {
                room.waitedFor += guest
                post { events(LinkEvent.Disconnected(id)) }
            }
            room.guests.clear()
        }
        drop(id)
    }

    /**
     * The phone [id] is back online. A host's rooms are open again, and each guest it waited for that isn't back within
     * [HOST_RETURN_GRACE_MILLIS] is gone, the host told.
     */
    fun online(id: String) {
        offline -= id
        for (room in rooms.values) {
            if (room.host != id) continue
            room.hostOnline = true
            room.connected.value = true
            scope.launch {
                delay(HOST_RETURN_GRACE_MILLIS)
                for (guest in room.waitedFor) room.hostEvents(LinkEvent.Disconnected(guest))
                room.waitedFor.clear()
            }
        }
    }
}

/** A phone hosting a room on [relay] with no session of its own: it keeps what guests send, and sends what a test says. */
internal class ScriptedHost(relay: InMemoryRelay, val id: String = "host", name: String = "Sam") {
    val received = mutableListOf<Pair<String, NetMessage>>()
    private val hosting = relay.phone(id).host(name) { event ->
        if (event is LinkEvent.Received) received += event.endpoint to checkNotNull(NetCodec.decode(event.bytes))
    }
    val code: String = checkNotNull(hosting.code.value)

    fun send(to: String, message: NetMessage) = hosting.send(to, NetCodec.encode(message))

    fun close() = hosting.close()

    fun leave() = hosting.leave()
}

/** A phone joined to the room under [code] on [relay] with no session of its own: it keeps what the host sends, and sends what a test says. */
internal class ScriptedGuest(relay: InMemoryRelay, val id: String, code: String) {
    val received = mutableListOf<NetMessage>()
    private val joining = relay.phone(id).join(code, id) { event ->
        if (event is LinkEvent.Received) received += checkNotNull(NetCodec.decode(event.bytes))
    }

    fun send(message: NetMessage) = joining.send(NetCodec.encode(message))
}
