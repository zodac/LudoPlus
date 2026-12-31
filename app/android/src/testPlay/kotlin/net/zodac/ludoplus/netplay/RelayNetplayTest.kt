package net.zodac.ludoplus.netplay

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.AppCheckProvider
import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import java.net.HttpURLConnection
import java.io.File
import java.net.URI
import java.time.Duration
import kotlin.random.Random
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode

/**
 * [RelayNetplay] on the Firebase emulator (the database, with `firebase/database.rules.json`, and Auth), under the
 * `demo-ludoplus` project: each phone a Firebase app of its own, signed in anonymously. Skipped unless the emulator is
 * running - `.github/scripts/test_relay.sh` runs it.
 */
@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class RelayNetplayTest {

    private val database = System.getenv("FIREBASE_DATABASE_EMULATOR_HOST")
    private val auth = System.getenv("FIREBASE_AUTH_EMULATOR_HOST")
    private val apps = mutableListOf<FirebaseApp>()

    @Before
    fun emulator() {
        assumeTrue("The Firebase emulator isn't running (.github/scripts/test_relay.sh)", database != null && auth != null)
        owner("DELETE", "")
    }

    /**
     * Each phone offline when its test is done, and the rules as they ship again. Not deleted: Firebase Auth keeps hold of
     * the first app it was used with.
     */
    @After
    fun offline() {
        for (app in apps) FirebaseDatabase.getInstance(app).goOffline()
        if (database != null) owner("PUT", ".settings/rules", rules())
    }

    /**
     * A phone on the relay: its own Firebase app, signed in anonymously as it first hosts or joins. With [appCheckFailures],
     * App Check refuses it every token, failing with each in turn and then the last again; the emulator lets it in all
     * the same.
     */
    private inner class Phone(
        private val random: Random = Random.Default,
        reachable: Boolean = true,
        databaseReachable: Boolean = true,
        private val online: Boolean = true,
        appCheckFailures: List<String> = emptyList(),
    ) {
        val services: RelayServices
        val openRoom = RelayNetplay.OpenRoom.InMemory()
        var netplay: RelayNetplay
        val events = mutableListOf<LinkEvent>()

        /** The errors its relay reported, in place of the crash page. */
        val errors = mutableListOf<RelayException>()

        init {
            val options = FirebaseOptions.Builder()
                .setApplicationId("1:123456789012:android:0123456789abcdef")
                .setApiKey("AIzaSyTestTestTestTestTestTestTestTestT")
                .setProjectId(PROJECT)
                .setDatabaseUrl("https://$NAMESPACE.firebaseio.com")
                .build()
            val app = FirebaseApp.initializeApp(ApplicationProvider.getApplicationContext<Context>(), options, "phone${count++}")
            apps += app
            // Unreachable: sign-in sent to a port nothing listens on.
            val (authHost, authPort) = if (reachable) checkNotNull(auth).split(":") else listOf("127.0.0.1", "1")
            val (databaseHost, databasePort) = if (databaseReachable) checkNotNull(database).split(":") else listOf("127.0.0.1", "1")
            val appCheck = appCheckFailures.takeIf { it.isNotEmpty() }?.let { failures ->
                var asked = 0
                val provider = AppCheckProvider { Tasks.forException(FirebaseException(failures[minOf(asked++, failures.lastIndex)])) }
                FirebaseAppCheck.getInstance(app).apply { installAppCheckProviderFactory(AppCheckProviderFactory { provider }) }
            }
            services = RelayServices(
                FirebaseAuth.getInstance(app).apply { useEmulator(authHost, authPort.toInt()) },
                FirebaseDatabase.getInstance(app).apply { useEmulator(databaseHost, databasePort.toInt()) },
                appCheck,
            )
            services.database.goOffline()
            netplay = relay()
        }

        /** This phone's relay, as the app makes it at launch: [restart] makes another, as after the app was killed. */
        private fun relay() = RelayNetplay({ services }, random, { online }, openRoom, CONNECT_MILLIS, GRACE_MILLIS) { errors += it }

        fun restart() {
            netplay = relay()
        }

        /** Its anonymous uid: empty until it first signs in. */
        val uid: String get() = services.auth.currentUser?.uid.orEmpty()

        fun host(): Hosting {
            val hosting = netplay.host("Sam") { events += it }
            await("a room") { hosting.code.value != null }
            return hosting
        }

        fun join(code: String): Joining = netplay.join(code, "Jo") { events += it }

        /** Whether its database is connected, as it last heard. */
        fun connected(): () -> Boolean {
            var connected = false
            services.database.getReference(".info/connected").addValueEventListener(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    connected = snapshot.getValue(Boolean::class.java) == true
                }

                override fun onCancelled(error: DatabaseError) = Unit
            })
            return { connected }
        }

        /** What the other side sent, as text, in order. */
        val received: List<String> get() = events.filterIsInstance<LinkEvent.Received>().map { it.bytes.decodeToString() }
    }

    @Test
    fun `a host claims a room - under a code of its own, with the host's record of it`() {
        val host = Phone()
        val code = checkNotNull(host.host().code.value)

        assertTrue(JoinCode.isValid(code))
        assertEquals("\"${host.uid}\"", owner("GET", "rooms/$code/meta/host"))
        assertEquals("\"Sam\"", owner("GET", "rooms/$code/meta/name"))
        await("the host online") { owner("GET", "rooms/$code/hostOnline") == "true" }
        assertEquals("\"$code\"", owner("GET", "hosts/${host.uid}"))
    }

    @Test
    fun `a code already taken is passed over - the host draws another`() {
        val codes = Random(7).let { random -> List(2) { JoinCode.generate(random) } }
        owner("PUT", "rooms/${codes[0]}/meta", """{"host":"ada","name":"Ada","protocol":$PROTOCOL_VERSION,"created":${System.currentTimeMillis()}}""")

        val hosting = Phone(Random(7)).host()

        assertEquals(codes[1], hosting.code.value)
        assertEquals("\"ada\"", owner("GET", "rooms/${codes[0]}/meta/host"))
    }

    @Test
    fun `a guest joins - each side linked to the other, their messages arriving in order, and each inbox emptied`() {
        val host = Phone()
        val hosting = host.host()
        val guest = Phone()
        val joining = guest.join(checkNotNull(hosting.code.value))
        await("both linked") { LinkEvent.Connected(guest.uid) in host.events && guest.events.isNotEmpty() }
        assertEquals(listOf(LinkEvent.Connected(host.uid)), guest.events)

        for (i in 1..3) joining.send("""{"guest":$i}""".encodeToByteArray())
        for (i in 1..3) hosting.send(guest.uid, """{"host":$i}""".encodeToByteArray())
        await("every message") { host.received.size == 3 && guest.received.size == 3 }

        assertEquals(listOf("""{"guest":1}""", """{"guest":2}""", """{"guest":3}"""), host.received)
        assertEquals(listOf("""{"host":1}""", """{"host":2}""", """{"host":3}"""), guest.received)
        assertTrue(host.events.filterIsInstance<LinkEvent.Received>().all { it.endpoint == guest.uid })
        assertTrue(guest.events.filterIsInstance<LinkEvent.Received>().all { it.endpoint == host.uid })
        await("both inboxes emptied") {
            owner("GET", "rooms/${hosting.code.value}/from/${guest.uid}") == "null" && owner("GET", "rooms/${hosting.code.value}/to/${guest.uid}") == "null"
        }
    }

    @Test
    fun `a code with no room behind it - a disconnect, no connect, and never inside the call`() {
        val guest = Phone()
        guest.join("ABC234")
        guest.join("not a code")
        assertEquals(emptyList<LinkEvent>(), guest.events)

        await("both refused") { guest.events.size == 2 }
        assertEquals(
            setOf(LinkEvent.Disconnected("ABC234", LinkFailure.NO_ROOM), LinkEvent.Disconnected("not a code", LinkFailure.NO_ROOM)),
            guest.events.toSet(),
        )
    }

    @Test
    fun `sign-in out of reach with the phone off the internet - a join and a room fail as no internet, not errors`() {
        val phone = Phone(reachable = false, online = false)
        val hosting = phone.netplay.host("Sam") {}
        phone.join("ABC234")

        await("both failed") { hosting.failure.value != null && phone.events.isNotEmpty() }
        assertEquals(LinkFailure.OFFLINE, hosting.failure.value)
        assertEquals(null, hosting.code.value)
        assertEquals(listOf(LinkEvent.Disconnected("ABC234", LinkFailure.OFFLINE)), phone.events)
        assertEquals(emptyList<RelayException>(), phone.errors)
    }

    @Test
    fun `a room whose host is offline takes no guest - it's away`() {
        val host = Phone()
        val code = checkNotNull(host.host().code.value)
        await("the host online") { owner("GET", "rooms/$code/hostOnline") == "true" }
        owner("PUT", "rooms/$code/hostOnline", "false")

        val guest = Phone()
        guest.join(code)

        await("refused") { guest.events.isNotEmpty() }
        assertEquals(listOf(LinkEvent.Disconnected(code, LinkFailure.HOST_AWAY)), guest.events)
    }

    @Test
    fun `a guest leaving - the host told, and nothing it sends after arrives`() {
        val host = Phone()
        val hosting = host.host()
        val guest = Phone()
        val joining = guest.join(checkNotNull(hosting.code.value))
        await("linked") { LinkEvent.Connected(guest.uid) in host.events && LinkEvent.Connected(host.uid) in guest.events }

        joining.close()
        joining.send("late".encodeToByteArray())

        await("the host told") { LinkEvent.Disconnected(guest.uid) in host.events }
        assertEquals("false", owner("GET", "rooms/${hosting.code.value}/guests/${guest.uid}/online"))
        assertEquals(emptyList<String>(), host.received)
    }

    @Test
    fun `the host closing - its guest told, its room and its record of it gone`() {
        val host = Phone()
        val hosting = host.host()
        val code = checkNotNull(hosting.code.value)
        val guest = Phone()
        guest.join(code)
        await("linked") { LinkEvent.Connected(guest.uid) in host.events && LinkEvent.Connected(host.uid) in guest.events }

        hosting.close()

        await("the guest told") { LinkEvent.Disconnected(host.uid) in guest.events }
        await("the room gone") { owner("GET", "rooms/$code/meta") == "null" && owner("GET", "hosts/${host.uid}") == "null" }
        assertEquals(null, hosting.code.value)
    }

    @Test
    fun `a guest's connection dropping - both sides told, and it joins again as itself, its stale inbox emptied`() {
        val host = Phone()
        val hosting = host.host()
        val code = checkNotNull(hosting.code.value)
        val guest = Phone()
        guest.join(code)
        await("linked") { LinkEvent.Connected(guest.uid) in host.events && LinkEvent.Connected(host.uid) in guest.events }
        val uid = guest.uid

        guest.services.database.goOffline()
        // The server's part, its on-disconnect write: the emulator now and then never makes it for a connection dropped
        // straight after linking (every run on CI), so it's made here.
        owner("PUT", "rooms/$code/guests/$uid", """{"online": false}""")
        await("both told", seen = {
            "Host's events: ${host.events}\nGuest's events: ${guest.events}\nThe guest's presence: ${owner("GET", "rooms/$code/guests/$uid")}"
        }) { LinkEvent.Disconnected(uid) in host.events && LinkEvent.Disconnected(host.uid) in guest.events }
        owner("PUT", "rooms/$code/to/$uid/stale", "\"sent while it was away\"")
        host.events.clear()
        guest.events.clear()

        val joining = guest.join(code)
        await("linked again") { LinkEvent.Connected(uid) in host.events && LinkEvent.Connected(host.uid) in guest.events }
        assertEquals(uid, guest.uid)
        hosting.send(uid, "back".encodeToByteArray())
        joining.send("hello again".encodeToByteArray())
        await("messages again") { guest.received.isNotEmpty() && host.received.isNotEmpty() }
        assertEquals(listOf("back"), guest.received)
        assertEquals(listOf("hello again"), host.received)
    }

    @Test
    fun `the host's connection dropping - its guest waits, and takes its link back once the host is back, the host none the wiser`() {
        val host = Phone()
        val hosting = host.host()
        val code = checkNotNull(hosting.code.value)
        val guest = Phone()
        guest.join(code)
        await("linked") { LinkEvent.Connected(guest.uid) in host.events && LinkEvent.Connected(host.uid) in guest.events }

        host.services.database.goOffline()
        await("the guest told") { LinkEvent.Disconnected(host.uid) in guest.events }
        assertEquals(false, hosting.connected.value)
        assertEquals("false", owner("GET", "rooms/$code/hostOnline"))
        guest.events.clear()
        guest.join(code)
        await("the host away") { guest.events.isNotEmpty() }
        assertEquals(listOf(LinkEvent.Disconnected(code, LinkFailure.HOST_AWAY)), guest.events)

        host.services.database.goOnline()
        await("the host back") { hosting.connected.value && owner("GET", "rooms/$code/hostOnline") == "true" }
        guest.events.clear()
        val joining = guest.join(code)
        await("linked again") { LinkEvent.Connected(host.uid) in guest.events }
        joining.send("back".encodeToByteArray())
        await("its message") { host.received.isNotEmpty() }
        // Past the grace: the guest was never gone, as far as the host's session goes.
        pass(GRACE_MILLIS + 500)
        assertEquals(listOf(LinkEvent.Connected(guest.uid), LinkEvent.Received(guest.uid, "back".encodeToByteArray())), host.events)
        assertEquals(code, hosting.code.value)
    }

    @Test
    fun `a guest not back in the grace after its host's connection returns - the host told it's gone`() {
        val host = Phone()
        val hosting = host.host()
        val guest = Phone()
        guest.join(checkNotNull(hosting.code.value))
        await("linked") { LinkEvent.Connected(guest.uid) in host.events && LinkEvent.Connected(host.uid) in guest.events }

        host.services.database.goOffline()
        await("the guest told") { guest.events.any { it is LinkEvent.Disconnected } }
        host.services.database.goOnline()
        await("the host back") { hosting.connected.value }
        assertTrue(LinkEvent.Disconnected(guest.uid) !in host.events)

        await("the guest gone") { LinkEvent.Disconnected(guest.uid) in host.events }
    }

    @Test
    fun `a relay that doesn't answer - opening a room and joining one give up in time, the database offline after`() {
        val phone = Phone(databaseReachable = false)
        val connected = phone.connected()
        val hosting = phone.netplay.host("Sam") {}
        phone.join("ABC234")

        await("both given up") { hosting.failure.value != null && phone.events.isNotEmpty() }
        assertEquals(LinkFailure.BUSY, hosting.failure.value)
        assertEquals(listOf(LinkEvent.Disconnected("ABC234", LinkFailure.BUSY)), phone.events)
        assertTrue(!connected())
        assertEquals(emptyList<RelayException>(), phone.errors)
    }

    @Test
    fun `a relay that refuses - opening a room and joining one are errors reported, not busy, and nothing is told`() {
        val host = Phone()
        val code = checkNotNull(host.host().code.value)
        owner("PUT", ".settings/rules", LOCKED)

        val phone = Phone()
        val hosting = phone.netplay.host("Sam") {}
        phone.join(code)

        await("both reported") { phone.errors.size == 2 }
        assertEquals(
            setOf("Couldn't open a room: Permission denied (-3)", "Couldn't join a game: Couldn't find the room: Permission denied (-3)"),
            phone.errors.map { it.message }.toSet(),
        )
        assertNull(hosting.failure.value)
        assertNull(hosting.code.value)
        assertEquals(emptyList<LinkEvent>(), phone.events)
    }

    @Test
    fun `App Check refusing this phone - joining and opening a room fail as unverified, not errors, and nothing is told`() {
        val host = Phone()
        val code = checkNotNull(host.host().code.value)

        val phone = Phone(appCheckFailures = listOf(REFUSED, "Too many attempts."))
        val hosting = phone.netplay.host("Sam") {}
        phone.join(code)

        await("both failed") { hosting.failure.value != null && phone.events.isNotEmpty() }
        assertEquals(LinkFailure.UNVERIFIED, hosting.failure.value)
        assertEquals(listOf<LinkEvent>(LinkEvent.Disconnected(code, LinkFailure.UNVERIFIED)), phone.events)
        assertNull(hosting.code.value)
        assertEquals(emptyList<RelayException>(), phone.errors)
        assertEquals("", phone.uid)
    }

    @Test
    fun `App Check failing short of a refusal - sign-in goes ahead, and a report names its first failure, not only the retry's`() {
        val host = Phone()
        val code = checkNotNull(host.host().code.value)
        owner("PUT", ".settings/rules", LOCKED)

        val unavailable = "Error returned from API. code: 503 body: Service unavailable."
        val guest = Phone(appCheckFailures = listOf(unavailable, "Too many attempts."))
        guest.join(code)

        await("reported") { guest.errors.isNotEmpty() }
        val error = guest.errors.single()
        assertEquals(
            "Couldn't join a game: Couldn't find the room: Permission denied (-3)\nApp Check: no token: Too many attempts.\n" +
                "First failure: $unavailable",
            error.message,
        )
        assertEquals(listOf("Too many attempts.", unavailable), error.suppressed.map { it.message })
    }

    @Test
    fun `a room that refuses its guest - going online in it is an error reported`() {
        val host = Phone()
        val code = checkNotNull(host.host().code.value)
        await("the host online") { owner("GET", "rooms/$code/hostOnline") == "true" }
        // More than a day old: the rules take no more guests.
        owner("PUT", "rooms/$code/meta/created", "0")

        val guest = Phone()
        guest.join(code)

        await("reported") { guest.errors.isNotEmpty() }
        assertEquals(listOf("Couldn't join a game: Couldn't go online in the room: Permission denied (-3)"), guest.errors.map { it.message })
        assertEquals(emptyList<LinkEvent>(), guest.events)
    }

    @Test
    fun `a listener the relay cancels mid-game - an error reported`() {
        val host = Phone()
        host.host()
        owner("PUT", ".settings/rules", LOCKED)

        await("reported") { host.errors.isNotEmpty() }
        assertTrue(host.errors.first().message.orEmpty().startsWith("A listener was cancelled: "))
    }

    @Test
    fun `a room left open by an app killed mid-game - removed once tidied after a restart, and forgotten`() {
        val host = Phone()
        val code = checkNotNull(host.host().code.value)
        assertEquals(code, host.openRoom.code)
        host.services.database.goOffline()

        host.restart()
        host.netplay.tidy()

        await("the room gone") { owner("GET", "rooms/$code/meta") == "null" && owner("GET", "hosts/${host.uid}") == "null" }
        await("forgotten") { host.openRoom.code == null }
    }

    @Test
    fun `the host leaving - its guest told, the room kept with its host away, and opened again by its host, its guest back`() {
        val host = Phone()
        val hosting = host.host()
        val code = checkNotNull(hosting.code.value)
        val guest = Phone()
        guest.join(code)
        await("linked") { LinkEvent.Connected(guest.uid) in host.events && LinkEvent.Connected(host.uid) in guest.events }

        hosting.leave()

        await("the guest told") { LinkEvent.Disconnected(host.uid) in guest.events }
        await("the host away") { owner("GET", "rooms/$code/hostOnline") == "false" }
        assertEquals("\"$code\"", owner("GET", "hosts/${host.uid}"))
        assertEquals(code, host.openRoom.code)
        assertEquals(null, hosting.code.value)
        val meanwhile = Phone()
        meanwhile.join(code)
        await("refused") { meanwhile.events.isNotEmpty() }
        assertEquals(listOf(LinkEvent.Disconnected(code, LinkFailure.HOST_AWAY)), meanwhile.events)

        // Continue, after the app was killed.
        host.restart()
        val reopened = host.netplay.host("Sam", code) { host.events += it }
        await("open again") { reopened.code.value == code }
        assertEquals("true", owner("GET", "rooms/$code/hostOnline"))
        guest.events.clear()
        guest.join(code)
        await("linked again") { LinkEvent.Connected(host.uid) in guest.events }
    }

    @Test
    fun `a room another phone hosts - or one gone - isn't opened again`() {
        val host = Phone()
        val code = checkNotNull(host.host().code.value)
        val other = Phone()

        val theirs = other.netplay.host("Ada", code) {}
        await("refused") { theirs.failure.value != null }
        assertEquals(LinkFailure.NO_ROOM, theirs.failure.value)
        await("the host still online") { owner("GET", "rooms/$code/hostOnline") == "true" }

        val gone = other.netplay.host("Ada", if (code == "K7QM3X") "K7QM3Y" else "K7QM3X") {}
        await("refused") { gone.failure.value != null }
        assertEquals(LinkFailure.NO_ROOM, gone.failure.value)
        assertEquals(emptyList<RelayException>(), other.errors)
    }

    @Test
    fun `a room closed is forgotten - and with none left open, tidying holds no connection`() {
        val host = Phone()
        val hosting = host.host()
        hosting.close()
        await("forgotten") { host.openRoom.code == null }
        val connected = host.connected()
        await("offline") { !connected() }

        host.netplay.tidy()
        pass(500)
        assertTrue(!connected())
    }

    @Test
    fun `a host opening another room takes away the one it left open`() {
        val host = Phone()
        val first = checkNotNull(host.host().code.value)

        val second = checkNotNull(host.host().code.value)

        assertNotEquals(first, second)
        await("the first gone") { owner("GET", "rooms/$first/meta") == "null" }
        assertEquals("\"$second\"", owner("GET", "hosts/${host.uid}"))
    }

    @Test
    fun `no connection is held once every room is closed - the database offline outside a game`() {
        val host = Phone()
        val hosting = host.host()
        val guest = Phone()
        val joining = guest.join(checkNotNull(hosting.code.value))
        await("linked") { LinkEvent.Connected(guest.uid) in host.events && LinkEvent.Connected(host.uid) in guest.events }
        val hostConnected = host.connected()
        val guestConnected = guest.connected()
        await("both connected") { hostConnected() && guestConnected() }

        joining.close()
        hosting.close()

        await("both offline") { !hostConnected() && !guestConnected() }
    }

    @Test
    fun `a lobby over the relay - the guest's hello seats it`() {
        val host = Phone()
        lateinit var hosting: Hosting
        val session = HostSession(
            seats = listOf(LobbySeat(SeatKind.HOST, "Sam", PlayerColour.RED), LobbySeat(SeatKind.ONLINE, null, PlayerColour.GREEN)),
            send = { endpoint, message -> hosting.send(endpoint, NetCodec.encode(message)) },
        )
        hosting = host.netplay.host("Sam") { event ->
            when (event) {
                is LinkEvent.Connected -> session.connected(event.endpoint)
                is LinkEvent.Received -> session.received(event.endpoint, event.bytes)
                is LinkEvent.Disconnected -> session.disconnected(event.endpoint)
            }
        }
        await("a room") { hosting.code.value != null }

        val guest = Phone()
        lateinit var joining: Joining
        val guestSession = GuestSession { message -> joining.send(NetCodec.encode(message)) }
        joining = guest.netplay.join(checkNotNull(hosting.code.value), "Jo") { event ->
            when (event) {
                is LinkEvent.Connected -> guestSession.hello("Jo", PlayerColour.GREEN)
                is LinkEvent.Received -> guestSession.received(event.bytes)
                is LinkEvent.Disconnected -> guestSession.lost()
            }
        }

        await("seated") { guestSession.state.value is GuestState.Seated }
        assertEquals(1, (guestSession.state.value as GuestState.Seated).seat)
        assertEquals("Jo", session.seats.value[1].name)
    }

    @Test
    fun `a game over the relay - a guest that drops rejoins its seat by token, sent the game as it stands`() {
        val host = Phone()
        lateinit var hosting: Hosting
        val session = HostSession(
            seats = listOf(LobbySeat(SeatKind.HOST, "Sam", PlayerColour.RED), LobbySeat(SeatKind.ONLINE, null, PlayerColour.GREEN)),
            send = { endpoint, message -> hosting.send(endpoint, NetCodec.encode(message)) },
        )
        hosting = host.netplay.host("Sam") { event ->
            when (event) {
                is LinkEvent.Connected -> session.connected(event.endpoint)
                is LinkEvent.Received -> session.received(event.endpoint, event.bytes)
                is LinkEvent.Disconnected -> session.disconnected(event.endpoint)
            }
        }
        await("a room") { hosting.code.value != null }
        val code = checkNotNull(hosting.code.value)

        val guest = Phone()
        lateinit var joining: Joining
        val guestSession = GuestSession { message -> joining.send(NetCodec.encode(message)) }
        fun link(onConnected: () -> Unit) {
            joining = guest.netplay.join(code, "Jo") { event ->
                when (event) {
                    is LinkEvent.Connected -> onConnected()
                    is LinkEvent.Received -> guestSession.received(event.bytes)
                    is LinkEvent.Disconnected -> guestSession.lost(event.failure)
                }
            }
        }
        link { guestSession.hello("Jo", PlayerColour.GREEN) }
        await("seated") { guestSession.state.value is GuestState.Seated }
        assertTrue(session.start())
        val players = listOf(PlayerConfig(1, PlayerType.HUMAN, "Sam"), PlayerConfig(2, PlayerType.ONLINE, "Jo"))
        val game = StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), first = 0, id = "a".repeat(32))
        session.gameChanged(game)
        await("playing") { guestSession.state.value is GuestState.Playing }

        guest.services.database.goOffline()
        await("both told") { guestSession.state.value is GuestState.Reconnecting && session.away.value == setOf(1) }
        link { guestSession.rejoin() }
        await("back") { guestSession.state.value is GuestState.Playing && session.away.value.isEmpty() }
        assertEquals(1, (guestSession.state.value as GuestState.Playing).seat)
        assertEquals(game.state, (guestSession.state.value as GuestState.Playing).game.state)
    }

    /**
     * Runs the main looper until [condition] holds, failing after [TIMEOUT_MILLIS]. Its clock is moved on as real time
     * passes, so the relay's own time limits run as they would. A timeout's message ends with [seen], what the test saw.
     */
    private fun await(what: String, seen: () -> String = { "" }, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MILLIS
        while (true) {
            tick()
            if (condition()) return
            check(System.currentTimeMillis() < deadline) { "Timed out waiting for $what${seen().let { if (it.isEmpty()) "" else "\n$it" }}" }
        }
    }

    /** Runs the main looper for [millis] of real time, its clock with it. */
    private fun pass(millis: Long) {
        val end = System.currentTimeMillis() + millis
        while (System.currentTimeMillis() < end) tick()
    }

    private fun tick() {
        Thread.sleep(POLL_MILLIS)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(POLL_MILLIS))
    }

    /** The rules as they ship, read from the repository. */
    private fun rules(): String {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "firebase/database.rules.json") }.first { it.exists() }
        return file.readText()
    }

    /** The emulator's database at [path] as its owner, past the rules: what [method] gives back, as JSON. */
    private fun owner(method: String, path: String, body: String? = null): String {
        val connection = URI("http://$database/$path.json?ns=$NAMESPACE").toURL().openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.setRequestProperty("Authorization", "Bearer owner")
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body.encodeToByteArray()) }
        }
        check(connection.responseCode == HttpURLConnection.HTTP_OK) { "$method $path: ${connection.responseCode}" }
        return connection.inputStream.use { it.readBytes().decodeToString() }
    }

    private companion object {
        const val PROJECT = "demo-ludoplus"
        const val NAMESPACE = "$PROJECT-default-rtdb"

        /** App Check's exchange refusing a phone's verdict, as Firebase words it. */
        const val REFUSED = "Error returned from API. code: 403 body: {\"error\": {\"code\": 403, \"message\": \"App attestation failed.\"}}"

        /** Rules that refuse every read and write, as a database still locked, or App Check refusing, would. */
        const val LOCKED = """{"rules": {".read": false, ".write": false}}"""
        const val TIMEOUT_MILLIS = 15_000L
        const val POLL_MILLIS = 10L

        /** The relay's time limits, short for the tests: a phone that can't link gives up after [CONNECT_MILLIS]. */
        const val CONNECT_MILLIS = 2_000L
        const val GRACE_MILLIS = 2_000L
        var count = 0
    }
}
