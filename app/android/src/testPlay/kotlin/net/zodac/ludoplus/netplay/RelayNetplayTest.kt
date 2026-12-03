package net.zodac.ludoplus.netplay

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import java.net.HttpURLConnection
import java.net.URI
import kotlin.random.Random
import net.zodac.ludoplus.model.PlayerColour
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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

    /** Each phone offline when its test is done. Not deleted: Firebase Auth keeps hold of the first app it was used with. */
    @After
    fun offline() {
        for (app in apps) FirebaseDatabase.getInstance(app).goOffline()
    }

    /** A phone on the relay: its own Firebase app, signed in anonymously as it first hosts or joins. */
    private inner class Phone(random: Random = Random.Default, reachable: Boolean = true, online: Boolean = true) {
        val services: RelayServices
        val netplay: RelayNetplay
        val events = mutableListOf<LinkEvent>()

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
            val (databaseHost, databasePort) = checkNotNull(database).split(":")
            services = RelayServices(
                FirebaseAuth.getInstance(app).apply { useEmulator(authHost, authPort.toInt()) },
                FirebaseDatabase.getInstance(app).apply { useEmulator(databaseHost, databasePort.toInt()) },
            )
            services.database.goOffline()
            netplay = RelayNetplay({ services }, random, online = { online })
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
        assertEquals("true", owner("GET", "rooms/$code/hostOnline"))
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
    fun `a relay out of reach - a join and a room fail as busy while the phone is online, as no internet while it isn't`() {
        for ((online, failure) in listOf(true to LinkFailure.BUSY, false to LinkFailure.OFFLINE)) {
            val phone = Phone(reachable = false, online = online)
            val hosting = phone.netplay.host("Sam") {}
            phone.join("ABC234")

            await("both failed") { hosting.failure.value != null && phone.events.isNotEmpty() }
            assertEquals(failure, hosting.failure.value)
            assertEquals(null, hosting.code.value)
            assertEquals(listOf(LinkEvent.Disconnected("ABC234", failure)), phone.events)
        }
    }

    @Test
    fun `a room whose host is offline takes no guest`() {
        val host = Phone()
        val code = checkNotNull(host.host().code.value)
        await("the host online") { owner("GET", "rooms/$code/hostOnline") == "true" }
        owner("PUT", "rooms/$code/hostOnline", "false")

        val guest = Phone()
        guest.join(code)

        await("refused") { guest.events.isNotEmpty() }
        assertEquals(listOf(LinkEvent.Disconnected(code, LinkFailure.NO_ROOM)), guest.events)
    }

    @Test
    fun `a guest leaving - the host told, and nothing it sends after arrives`() {
        val host = Phone()
        val hosting = host.host()
        val guest = Phone()
        val joining = guest.join(checkNotNull(hosting.code.value))
        await("linked") { LinkEvent.Connected(guest.uid) in host.events }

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
        await("linked") { LinkEvent.Connected(host.uid) in guest.events }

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
        await("linked") { LinkEvent.Connected(guest.uid) in host.events }
        val uid = guest.uid

        guest.services.database.goOffline()
        await("both told") { LinkEvent.Disconnected(uid) in host.events && LinkEvent.Disconnected(host.uid) in guest.events }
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
    fun `the host's connection dropping - its guest told, and the room open to it again once the host is back`() {
        val host = Phone()
        val hosting = host.host()
        val code = checkNotNull(hosting.code.value)
        val guest = Phone()
        guest.join(code)
        await("linked") { LinkEvent.Connected(guest.uid) in host.events }

        host.services.database.goOffline()
        await("both told") { LinkEvent.Disconnected(guest.uid) in host.events && LinkEvent.Disconnected(host.uid) in guest.events }
        assertEquals("false", owner("GET", "rooms/$code/hostOnline"))

        host.services.database.goOnline()
        await("the host back") { owner("GET", "rooms/$code/hostOnline") == "true" }
        host.events.clear()
        guest.events.clear()
        guest.join(code)
        await("linked again") { LinkEvent.Connected(guest.uid) in host.events && LinkEvent.Connected(host.uid) in guest.events }
        assertEquals(code, hosting.code.value)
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
        await("linked") { LinkEvent.Connected(guest.uid) in host.events }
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

    /** Runs the main looper until [condition] holds, failing after [TIMEOUT_MILLIS]. */
    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MILLIS
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            check(System.currentTimeMillis() < deadline) { "Timed out waiting for $what" }
            Thread.sleep(POLL_MILLIS)
        }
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
        const val TIMEOUT_MILLIS = 15_000L
        const val POLL_MILLIS = 10L
        var count = 0
    }
}
