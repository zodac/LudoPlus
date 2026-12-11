package net.zodac.ludoplus.netplay

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.appcheck.AppCheckToken
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.Query
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * [Netplay] over Firebase's Realtime Database, in the shape `.claude/NETPLAY.md` gives ("The relay's shape"): a room
 * under a join code claimed in a transaction, each side's inbox read in order and emptied as it's read, and presence
 * by on-disconnect writes. A phone's id on the relay is its anonymous uid, which outlives a restart, so a dropped
 * guest joins again as itself.
 *
 * The database is online only while a room is hosted or joined ([services] gives it offline), and for at most
 * [connectMillis] after, for the last writes: the app holds no connection outside an online game. Opening a room or
 * joining one fails after [connectMillis] rather than wait on a relay that doesn't answer. Every callback comes on the
 * main thread, after the call that set it off has returned. Firebase's own failures are logged under [LOG_TAG].
 *
 * A join that fails is a [LinkEvent.Disconnected] with no [LinkEvent.Connected] before it, and a room that can't be
 * opened is [Hosting.failure]: [LinkFailure.NO_ROOM] or [LinkFailure.HOST_AWAY] for the room, otherwise
 * [LinkFailure.OFFLINE] or [LinkFailure.BUSY] as [online] says whether this phone is on the internet. Those last two
 * are for the relay out of reach or under load alone ([isLoad]): no answer in time, a network error, the service
 * unavailable, a transaction retried too often, sign-in's rate limit, or a database that was never connected. A phone
 * App Check refuses a token ([appCheckRefusal]) is [LinkFailure.UNVERIFIED], with why logged under [LOG_TAG]. Any
 * other failure (the relay refusing a request, App Check rejecting this install) is an error: the session ends without
 * a failure, and a [RelayException] saying what failed, with App Check's token status, goes to [report], which by
 * default throws it on the main thread for the crash page. So does a listener the relay cancels. A host whose own
 * connection drops waits for its guests ([Hosting.connected]), each given [graceMillis] after it's back. The code of
 * the room open is kept in [openRoom], so [tidy] can remove one left behind ([Hosting.leave], or an app killed
 * mid-game) once the app has no use for it; until then, its host can open it again ([host] with its code).
 */
