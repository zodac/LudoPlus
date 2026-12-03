package net.zodac.ludoplus.netplay

import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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

    private class Room(val code: String, val host: String, val hostEvents: (LinkEvent) -> Unit) {
        val guests = LinkedHashMap<String, (LinkEvent) -> Unit>()
        var hostOnline = true
    }

    private val rooms = LinkedHashMap<String, Room>()
    private val offline = mutableSetOf<String>()

    /** The rooms open, by code. */
    val codes: Set<String> get() = rooms.keys

    private val scope = CoroutineScope(dispatcher)

    private fun post(event: () -> Unit) {
        scope.launch { event() }
    }

    /** The phone [id]'s way onto the relay. */
    fun phone(id: String): Netplay = object : Netplay {
        override val available = true

        override fun host(name: String, events: (LinkEvent) -> Unit): Hosting {
            var code = JoinCode.generate(random)
            while (code in rooms) code = JoinCode.generate(random)
            val room = Room(code, id, events)
            rooms[code] = room
            val codeFlow = MutableStateFlow<String?>(code)
            return object : Hosting {
                override val code: StateFlow<String?> = codeFlow

                override val failure: StateFlow<LinkFailure?> = MutableStateFlow(null)

                override fun send(endpoint: String, bytes: ByteArray) {
                    val guest = room.guests[endpoint] ?: return
                    if (!room.hostOnline) return
                    sent += Sent(id, endpoint, checkNotNull(NetCodec.decode(bytes)))
                    post { guest(LinkEvent.Received(id, bytes)) }
                }

                override fun close() {
                    if (rooms[code] !== room) return
                    rooms -= code
                    codeFlow.value = null
                    val guests = room.guests.values.toList()
                    room.guests.clear()
                    for (guest in guests) post { guest(LinkEvent.Disconnected(id)) }
                }
            }
        }

        override fun join(code: String, name: String, events: (LinkEvent) -> Unit): Joining {
            val room = rooms[code]?.takeIf { it.hostOnline && id !in offline }
            if (room == null) {
                val failure = if (id in offline) LinkFailure.OFFLINE else LinkFailure.NO_ROOM
                post { events(LinkEvent.Disconnected(code, failure)) }
                return object : Joining {
                    override fun send(bytes: ByteArray) = Unit

                    override fun close() = Unit
                }
            }
            room.guests[id] = events
            post { room.hostEvents(LinkEvent.Connected(id)) }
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

    /** The phone [id] goes offline ([drop]), and can't link again until it's [online]. A host's rooms take no guests meanwhile. */
    fun offline(id: String) {
        offline += id
        for (room in rooms.values) if (room.host == id) room.hostOnline = false
        drop(id)
    }

    /** The phone [id] is back online. */
    fun online(id: String) {
        offline -= id
        for (room in rooms.values) if (room.host == id) room.hostOnline = true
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
}

/** A phone joined to the room under [code] on [relay] with no session of its own: it keeps what the host sends, and sends what a test says. */
internal class ScriptedGuest(relay: InMemoryRelay, val id: String, code: String) {
    val received = mutableListOf<NetMessage>()
    private val joining = relay.phone(id).join(code, id) { event ->
        if (event is LinkEvent.Received) received += checkNotNull(NetCodec.decode(event.bytes))
    }

    fun send(message: NetMessage) = joining.send(NetCodec.encode(message))
}
