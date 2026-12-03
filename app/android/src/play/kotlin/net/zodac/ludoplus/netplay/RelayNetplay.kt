package net.zodac.ludoplus.netplay

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.MutableData
import com.google.firebase.database.Query
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * [Netplay] over Firebase's Realtime Database, in the shape `.claude/NETPLAY.md` gives ("The relay's shape"): a room
 * under a join code claimed in a transaction, each side's inbox read in order and emptied as it's read, and presence
 * by on-disconnect writes. A phone's id on the relay is its anonymous uid, which outlives a restart, so a dropped
 * guest joins again as itself.
 *
 * The database is online only while a room is hosted or joined ([services] gives it offline): the app holds no
 * connection outside an online game. Every callback comes on the main thread, after the call that set it off has
 * returned. Firebase's own failures are logged under [LOG_TAG]. A join that fails is a [LinkEvent.Disconnected] with no
 * [LinkEvent.Connected] before it, and a room that can't be opened is [Hosting.failure]: [LinkFailure.NO_ROOM] for no
 * room to join, otherwise [LinkFailure.OFFLINE] or [LinkFailure.BUSY] as [online] says whether this phone is on the
 * internet.
 */
internal class RelayNetplay(
    private val services: () -> RelayServices,
    private val random: Random = Random.Default,
    private val online: () -> Boolean = { true },
) : Netplay {

    override val available: Boolean = true

    private val main = Handler(Looper.getMainLooper())

    /** The rooms hosted or joined, for which the database stays online. */
    private var sessions = 0

    override fun host(name: String, events: (LinkEvent) -> Unit): Hosting = RelayHosting(name, events).also { it.start() }

    override fun join(code: String, name: String, events: (LinkEvent) -> Unit): Joining = RelayJoining(code, events).also { it.start() }

    /**
     * Puts the database online for one more session and signs in, then [ready] with this phone's uid; or [failed]. Online
     * every time, not only for the first session: one that dropped holds its count until its last write gets through,
     * which may need this.
     */
    private fun open(ready: (RelayServices, String) -> Unit, failed: (RelayServices) -> Unit) {
        val relay = services()
        sessions++
        relay.database.goOnline()
        val user = relay.auth.currentUser
        if (user != null) {
            main.post { ready(relay, user.uid) }
            return
        }
        relay.auth.signInAnonymously().addOnCompleteListener { task ->
            val uid = if (task.isSuccessful) relay.auth.currentUser?.uid else null
            if (uid != null) {
                ready(relay, uid)
            } else {
                Log.w(LOG_TAG, "Sign-in failed", task.exception)
                failed(relay)
            }
        }
    }

    /** Why the relay failed a request, when it isn't for want of a room: this phone offline, or the relay busy. */
    private fun unreachable(): LinkFailure = if (online()) LinkFailure.BUSY else LinkFailure.OFFLINE

    /** One session fewer: the database goes offline with the last, once [pending] writes have reached it. */
    private fun release(relay: RelayServices, pending: List<Task<*>> = emptyList()) {
        Tasks.whenAllComplete(pending).addOnCompleteListener {
            if (--sessions == 0) relay.database.goOffline()
        }
    }

    /** [listener] on [query], and the way to take it off again. */
    private class Listening(private val query: Query, private val listener: Any) {
        fun remove() = when (listener) {
            is ChildEventListener -> query.removeEventListener(listener)
            is ValueEventListener -> query.removeEventListener(listener)
            else -> error("Not a listener: $listener")
        }
    }

    private fun Query.onChildAdded(added: (DataSnapshot) -> Unit): Listening = Listening(this, addChildEventListener(object : ChildEvents() {
        override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) = added(snapshot)
    }))

    private fun Query.onValue(changed: (DataSnapshot) -> Unit): Listening = Listening(this, addValueEventListener(object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) = changed(snapshot)

        override fun onCancelled(error: DatabaseError) {
            Log.w(LOG_TAG, "Listening to $this cancelled: ${error.message}")
        }
    }))

    /** A message's bytes, as the relay keeps them: the protocol's JSON, as a string. */
    private fun DatabaseReference.post(bytes: ByteArray): Task<Void> = push().setValue(bytes.decodeToString())

    /** [snapshot]'s message, and it removed from its inbox. */
    private fun take(snapshot: DataSnapshot): ByteArray? {
        snapshot.ref.removeValue()
        return (snapshot.value as? String)?.encodeToByteArray()
    }

    private inner class RelayHosting(private val name: String, private val events: (LinkEvent) -> Unit) : Hosting {
        override val code = MutableStateFlow<String?>(null)
        override val failure = MutableStateFlow<LinkFailure?>(null)

        private var closed = false
        private var relay: RelayServices? = null
        private var uid = ""
        private var room: DatabaseReference? = null
        private var guests: Listening? = null
        private var connection: Listening? = null

        /** Each guest linked, and its inbox's listener. */
        private val linked = LinkedHashMap<String, Listening>()

        fun start() = open(
            ready = { relay, uid ->
                this.relay = relay
                this.uid = uid
                if (closed) release(relay) else tidyThenClaim(relay)
            },
            failed = { relay -> failed(relay) },
        )

        /** No room: why, once known, and the session over. */
        private fun failed(relay: RelayServices) {
            if (!closed) failure.value = unreachable()
            release(relay)
        }

        /** Takes away the room this host left open last time (an app killed mid-game), then claims a new one. */
        private fun tidyThenClaim(relay: RelayServices) {
            relay.database.getReference("hosts/$uid").get().addOnCompleteListener { task ->
                val old = if (task.isSuccessful) task.result.value as? String else null
                if (old == null || !JoinCode.isValid(old)) {
                    claim(relay, attempt = 1)
                } else {
                    relay.database.getReference("rooms/$old").removeValue().addOnCompleteListener { claim(relay, attempt = 1) }
                }
            }
        }

        /** Claims a code at random in a transaction, which a code already taken aborts; then another, up to [MAX_CLAIMS]. */
        private fun claim(relay: RelayServices, attempt: Int) {
            if (closed) return release(relay)
            val candidate = JoinCode.generate(random)
            val meta = mapOf("host" to uid, "name" to name.ifBlank { "?" }.take(MAX_NAME_LENGTH), "protocol" to PROTOCOL_VERSION, "created" to ServerValue.TIMESTAMP)
            relay.database.getReference("rooms/$candidate/meta").runTransaction(object : Transaction.Handler {
                override fun doTransaction(current: MutableData): Transaction.Result {
                    if (current.value != null) return Transaction.abort()
                    current.value = meta
                    return Transaction.success(current)
                }

                override fun onComplete(error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?) {
                    main.post {
                        when {
                            committed -> opened(relay, candidate)
                            closed -> release(relay)
                            error == null && attempt < MAX_CLAIMS -> claim(relay, attempt + 1)
                            else -> {
                                Log.w(LOG_TAG, "Couldn't claim a room: ${error?.message ?: "every code tried was taken"}")
                                failed(relay)
                            }
                        }
                    }
                }
            })
        }

        private fun opened(relay: RelayServices, code: String) {
            val room = relay.database.getReference("rooms/$code")
            this.room = room
            if (closed) return close()
            relay.database.getReference("hosts/$uid").setValue(code)
            markOnline(room)
            var wasConnected = true
            connection = relay.database.getReference(".info/connected").onValue { snapshot ->
                val connected = snapshot.getValue(Boolean::class.java) == true
                if (!connected && wasConnected) dropGuests()
                if (connected && !wasConnected) {
                    markOnline(room)
                    listenToGuests(room)
                }
                wasConnected = connected
            }
            listenToGuests(room)
            this.code.value = code
        }

        /** `hostOnline` true, and false again by the server should this host's connection drop. */
        private fun markOnline(room: DatabaseReference) {
            val online = room.child("hostOnline")
            online.onDisconnect().setValue(false)
            online.setValue(true)
        }

        /** Each guest's presence: one coming online is linked, its inbox read; one going offline or away is unlinked. */
        private fun listenToGuests(room: DatabaseReference) {
            guests?.remove()
            val query = room.child("guests")
            guests = Listening(query, query.addChildEventListener(object : ChildEvents() {
                override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) = seen(snapshot)

                override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = seen(snapshot)

                override fun onChildRemoved(snapshot: DataSnapshot) = unlink(snapshot.key.orEmpty())
            }))
        }

        private fun seen(snapshot: DataSnapshot) {
            val guest = snapshot.key ?: return
            val online = snapshot.child("online").getValue(Boolean::class.java) == true
            if (online && guest !in linked) link(guest) else if (!online) unlink(guest)
        }

        private fun link(guest: String) {
            val room = room ?: return
            events(LinkEvent.Connected(guest))
            linked[guest] = room.child("from/$guest").orderByKey().onChildAdded { snapshot ->
                if (guest in linked) take(snapshot)?.let { events(LinkEvent.Received(guest, it)) }
            }
        }

        private fun unlink(guest: String) {
            val inbox = linked.remove(guest) ?: return
            inbox.remove()
            events(LinkEvent.Disconnected(guest))
        }

        /** This host's connection dropped: every guest is unlinked, and linked again as it's seen once it's back. */
        private fun dropGuests() {
            guests?.remove()
            guests = null
            for (guest in linked.keys.toList()) unlink(guest)
        }

        override fun send(endpoint: String, bytes: ByteArray) {
            val room = room ?: return
            if (closed || endpoint !in linked) return
            room.child("to/$endpoint").post(bytes)
        }

        override fun close() {
            if (closed && room == null) return
            closed = true
            code.value = null
            guests?.remove()
            connection?.remove()
            for (inbox in linked.values) inbox.remove()
            linked.clear()
            val relay = relay ?: return
            val room = room ?: return
            this.room = null
            room.child("hostOnline").onDisconnect().cancel()
            release(relay, listOf(room.removeValue(), relay.database.getReference("hosts/$uid").removeValue()))
        }
    }

    private inner class RelayJoining(private val code: String, private val events: (LinkEvent) -> Unit) : Joining {
        private var closed = false
        private var relay: RelayServices? = null
        private var presence: DatabaseReference? = null
        private var host = ""
        private var linked = false
        private val listening = mutableListOf<Listening>()

        fun start() {
            if (!JoinCode.isValid(code)) {
                main.post { if (!closed) events(LinkEvent.Disconnected(code, LinkFailure.NO_ROOM)) }
                return
            }
            open(
                ready = { relay, uid ->
                    this.relay = relay
                    if (closed) release(relay) else findRoom(relay, uid)
                },
                failed = { relay -> refused(relay, unreachable()) },
            )
        }

        /** The room's host, if the room is there with its host online; then this guest's inbox emptied, and it online. */
        private fun findRoom(relay: RelayServices, uid: String) {
            val room = relay.database.getReference("rooms/$code")
            val meta = room.child("meta/host").get()
            val online = room.child("hostOnline").get()
            Tasks.whenAllComplete(meta, online).addOnCompleteListener {
                val host = if (meta.isSuccessful) meta.result.value as? String else null
                val hostOnline = online.isSuccessful && online.result.getValue(Boolean::class.java) == true
                when {
                    closed -> release(relay)
                    !meta.isSuccessful || !online.isSuccessful -> refused(relay, unreachable())
                    host == null || !hostOnline -> refused(relay, LinkFailure.NO_ROOM)
                    else -> {
                        this.host = host
                        emptyInbox(room.child("to/$uid")) { goOnline(relay, room, uid) }
                    }
                }
            }
        }

        /** Takes away what the host sent before this guest last dropped, which it would otherwise read on joining. */
        private fun emptyInbox(inbox: DatabaseReference, then: () -> Unit) {
            inbox.get().addOnCompleteListener { task ->
                val stale = if (task.isSuccessful) task.result.children.mapNotNull { it.key } else emptyList()
                if (stale.isEmpty()) then() else inbox.updateChildren(stale.associateWith { null }).addOnCompleteListener { then() }
            }
        }

        private fun goOnline(relay: RelayServices, room: DatabaseReference, uid: String) {
            if (closed) return release(relay)
            val presence = room.child("guests/$uid")
            this.presence = presence
            presence.onDisconnect().setValue(mapOf("online" to false))
            presence.setValue(mapOf("online" to true)).addOnCompleteListener { task ->
                when {
                    closed -> leave()
                    !task.isSuccessful -> {
                        Log.w(LOG_TAG, "Couldn't join $code", task.exception)
                        this.presence = null
                        presence.onDisconnect().cancel()
                        refused(relay, unreachable())
                    }
                    else -> linked(relay, room, uid)
                }
            }
        }

        private fun linked(relay: RelayServices, room: DatabaseReference, uid: String) {
            linked = true
            events(LinkEvent.Connected(host))
            listening += room.child("to/$uid").orderByKey().onChildAdded { snapshot ->
                if (linked) take(snapshot)?.let { events(LinkEvent.Received(host, it)) }
            }
            listening += room.child("meta/host").onValue { snapshot -> if (snapshot.value == null) dropped() }
            listening += room.child("hostOnline").onValue { snapshot -> if (snapshot.getValue(Boolean::class.java) != true) dropped() }
            var wasConnected = true
            listening += relay.database.getReference(".info/connected").onValue { snapshot ->
                val connected = snapshot.getValue(Boolean::class.java) == true
                if (!connected && wasConnected) dropped()
                wasConnected = connected
            }
        }

        /** No room to join, or no way through to it: told as a disconnect with no connect before it, saying why. */
        private fun refused(relay: RelayServices, failure: LinkFailure) {
            if (!closed) events(LinkEvent.Disconnected(code, failure))
            release(relay)
        }

        /** The link is gone - the host left or dropped, or this guest did: told once, and this joining is over. */
        private fun dropped() {
            if (!linked) return
            events(LinkEvent.Disconnected(host))
            leave()
        }

        /** Off the room: offline in its eyes, and the session over. */
        private fun leave() {
            linked = false
            for (listener in listening) listener.remove()
            listening.clear()
            val relay = relay ?: return
            val presence = presence ?: return release(relay)
            this.presence = null
            presence.onDisconnect().cancel()
            release(relay, listOf(presence.setValue(mapOf("online" to false))))
        }

        override fun send(bytes: ByteArray) {
            val presence = presence ?: return
            if (!linked) return
            presence.parent?.parent?.child("from/${presence.key}")?.post(bytes)
        }

        override fun close() {
            if (closed) return
            closed = true
            if (linked) leave()
        }
    }

    /** A [ChildEventListener] with nothing to do but what's overridden. */
    private abstract class ChildEvents : ChildEventListener {
        override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) = Unit

        override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = Unit

        override fun onChildRemoved(snapshot: DataSnapshot) = Unit

        override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit

        override fun onCancelled(error: DatabaseError) {
            Log.w(LOG_TAG, "Listening cancelled: ${error.message}")
        }
    }

    companion object {
        const val LOG_TAG = "LudoPlusNetplay"

        /** Codes tried before hosting gives up: a clash is about one in a million per open room. */
        const val MAX_CLAIMS = 5

        /** The longest host name the rules let a room's `meta` hold. */
        const val MAX_NAME_LENGTH = 40
    }
}