internal class RelayNetplay(
    private val services: () -> RelayServices,
    private val random: Random = Random.Default,
    private val online: () -> Boolean = { true },
    private val openRoom: OpenRoom = OpenRoom.InMemory(),
    private val connectMillis: Long = CONNECT_MILLIS,
    private val graceMillis: Long = HOST_RETURN_GRACE_MILLIS,
    private val report: (RelayException) -> Unit = { error -> Handler(Looper.getMainLooper()).post { throw error } },
) : Netplay {

    override val available: Boolean = true

    private val main = Handler(Looper.getMainLooper())

    /** The rooms hosted or joined, and the tidying, for which the database stays online. */
    private var sessions = 0

    /** Each database whose connection is watched, and whether it's connected, as last heard (`.info/connected`). */
    private val connections = HashMap<FirebaseDatabase, Boolean>()

    /**
     * App Check's first failure to give this install a token since it last gave one. Once an exchange fails, App Check
     * answers every request for hours with only `Too many attempts.`, so an error's report names this one too.
     */
    private var appCheckFailure: Exception? = null

    override fun host(name: String, code: String?, events: (LinkEvent) -> Unit): Hosting = RelayHosting(name, events, code).also { it.start() }

    override fun join(code: String, name: String, events: (LinkEvent) -> Unit): Joining = RelayJoining(code, events).also { it.start() }

    /**
     * Removes the room [openRoom] says this phone left open (left for its host to come back to, an app killed mid-game, or
     * a room it couldn't remove), and forgets it; nothing, and no connection, when there's none.
     */
    override fun tidy() {
        val code = openRoom.code ?: return
        val relay = services()
        open(
            relay,
            ready = { uid ->
                val room = relay.database.getReference("rooms/$code")
                room.child("meta/host").get().addOnCompleteListener { meta ->
                    val ours = meta.isSuccessful && meta.result.value == uid
                    val writes = listOfNotNull(room.removeValue().takeIf { ours }, relay.database.getReference("hosts/$uid").removeValue())
                    Tasks.whenAll(writes).addOnSuccessListener { if (openRoom.code == code) openRoom.code = null }
                    release(relay, writes)
                }
            },
            failed = { release(relay) },
            unverified = { release(relay) },
        )
    }

    /** Whether [relay]'s database is connected, as last heard. */
    private fun connected(relay: RelayServices): Boolean = connections[relay.database] == true

    /**
     * Puts the database online for one more session, asks App Check for a token, and signs in, then [ready] with this
     * phone's uid; or [failed], with sign-in's exception; or [unverified] when App Check refuses this phone, why
     * logged. A failure of App Check's that isn't a refusal (load, or one it can't tell) goes on to sign in all the
     * same. Each is paired with one [release]. Online every time, not only for the first session: one that's over
     * holds its count until its last writes get through, which may need this.
     */
    private fun open(relay: RelayServices, ready: (String) -> Unit, failed: (Exception?) -> Unit, unverified: () -> Unit) {
        sessions++
        if (relay.database !in connections) {
            connections[relay.database] = false
            relay.database.getReference(".info/connected").addValueEventListener(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    connections[relay.database] = snapshot.getValue(Boolean::class.java) == true
                }

                override fun onCancelled(error: DatabaseError) = Unit
            })
        }
        relay.database.goOnline()
        fun signIn() {
            val user = relay.auth.currentUser
            if (user != null) {
                ready(user.uid)
                return
            }
            relay.auth.signInAnonymously().addOnCompleteListener { task ->
                val uid = if (task.isSuccessful) relay.auth.currentUser?.uid else null
                if (uid != null) {
                    ready(uid)
                } else {
                    Log.w(LOG_TAG, "Sign-in failed", task.exception)
                    failed(task.exception)
                }
            }
        }
        val appCheck = relay.appCheck
        if (appCheck == null) {
            main.post { signIn() }
            return
        }
        appCheck.getAppCheckToken(false).addOnCompleteListener { token ->
            heard(token)
            val first = appCheckFailure
            val why = if (token.isSuccessful) null else appCheckRefusal(first)
            if (why == null) {
                signIn()
            } else {
                val latest = token.exception?.takeIf { it.message != first?.message }
                val then = latest?.let { "\nThen: ${it.message}" }.orEmpty()
                Log.e(LOG_TAG, "This phone can't play online: App Check refused it a token. $why$then", first)
                unverified()
            }
        }
    }

    /** App Check's answer [token]: a token forgets [appCheckFailure], and a failure is kept as it if it's the first. */
    private fun heard(token: Task<AppCheckToken>) {
        if (token.isSuccessful) {
            appCheckFailure = null
        } else {
            Log.w(LOG_TAG, "App Check gave no token", token.exception)
            if (appCheckFailure == null) appCheckFailure = token.exception
        }
    }

    /**
     * One session fewer: the database goes offline with the last, once [pending] writes have reached it or after
     * [connectMillis], whichever is first (writes still pending go when it's next online).
     */
    private fun release(relay: RelayServices, pending: List<Task<*>> = emptyList()) {
        var released = false
        val once = {
            if (!released) {
                released = true
                if (--sessions == 0) relay.database.goOffline()
            }
        }
        Tasks.whenAllComplete(pending).addOnCompleteListener { once() }
        main.postDelayed({ once() }, connectMillis)
    }

    /** Why the relay failed a request, when it isn't for want of a room: this phone offline, or the relay busy. */
    private fun unreachable(): LinkFailure = if (online()) LinkFailure.BUSY else LinkFailure.OFFLINE

    /** Whether sign-in's failure ([error]) is load, not an error: any, with this phone off the internet. */
    private fun isLoad(error: Exception?): Boolean = !online() || isSignInLoad(error)

    /** Whether the database's failure [code] is load, not an error: any, with this phone off the internet. */
    private fun isLoad(code: Int): Boolean = !online() || isLoadCode(code)

    /**
     * Whether a read's failure ([error]) is load, not an error: any, with this phone off the internet; one the database
     * has no code for, while [relay]'s database isn't connected (the client offline).
     */
    private fun isLoad(relay: RelayServices, error: Exception?): Boolean {
        val code = readCode(error)
        return isLoad(code) || (code == DatabaseError.UNKNOWN_ERROR && !connected(relay))
    }

    /**
     * An error, not load: logged, then a [RelayException] saying [what] failed and why ([cause]) goes to [report], with
     * whether App Check gives this install a token, or after [APP_CHECK_MILLIS] without. Without one, it names App
     * Check's failure and, when it differs, the first since a token ([appCheckFailure]); both are suppressed in it.
     */
    private fun reportError(relay: RelayServices, what: String, cause: Throwable?) {
        Log.e(LOG_TAG, what, cause)
        val appCheck = relay.appCheck
        if (appCheck == null) {
            report(RelayException(what, cause))
            return
        }
        var told = false
        val tell = { status: String, failures: List<Exception> ->
            if (!told) {
                told = true
                report(RelayException("$what\nApp Check: $status", cause).apply { failures.forEach(::addSuppressed) })
            }
        }
        appCheck.getAppCheckToken(false).addOnCompleteListener { token ->
            heard(token)
            if (token.isSuccessful) {
                tell("a token", emptyList())
            } else {
                val failures = listOfNotNull(token.exception, appCheckFailure).distinctBy { it.message }
                tell(appCheckStatus(failures.map { it.message.orEmpty() }), failures)
            }
        }
        main.postDelayed({ tell("no answer in ${APP_CHECK_MILLIS}ms", emptyList()) }, APP_CHECK_MILLIS)
    }

    /** A listener the relay cancelled: an error. */
    private fun cancelled(error: DatabaseError) {
        reportError(services(), "A listener was cancelled: ${error.message} (${error.code})", error.toException())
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

        override fun onCancelled(error: DatabaseError) = cancelled(error)
    }))

    /** Each change to `.info/connected`, this phone's own connection, after the first: [changed] with whether it's up. */
    private fun RelayServices.onConnectionChanged(changed: (Boolean) -> Unit): Listening {
        var was = true
        return database.getReference(".info/connected").onValue { snapshot ->
            val now = snapshot.getValue(Boolean::class.java) == true
            if (now != was) changed(now)
            was = now
        }
    }

    /** A message's bytes, as the relay keeps them: the protocol's JSON, as a string. */
    private fun DatabaseReference.post(bytes: ByteArray): Task<Void> = push().setValue(bytes.decodeToString())

    /** [snapshot]'s message, and it removed from its inbox. */
    private fun take(snapshot: DataSnapshot): ByteArray? {
        snapshot.ref.removeValue()
        return (snapshot.value as? String)?.encodeToByteArray()
    }

    /**
     * What hosting and joining share: [relay]'s session, held from [open] until [end] releases it, [connectMillis] to get
     * through before [timedOut], the listeners all taken off at the end, and [broke] for an error, which ends it too.
     */
    private abstract inner class RelaySession(private val what: String) {
        protected val relay = services()

        /** Closed, or over: nothing more is told, and anything that arrives late is undone. */
        protected var closed = false
            private set

        /** Whether this still holds its session ([open]), until [end] releases it. */
        private var held = false
        protected val listening = mutableListOf<Listening>()
        private val timeout = Runnable { timedOut() }

        /** Nothing got through in [connectMillis]. */
        protected abstract fun timedOut()

        /** What [end] leaves to each: its own state let go, and the writes that take this phone out of the room. */
        protected abstract fun finish(): List<Task<*>>

        /**
         * Signs in ([open]), then [ready] with this phone's uid unless closed meanwhile; or [failed], with why when it's load
         * ([unreachable]) or App Check refusing this phone; or [broke], for an error. [timedOut] if not [through] in time.
         */
        protected fun open(ready: (String) -> Unit, failed: (LinkFailure) -> Unit) {
            held = true
            open(relay, ready = { uid -> if (!closed) ready(uid) }, failed = { error ->
                if (isLoad(error)) failed(unreachable()) else broke("Couldn't sign in", error)
            }, unverified = { failed(LinkFailure.UNVERIFIED) })
            main.postDelayed(timeout, connectMillis)
        }

        /** Got through: no [timedOut]. */
        protected fun through() = main.removeCallbacks(timeout)

        /** Over, for an error: ended, and the error reported. */
        protected fun broke(problem: String, cause: Throwable?) {
            if (closed) return
            end()
            reportError(relay, "$what: $problem", cause)
        }

        /** Closed, or given up: every listener off, [finish], and the session released once its writes are through. */
        protected fun end() {
            if (closed) return
            closed = true
            main.removeCallbacks(timeout)
            for (listener in listening) listener.remove()
            listening.clear()
            val writes = finish()
            if (held) {
                held = false
                release(relay, writes)
            }
        }
    }

    /** A room claimed afresh; or, with [reopen], the room under that code this phone hosted and left, opened again. */
    private inner class RelayHosting(
        private val name: String,
        private val events: (LinkEvent) -> Unit,
        private val reopen: String?,
    ) : RelaySession("Couldn't open a room"), Hosting {
        override val code = MutableStateFlow<String?>(null)
        override val failure = MutableStateFlow<LinkFailure?>(null)
        override val connected = MutableStateFlow(true)

        private var uid = ""
        private var room: DatabaseReference? = null

        /** Each guest linked, and its inbox's listener. */
        private val linked = LinkedHashMap<String, Listening>()

        /** Each guest's presence, as last seen. */
        private val present = HashMap<String, Boolean>()

        /** The guests linked when this host's connection dropped: not told apart as gone unless they're not back in time. */
        private val waitedFor = mutableSetOf<String>()

        /** Left ([leave]) rather than closed: the room stays, its host away. */
        private var leaving = false

        override fun timedOut() {
            if (room != null) return
            Log.w(LOG_TAG, "No room after ${connectMillis}ms")
            failed()
        }

        private val graceOver = Runnable {
            for (guest in waitedFor.toList()) if (present[guest] != true) unlink(guest)
            waitedFor.clear()
        }

        fun start() = open(ready = { uid ->
            this.uid = uid
            if (reopen != null) reopen(reopen) else tidyThenClaim()
        }, failed = ::failed)

        /** Opens again the room under [code], if it's still there and this phone's: [LinkFailure.NO_ROOM] otherwise. */
        private fun reopen(code: String) {
            val room = relay.database.getReference("rooms/$code")
            room.child("meta/host").get().addOnCompleteListener { meta ->
                if (closed) return@addOnCompleteListener
                when {
                    !meta.isSuccessful -> if (isLoad(relay, meta.exception)) failed() else broke("Couldn't find the room left: ${describe(meta.exception)}", meta.exception)
                    meta.result.value != uid -> failed(LinkFailure.NO_ROOM)
                    // The rules take no writes to a room a day old: one too old to open again is gone.
                    else -> room.child("hostOnline").setValue(true) { error, _ ->
                        when {
                            closed -> Unit
                            error == null -> opened(code)
                            isLoad(error.code) -> failed()
                            else -> failed(LinkFailure.NO_ROOM)
                        }
                    }
                }
            }
        }

        /** No room: why ([why], or out of reach), and the session over. */
        private fun failed(why: LinkFailure = unreachable()) {
            if (closed) return
            failure.value = why
            end()
        }

        /** Takes away the room this host left open last time (an app killed mid-game), then claims a new one. */
        private fun tidyThenClaim() {
            relay.database.getReference("hosts/$uid").get().addOnCompleteListener { task ->
                if (closed) return@addOnCompleteListener
                val old = if (task.isSuccessful) task.result.value as? String else null
                if (old == null || !JoinCode.isValid(old)) {
                    claim(attempt = 1)
                } else {
                    relay.database.getReference("rooms/$old").removeValue().addOnCompleteListener { claim(attempt = 1) }
                }
            }
        }

        /** Claims a code at random in a transaction, which a code already taken aborts; then another, up to [MAX_CLAIMS]. */
        private fun claim(attempt: Int) {
            if (closed) return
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
                            // Claimed after this host gave up or closed: taken away again.
                            committed && closed -> relay.database.getReference("rooms/$candidate").removeValue()
                            committed -> opened(candidate)
                            closed -> Unit
                            error == null && attempt < MAX_CLAIMS -> claim(attempt + 1)
                            error == null -> broke("every code tried was taken", null)
                            isLoad(error.code) -> {
                                Log.w(LOG_TAG, "Couldn't claim a room: ${error.message}")
                                failed()
                            }
                            else -> broke("${error.message} (${error.code})", error.toException())
                        }
                    }
                }
            })
        }

        private fun opened(code: String) {
            through()
            val room = relay.database.getReference("rooms/$code")
            this.room = room
            openRoom.code = code
            relay.database.getReference("hosts/$uid").setValue(code)
            markOnline(room)
            listening += relay.onConnectionChanged { up -> if (up) back(room) else dropped() }
            val guests = room.child("guests")
            listening += Listening(guests, guests.addChildEventListener(object : ChildEvents() {
                override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) = seen(snapshot)

                override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = seen(snapshot)

                override fun onChildRemoved(snapshot: DataSnapshot) = unlink(snapshot.key.orEmpty())
            }))
            this.code.value = code
        }

        /** `hostOnline` true, and false again by the server should this host's connection drop. */
        private fun markOnline(room: DatabaseReference) {
            val online = room.child("hostOnline")
            online.onDisconnect().setValue(false)
            online.setValue(true)
        }

        /** This host's connection dropped: its guests are waited for, not told apart as gone. */
        private fun dropped() {
            main.removeCallbacks(graceOver)
            connected.value = false
            waitedFor += linked.keys
        }

        /** This host's connection is back: the room open again, and each guest waited for given [graceMillis] to be back. */
        private fun back(room: DatabaseReference) {
            connected.value = true
            markOnline(room)
            main.postDelayed(graceOver, graceMillis)
        }

        /** A guest's presence: one coming online is linked, its inbox read; one going offline is unlinked, unless waited for. */
        private fun seen(snapshot: DataSnapshot) {
            val guest = snapshot.key ?: return
            val online = snapshot.child("online").getValue(Boolean::class.java) == true
            present[guest] = online
            when {
                online -> {
                    waitedFor -= guest
                    if (guest !in linked) link(guest)
                }
                guest !in waitedFor -> unlink(guest)
            }
        }

        private fun link(guest: String) {
            val room = room ?: return
            events(LinkEvent.Connected(guest))
            linked[guest] = room.child("from/$guest").orderByKey().onChildAdded { snapshot ->
                if (guest in linked) take(snapshot)?.let { events(LinkEvent.Received(guest, it)) }
            }
        }

        private fun unlink(guest: String) {
            waitedFor -= guest
            val inbox = linked.remove(guest) ?: return
            inbox.remove()
            events(LinkEvent.Disconnected(guest))
        }

        override fun send(endpoint: String, bytes: ByteArray) {
            val room = room ?: return
            if (closed || endpoint !in linked) return
            room.child("to/$endpoint").post(bytes)
        }

        override fun close() = end()

        override fun leave() {
            leaving = true
            end()
        }

        /** The room removed, and forgotten once it is; or, [leaving], kept, its host away. */
        override fun finish(): List<Task<*>> {
            main.removeCallbacks(graceOver)
            code.value = null
            for (inbox in linked.values) inbox.remove()
            linked.clear()
            val room = room ?: return emptyList()
            room.child("hostOnline").onDisconnect().cancel()
            if (leaving) return listOf(room.child("hostOnline").setValue(false))
            return listOf(room.removeValue(), relay.database.getReference("hosts/$uid").removeValue()).also { writes ->
                Tasks.whenAll(writes).addOnSuccessListener { if (openRoom.code == room.key) openRoom.code = null }
            }
        }
    }

    /** Over once refused, given up, or dropped. */
    private inner class RelayJoining(private val code: String, private val events: (LinkEvent) -> Unit) : RelaySession("Couldn't join a game"), Joining {
        private var presence: DatabaseReference? = null
        private var host = ""
        private var linked = false

        override fun timedOut() {
            Log.w(LOG_TAG, "Couldn't join $code in ${connectMillis}ms")
            refused(unreachable())
        }

        fun start() {
            if (!JoinCode.isValid(code)) {
                main.post { if (!closed) events(LinkEvent.Disconnected(code, LinkFailure.NO_ROOM)) }
                return
            }
            open(ready = ::findRoom, failed = ::refused)
        }

        /** The room's host, if the room is there with its host online; then this guest's inbox emptied, and it online. */
        private fun findRoom(uid: String) {
            val room = relay.database.getReference("rooms/$code")
            val meta = room.child("meta/host").get()
            val online = room.child("hostOnline").get()
            Tasks.whenAllComplete(meta, online).addOnCompleteListener {
                if (closed) return@addOnCompleteListener
                val host = if (meta.isSuccessful) meta.result.value as? String else null
                val error = meta.exception ?: online.exception
                when {
                    !meta.isSuccessful || !online.isSuccessful -> if (isLoad(relay, error)) {
                        refused(unreachable())
                    } else {
                        broke("Couldn't find the room: ${describe(error)}", error)
                    }
                    host == null -> refused(LinkFailure.NO_ROOM)
                    online.result.getValue(Boolean::class.java) != true -> refused(LinkFailure.HOST_AWAY)
                    else -> {
                        this.host = host
                        emptyInbox(room.child("to/$uid")) { goOnline(room, uid) }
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

        private fun goOnline(room: DatabaseReference, uid: String) {
            if (closed) return
            val presence = room.child("guests/$uid")
            this.presence = presence
            presence.onDisconnect().setValue(mapOf("online" to false))
            presence.setValue(mapOf("online" to true)) { error, _ ->
                when {
                    closed -> Unit
                    error == null -> linked(room, uid)
                    isLoad(error.code) -> {
                        Log.w(LOG_TAG, "Couldn't join $code: ${error.message}")
                        refused(unreachable())
                    }
                    else -> broke("Couldn't go online in the room: ${error.message} (${error.code})", error.toException())
                }
            }
        }

        private fun linked(room: DatabaseReference, uid: String) {
            through()
            linked = true
            events(LinkEvent.Connected(host))
            listening += room.child("to/$uid").orderByKey().onChildAdded { snapshot ->
                if (linked) take(snapshot)?.let { events(LinkEvent.Received(host, it)) }
            }
            listening += room.child("meta/host").onValue { snapshot -> if (snapshot.value == null) dropped() }
            listening += room.child("hostOnline").onValue { snapshot -> if (snapshot.getValue(Boolean::class.java) != true) dropped() }
            listening += relay.onConnectionChanged { up -> if (!up) dropped() }
        }

        /** No room to join, or no way through to it: told as a disconnect with no connect before it, saying why. */
        private fun refused(failure: LinkFailure) {
            if (closed) return
            events(LinkEvent.Disconnected(code, failure))
            end()
        }

        /** The link is gone - the host left or dropped, or this guest did: told once, and this joining is over. */
        private fun dropped() {
            if (closed || !linked) return
            events(LinkEvent.Disconnected(host))
            end()
        }

        override fun send(bytes: ByteArray) {
            val presence = presence ?: return
            if (closed || !linked) return
            presence.parent?.parent?.child("from/${presence.key}")?.post(bytes)
        }

        override fun close() = end()

        /** Off the room: offline in its eyes. */
        override fun finish(): List<Task<*>> {
            linked = false
            val presence = presence ?: return emptyList()
            presence.onDisconnect().cancel()
            return listOf(presence.setValue(mapOf("online" to false)))
        }
    }

    /** A [ChildEventListener] with nothing to do but what's overridden; its cancelling an error. */
    private abstract inner class ChildEvents : ChildEventListener {
        override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) = Unit

        override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = Unit

        override fun onChildRemoved(snapshot: DataSnapshot) = Unit

        override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit

        override fun onCancelled(error: DatabaseError) = cancelled(error)
    }

    /** Where the code of the room this phone has open is kept, so [tidy] can remove one left behind. */
    interface OpenRoom {
        var code: String?

        /** Kept for the process alone: nothing left behind is found after a restart. */
        class InMemory : OpenRoom {
            override var code: String? = null
        }
    }

    companion object {
        const val LOG_TAG = "LudoPlusNetplay"

        /** How long opening a room or joining one waits for the relay before failing: never a hang. */
        const val CONNECT_MILLIS = 10_000L

        /** How long an error's report waits for App Check's token status. */
        const val APP_CHECK_MILLIS = 5_000L

        /** The database's failures for want of a way through, or load: busy, not an error. */
        private val LOAD_CODES = setOf(DatabaseError.DISCONNECTED, DatabaseError.MAX_RETRIES, DatabaseError.UNAVAILABLE, DatabaseError.NETWORK_ERROR)

        /**
         * App Check's status in an error's report, given its failure's [messages]: the latest, then the first since a
         * token when it differs.
         */
        internal fun appCheckStatus(messages: List<String>): String =
            "no token: " + messages.first() + messages.drop(1).joinToString("") { "\nFirst failure: $it" }

        /** Play Integrity's failures on the phone that are load, or passing: busy, not a refusal. */
        private val INTEGRITY_LOAD = setOf(-3, -8, -12, -17, -100)

        /** What Play Integrity's other failures on the phone mean, by code. */
        private val INTEGRITY_REFUSALS = mapOf(
            -1 to "Play Integrity isn't available on this phone: no Play Store, or one too old.",
            -2 to "There's no official Google Play Store on this phone.",
            -4 to "No Google account is signed in to the Play Store.",
            -5 to "Google Play doesn't know this app is installed.",
            -6 to "Google Play services is missing or turned off.",
            -7 to "The app's identity didn't match Google Play's records.",
            -9 to "The Play Store's integrity service couldn't be reached: the Play Store may need an update.",
            -14 to "The Play Store needs an update.",
            -15 to "Google Play services needs an update.",
            -16 to "The app asked Play Integrity for the wrong Cloud project: a build problem, not the phone's.",
        )

        /** App Check's exchange failing on Firebase's side: its HTTP code, and the body. */
        private val API_ERROR = Regex("""Error returned from API\. code: (\d+) body: (.*)""", RegexOption.DOT_MATCHES_ALL)

        /** The message in an error body from Google's APIs. */
        private val API_MESSAGE = Regex(""""message"\s*:\s*"([^"]*)"""")

        /**
         * Why App Check refused this phone a token, said plainly, from its first failure since a token ([error]); null
         * when it's load (no internet, a service unavailable, a rate limit) or a failure it can't tell. A refusal is
         * Play Integrity failing on the phone (`IntegrityServiceException`, an [ApiException] by Play Integrity's code)
         * or Firebase refusing the verdict (400, 403, or 404 from App Check's exchange).
         */
        internal fun appCheckRefusal(error: Exception?): String? {
            if (error is ApiException) {
                val code = error.statusCode
                if (code in INTEGRITY_LOAD) return null
                val what = INTEGRITY_REFUSALS[code] ?: "Play Integrity failed on the phone."
                return "$what (Play Integrity error $code)"
            }
            val api = API_ERROR.find(error?.message.orEmpty())?.groupValues ?: return null
            val code = api[1].toInt()
            if (code !in REFUSAL_HTTP_CODES) return null
            val reason = API_MESSAGE.find(api[2])?.groupValues?.get(1) ?: api[2].trim()
            return "Firebase refused this phone's Play Integrity verdict (HTTP $code: $reason). What it asks for is under " +
                "App Check > Apps > Play Integrity in the Firebase console."
        }

        /** App Check's exchange's refusals, rather than load. */
        private val REFUSAL_HTTP_CODES = setOf(400, 403, 404)

        /** Whether sign-in's failure ([error]) is for want of a way through, or its rate limit: load, not an error. */
        internal fun isSignInLoad(error: Exception?): Boolean = error is FirebaseNetworkException || error is FirebaseTooManyRequestsException

        /** Whether the database's failure [code] is for want of a way through, or load, not an error. */
        internal fun isLoadCode(code: Int): Boolean = code in LOAD_CODES

        /** The relay's statuses, as a read's failure words them (`Permission denied` is `permission_denied`), and their codes. */
        private val STATUS_CODES = mapOf(
            "datastale" to DatabaseError.DATA_STALE,
            "failure" to DatabaseError.OPERATION_FAILED,
            "permission_denied" to DatabaseError.PERMISSION_DENIED,
            "disconnected" to DatabaseError.DISCONNECTED,
            "expired_token" to DatabaseError.EXPIRED_TOKEN,
            "invalid_token" to DatabaseError.INVALID_TOKEN,
            "maxretries" to DatabaseError.MAX_RETRIES,
            "overriddenbyset" to DatabaseError.OVERRIDDEN_BY_SET,
            "unavailable" to DatabaseError.UNAVAILABLE,
            "network_error" to DatabaseError.NETWORK_ERROR,
            "write_canceled" to DatabaseError.WRITE_CANCELED,
        )

        /** A read's failure ([error], whose message words the relay's status) as its code; [DatabaseError.UNKNOWN_ERROR] for none. */
        internal fun readCode(error: Exception?): Int =
            STATUS_CODES[error?.message.orEmpty().trim().lowercase().replace(' ', '_')] ?: DatabaseError.UNKNOWN_ERROR

        /** A read's failure ([error]) as the relay worded it, with its code when the database knows it. */
        internal fun describe(error: Exception?): String {
            val message = error?.message.orEmpty()
            val code = readCode(error)
            return if (code == DatabaseError.UNKNOWN_ERROR) message else "$message ($code)"
        }

        /** Codes tried before hosting gives up: a clash is about one in a million per open room. */
        const val MAX_CLAIMS = 5

        /** The longest host name the rules let a room's `meta` hold. */
        const val MAX_NAME_LENGTH = 40
    }
}
