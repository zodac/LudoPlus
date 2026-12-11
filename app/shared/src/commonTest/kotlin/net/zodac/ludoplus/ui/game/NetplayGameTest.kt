package net.zodac.ludoplus.ui.game

import androidx.lifecycle.viewModelScope
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.game.InProgressGameRepository
import net.zodac.ludoplus.data.game.SavedGameJson
import net.zodac.ludoplus.data.records.GameRecordRepository
import net.zodac.ludoplus.data.records.InMemoryGameResultDao
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LogNoteKind
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.game.TurnPhase
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.netplay.GuestState
import net.zodac.ludoplus.netplay.HOST_RETURN_GRACE_MILLIS
import net.zodac.ludoplus.netplay.InMemoryRelay
import net.zodac.ludoplus.netplay.LinkFailure
import net.zodac.ludoplus.netplay.NetMessage
import net.zodac.ludoplus.netplay.Netplay
import net.zodac.ludoplus.netplay.NoNetplay
import net.zodac.ludoplus.netplay.PROTOCOL_VERSION
import net.zodac.ludoplus.netplay.RefusedReason
import net.zodac.ludoplus.netplay.ScriptedGuest
import net.zodac.ludoplus.netplay.ScriptedHost
import net.zodac.ludoplus.netplay.SeatKind

/** A game across phones over the relay ([InMemoryRelay]), through the view model: the host's lobby and game, and a guest's. */
@OptIn(ExperimentalCoroutinesApi::class)
class NetplayGameTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(
        records: GameRecordRepository = GameRecordRepository(InMemoryGameResultDao()),
        seed: Int = 1,
        settings: SettingsRepository = SettingsRepository(InMemoryPreferences()),
        saved: InProgressGameRepository = InProgressGameRepository(InMemoryPreferences(), backgroundScope),
        netplay: Netplay = NoNetplay,
    ): GameViewModel =
        GameViewModel(
            settings,
            saved,
            records,
            Random(seed),
            elapsedMillis = { 0L },
            now = { 1_000L },
            netplay = netplay,
        ).also {
            it.setPacing(GamePacing(thinkMillis = 700, pawnsAnimated = false, dieAnimated = false))
            runCurrent()
        }

    private val relay = InMemoryRelay()

    /** What the host, Sam's phone, has sent: to whom, and what. */
    private val hostSent get() = relay.sent.filter { it.from == "sam" }.map { it.to to it.message }

    /** Jo's phone in the host's game: what it sends is the test's to say. */
    private lateinit var jo: ScriptedGuest

    /** Ada's phone, in seat 3, where the host has one ([hostWithGuest]). */
    private lateinit var ada: ScriptedGuest

    /** A host with seat 2 an Online seat, Jo's phone in it, and with [ada], seat 3 one with Ada's; and the game started. */
    private fun TestScope.hostWithGuest(
        seed: Int = 1,
        ada: Boolean = false,
        settings: SettingsRepository = SettingsRepository(InMemoryPreferences()),
        saved: InProgressGameRepository = InProgressGameRepository(InMemoryPreferences(), backgroundScope),
    ): GameViewModel {
        val host = viewModel(seed = seed, settings = settings, saved = saved)
        host.setupForm.setPlayerCount(if (ada) 3 else 2)
        host.setupForm.setPlayerType(2, PlayerType.ONLINE)
        if (ada) host.setupForm.setPlayerType(3, PlayerType.ONLINE)
        assertTrue(host.setupHasOnlineSeats)
        host.openLobby(relay.phone("sam")) { "Player $it" }
        runCurrent()
        assertEquals(SeatKind.ONLINE, host.lobby.value?.get(1)?.kind)
        assertFalse(host.startHostedGame { "Player $it" })
        jo = ScriptedGuest(relay, "jo", checkNotNull(host.roomCode.value))
        runCurrent()
        jo.send(NetMessage.Hello(PROTOCOL_VERSION, "Jo", null))
        if (ada) {
            this@NetplayGameTest.ada = ScriptedGuest(relay, "ada", checkNotNull(host.roomCode.value))
            runCurrent()
            this@NetplayGameTest.ada.send(NetMessage.Hello(PROTOCOL_VERSION, "Ada", null))
        }
        runCurrent()
        assertEquals("Jo", host.lobby.value?.get(1)?.name)
        assertTrue(host.startHostedGame { "Player $it" })
        runCurrent()
        return host
    }

    /** Sam's phone hosting a room, scripted, and Jo's ([guest]) joined to it by its code, seated at seat 2. */
    private fun TestScope.joinedGuest(guest: GameViewModel): ScriptedHost {
        val host = ScriptedHost(relay)
        guest.join(relay.phone("jo"), host.code, "Jo", null)
        runCurrent()
        assertEquals("jo" to NetMessage.Hello(PROTOCOL_VERSION, "Jo", null), host.received.single())
        host.send("jo", NetMessage.Welcome(1, "t1"))
        runCurrent()
        return host
    }

    private val players = listOf(PlayerConfig(1, PlayerType.HUMAN, "Sam"), PlayerConfig(2, PlayerType.ONLINE, "Jo"))

    /** Jo's seat's token, as the host gave it. */
    private fun joToken(): String = (hostSent.first { it.first == "jo" && it.second is NetMessage.Welcome }.second as NetMessage.Welcome).token

    @Test
    fun `a host leaving a game under way keeps its room - and Continue opens it again, paused until its guest is back in its own seat`() = runTest(dispatcher) {
        val settings = SettingsRepository(InMemoryPreferences())
        val saved = InProgressGameRepository(InMemoryPreferences(), backgroundScope)
        val host = hostWithGuest(samNoSix, settings = settings, saved = saved)
        val code = checkNotNull(host.roomCode.value)
        val token = joToken()
        host.leaveOnline()
        runCurrent()
        // Not ended: the room is there, its host away.
        assertFalse(NetMessage.Ended in jo.received)
        assertEquals(setOf(code), relay.codes)
        assertNotNull(settings.hostedRoom.first())

        // Continue, on the host's phone.
        val back = viewModel(settings = settings, saved = saved, netplay = relay.phone("sam"))
        assertTrue(back.resumeGame())
        runCurrent()
        assertEquals(code, back.roomCode.value)
        assertTrue(back.paused.value)
        assertEquals(PlayerType.ONLINE, back.game.value?.players?.get(1)?.type)
        assertEquals(listOf(LogNoteKind.PAUSED), assertNotNull(back.game.value).notes.map { it.kind })

        // Jo's phone comes back to its own seat, by its token.
        val again = ScriptedGuest(relay, "jo", code)
        runCurrent()
        again.send(NetMessage.Hello(PROTOCOL_VERSION, "Jo", null, token))
        runCurrent()
        assertEquals(NetMessage.Welcome(1, token), again.received.first())
        assertFalse(back.paused.value)
        assertEquals(listOf(LogNoteKind.PAUSED to null, LogNoteKind.BACK to 1), assertNotNull(back.game.value).notes.map { it.kind to it.player })
        assertEquals(SavedGameJson.encode(assertNotNull(back.game.value), withLog = false), (again.received.last() as NetMessage.Game).json)
    }

    @Test
    fun `Continue on a host whose room is gone plays on offline - the CPU in its guests' seats - and says so`() = runTest(dispatcher) {
        val settings = SettingsRepository(InMemoryPreferences())
        val saved = InProgressGameRepository(InMemoryPreferences(), backgroundScope)
        val host = hostWithGuest(samNoSix, settings = settings, saved = saved)
        host.leaveOnline()
        runCurrent()
        relay.phone("sam").tidy()
        assertTrue(relay.codes.isEmpty())

        val back = viewModel(settings = settings, saved = saved, netplay = relay.phone("sam"))
        assertTrue(back.resumeGame())
        runCurrent()
        assertNull(back.roomCode.value)
        assertFalse(back.paused.value)
        assertEquals(PlayerType.AI, back.game.value?.players?.get(1)?.type)
        assertEquals(LogNoteKind.OFFLINE, assertNotNull(back.game.value).notes.last().kind)
        assertNull(settings.hostedRoom.first())
    }

    @Test
    fun `a game started after a host left one forgets its room - and takes it off the relay`() = runTest(dispatcher) {
        val settings = SettingsRepository(InMemoryPreferences())
        val saved = InProgressGameRepository(InMemoryPreferences(), backgroundScope)
        hostWithGuest(samNoSix, settings = settings, saved = saved).leaveOnline()
        runCurrent()
        assertEquals(1, relay.codes.size)

        val next = viewModel(settings = settings, saved = saved, netplay = relay.phone("sam"))
        next.setupForm.setPlayerType(2, PlayerType.AI)
        assertTrue(next.startGame { "Player $it" })
        runCurrent()
        assertTrue(relay.codes.isEmpty())
        assertNull(settings.hostedRoom.first())
    }

    @Test
    fun `a host's room kept for Continue is forgotten once the host closes it - its guests told the game is over`() = runTest(dispatcher) {
        val settings = SettingsRepository(InMemoryPreferences())
        val host = hostWithGuest(samNoSix, settings = settings)
        assertNotNull(settings.hostedRoom.first())
        host.closeLobby()
        runCurrent()
        assertTrue(NetMessage.Ended in jo.received)
        assertTrue(relay.codes.isEmpty())
        assertNull(settings.hostedRoom.first())
    }

    @Test
    fun `a guest whose host leaves waits for it - then can carry the game on offline, as its own seat`() = runTest(dispatcher) {
        val saved = InProgressGameRepository(InMemoryPreferences(), backgroundScope)
        val guest = viewModel(saved = saved)
        val host = joinedGuest(guest)
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), id = "a".repeat(32)))))
        runCurrent()
        guest.playOnOffline()
        assertEquals(1, guest.game.value?.guestSeat)

        host.leave()
        runCurrent()
        advanceTimeBy(NetJoining.REJOIN_RETRY_MILLIS + 1)
        runCurrent()
        assertEquals(true, (guest.guestState.value as? GuestState.Reconnecting)?.hostAway)
        advanceTimeBy(NetJoining.RECONNECT_MILLIS)
        runCurrent()
        assertEquals(GuestState.Lost, guest.guestState.value)

        guest.playOnOffline()
        runCurrent()
        val game = assertNotNull(guest.game.value)
        assertNull(game.guestSeat)
        assertEquals(1, game.mySeat)
        assertEquals(listOf(PlayerType.AI, PlayerType.HUMAN), game.players.map { it.type })
        assertEquals(LogNoteKind.OFFLINE, game.notes.last().kind)
        assertNull(guest.guestState.value)
        assertEquals(1, saved.load()?.mySeat)
        // The CPU plays Sam's seat, which goes first.
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(0, guest.game.value?.state?.lastEvent?.player)
    }

    @Test
    fun `with every guest gone the host's game pauses - nobody plays - and carries on as one comes back`() = runTest(dispatcher) {
        val host = hostWithGuest(samNoSix)
        jo.send(NetMessage.Leave)
        runCurrent()
        assertTrue(host.paused.value)
        assertEquals(listOf(LogNoteKind.LEFT, LogNoteKind.PAUSED), assertNotNull(host.game.value).notes.map { it.kind })
        val before = assertNotNull(host.game.value).state
        host.roll()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(before, host.game.value?.state)

        jo.send(NetMessage.Hello(PROTOCOL_VERSION, "Jo", null))
        runCurrent()
        assertFalse(host.paused.value)
        passToJo(host)
    }

    @Test
    fun `a game paused with every guest gone stops being online after five minutes - its room closed - the CPU playing their seats`() = runTest(dispatcher) {
        val host = hostWithGuest(samNoSix)
        jo.send(NetMessage.Leave)
        runCurrent()
        advanceTimeBy(NetHosting.ABANDON_MILLIS - 1)
        runCurrent()
        assertTrue(host.paused.value)
        assertNotNull(host.roomCode.value)
        advanceTimeBy(2)
        runCurrent()
        assertFalse(host.paused.value)
        assertNull(host.roomCode.value)
        assertEquals(PlayerType.AI, host.game.value?.players?.get(1)?.type)
        assertEquals(LogNoteKind.ABANDONED, assertNotNull(host.game.value).notes.last().kind)
        // The host plays on, against the CPU.
        passToJo(host)
    }

    @Test
    fun `Continue remembers a game joined by code - through the guest leaving it - and forgets it once the host ends it`() = runTest(dispatcher) {
        val settings = SettingsRepository(InMemoryPreferences())
        val guest = viewModel(settings = settings)
        val host = ScriptedHost(relay)
        guest.joinOnline(relay.phone("jo"), host.code, "Jo", "Player 1")
        runCurrent()
        assertEquals(host.code, guest.joinedGameCode())
        host.send("jo", NetMessage.Welcome(1, "t1"))
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), id = "a".repeat(32)))))
        runCurrent()
        guest.leaveJoined()
        runCurrent()
        assertEquals(host.code, guest.joinedGameCode())

        val again = viewModel(settings = settings)
        again.joinOnline(relay.phone("jo"), host.code, "Jo", "Player 1")
        runCurrent()
        host.send("jo", NetMessage.Ended)
        runCurrent()
        assertNull(again.joinedGameCode())
    }

    @Test
    fun `a game started here forgets a game joined before it - so Continue brings this one back`() = runTest(dispatcher) {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.setJoinedGameCode("K7QM3X")
        val local = viewModel(settings = settings)
        assertTrue(local.startGame { "Player $it" })
        runCurrent()
        assertNull(local.joinedGameCode())
    }

    @Test
    fun `a guest's board shows who the host says is away - each change noted in its log`() = runTest(dispatcher) {
        val guest = viewModel()
        val host = joinedGuest(guest)
        val three = players + PlayerConfig(3, PlayerType.ONLINE, "Ada")
        val start = StartedGame(GameMode.CLASSIC, three, GameState.new(GameMode.CLASSIC, 3, first = 0), id = "a".repeat(32))
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(start)))
        host.send("jo", NetMessage.Game(2, SavedGameJson.encode(start), away = listOf(2)))
        runCurrent()
        assertEquals(setOf(2), guest.awaySeats.value)
        host.send("jo", NetMessage.Game(3, SavedGameJson.encode(start)))
        runCurrent()
        assertEquals(emptySet(), guest.awaySeats.value)
        assertEquals(listOf(LogNoteKind.LEFT to 2, LogNoteKind.BACK to 2), assertNotNull(guest.game.value).notes.map { it.kind to it.player })
    }

    @Test
    fun `the host's own seat is under its name online - in the lobby and the game - not New Game's`() = runTest(dispatcher) {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.batch { setPlayerName(1, "Ann") }
        settings.setOnlineName("Zed")
        val host = viewModel(settings = settings)
        host.setupForm.setPlayerCount(2)
        host.setupForm.setPlayerType(2, PlayerType.ONLINE)
        host.openLobby(relay.phone("sam")) { "Player $it" }
        runCurrent()
        assertEquals("Zed", host.lobby.value?.get(0)?.name)

        jo = ScriptedGuest(relay, "jo", checkNotNull(host.roomCode.value))
        runCurrent()
        jo.send(NetMessage.Hello(PROTOCOL_VERSION, "Jo", null))
        runCurrent()
        assertTrue(host.startHostedGame { "Player $it" })
        assertEquals(listOf("Zed", "Jo"), host.game.value?.players?.map { it.name })
        assertEquals("Ann", host.setupForm.setup.value.allSlots.first().name)
    }

    @Test
    fun `a host whose name online another of its players has - keeps New Game's first name instead`() = runTest(dispatcher) {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.batch { setPlayerName(1, "Ann") }
        settings.setOnlineName("Bea")
        val host = viewModel(settings = settings)
        host.setupForm.setPlayerCount(3)
        host.setupForm.setPlayerType(2, PlayerType.HUMAN)
        host.setupForm.setPlayerName(2, "Bea")
        host.setupForm.setPlayerType(3, PlayerType.ONLINE)
        host.openLobby(relay.phone("sam")) { "Player $it" }
        runCurrent()
        assertEquals(listOf("Ann", "Bea", null), host.lobby.value?.map { it.name })
    }

    @Test
    fun `the host starts with the guest in its seat - sends it the game - and takes its roll only on its turn`() = runTest(dispatcher) {
        val host = hostWithGuest(samNoSix)
        val game = assertNotNull(host.game.value)
        assertEquals(PlayerType.ONLINE, game.players[1].type)
        assertEquals("Jo", game.players[1].name)
        // Sam, player 1, goes first.
        assertEquals(0, game.state.current)
        assertIs<NetMessage.Game>(hostSent.last().second)

        // Jo's roll is no roll of Sam's.
        jo.send(NetMessage.Roll)
        runCurrent()
        assertEquals(game.state, host.game.value?.state)
        passToJo(host)
        assertTrue(host.game.value!!.currentPlaysElsewhere)

        // Sam's tap is no roll of Jo's.
        host.roll()
        assertEquals(TurnPhase.AwaitingRoll, host.game.value?.state?.phase)
        jo.send(NetMessage.Roll)
        runCurrent()
        assertEquals(1, host.game.value!!.state.lastEvent?.player)
        assertEquals(SavedGameJson.encode(host.game.value!!, withLog = false), (hostSent.last().second as NetMessage.Game).json)
    }

    /** A seed whose first roll, Sam's, isn't a 6: with every pawn in the yard, the turn passes to Jo. */
    private val samNoSix = generateSequence(0) { it + 1 }.first { Random(it).nextInt(1, 7) != 6 }

    /** A seed whose first roll, Sam's, isn't a 6, and whose next, Jo's, is: a pawn to bring out. */
    private val joSixAfterSam = generateSequence(0) { it + 1 }.first { seed ->
        val random = Random(seed)
        random.nextInt(1, 7) != 6 && random.nextInt(1, 7) == 6
    }

    /** Sam, at the host, rolls no 6 (the [samNoSix] seed's roll), and the turn passes to Jo. */
    private fun TestScope.passToJo(host: GameViewModel) {
        host.roll()
        runCurrent()
        val state = assertNotNull(host.game.value).state
        assertEquals(0, state.lastEvent?.player)
        assertEquals(1, state.current)
    }

    @Test
    fun `a guest that leaves a game under way is played by the CPU until its phone is back - under its name in the game - and both are noted in the log`() = runTest(dispatcher) {
        val host = hostWithGuest()
        jo.send(NetMessage.Leave)
        runCurrent()
        assertEquals(PlayerType.ONLINE, host.game.value?.players?.get(1)?.type)
        assertEquals(setOf(1), host.awaySeats.value)
        // Jo was the only guest: the game is paused too.
        assertEquals(listOf(LogNoteKind.LEFT to 1, LogNoteKind.PAUSED to null), assertNotNull(host.game.value).notes.map { it.kind to it.player })
        jo.send(NetMessage.Hello(PROTOCOL_VERSION, "Joanna", null))
        runCurrent()
        assertEquals(emptySet(), host.awaySeats.value)
        // The name it now gives doesn't rename a player mid-game.
        assertEquals("Jo", host.game.value?.players?.get(1)?.name)
        assertEquals("Jo", host.lobby.value?.get(1)?.name)
        assertEquals(listOf(LogNoteKind.LEFT to 1, LogNoteKind.PAUSED to null, LogNoteKind.BACK to 1), assertNotNull(host.game.value).notes.map { it.kind to it.player })
    }

    @Test
    fun `a guest whose phone drops out is played by the CPU until it's back - over a new link - with its token`() = runTest(dispatcher) {
        // A second guest, Ada, keeps the game going while Jo is away.
        val host = hostWithGuest(samNoSix, ada = true)
        passToJo(host)
        relay.drop("jo")
        runCurrent()
        assertEquals(setOf(1), host.awaySeats.value)
        assertFalse(host.paused.value)
        assertEquals(PlayerType.ONLINE, host.game.value?.players?.get(1)?.type)
        // The CPU rolls for Jo, after its usual wait.
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, host.game.value?.state?.lastEvent?.player)

        val token = hostSent.first { it.first == "jo" && it.second is NetMessage.Welcome }.second.let { (it as NetMessage.Welcome).token }
        val back = ScriptedGuest(relay, "jo", checkNotNull(host.roomCode.value))
        runCurrent()
        back.send(NetMessage.Hello(PROTOCOL_VERSION, "Jo", null, token))
        runCurrent()
        assertTrue(host.awaySeats.value.isEmpty())
        assertEquals(SavedGameJson.encode(host.game.value!!, withLog = false), (back.received.last() as NetMessage.Game).json)
    }

    @Test
    fun `the host losing its connection - its guest's turn waits, untimed, and the guest back within the grace plays on, no CPU`() = runTest(dispatcher) {
        val host = hostWithGuest(samNoSix)
        passToJo(host)
        relay.offline("sam")
        runCurrent()
        assertTrue(host.hostOffline.value)
        assertTrue(host.awaySeats.value.isEmpty())
        // Jo can't play meanwhile, and the CPU doesn't play for it.
        advanceTimeBy(NetHosting.GUEST_TURN_MILLIS * 2)
        runCurrent()
        assertEquals(0, host.game.value?.state?.lastEvent?.player)

        relay.online("sam")
        runCurrent()
        assertFalse(host.hostOffline.value)
        val token = hostSent.first { it.first == "jo" && it.second is NetMessage.Welcome }.second.let { (it as NetMessage.Welcome).token }
        val back = ScriptedGuest(relay, "jo", checkNotNull(host.roomCode.value))
        runCurrent()
        back.send(NetMessage.Hello(PROTOCOL_VERSION, "Jo", null, token))
        advanceTimeBy(HOST_RETURN_GRACE_MILLIS + 1)
        runCurrent()
        assertTrue(host.awaySeats.value.isEmpty())
        assertEquals(0, host.game.value?.state?.lastEvent?.player)
        back.send(NetMessage.Roll)
        runCurrent()
        assertEquals(1, host.game.value?.state?.lastEvent?.player)
    }

    @Test
    fun `a guest not back within the grace after its host's connection returns is played by the CPU`() = runTest(dispatcher) {
        val host = hostWithGuest(samNoSix)
        passToJo(host)
        relay.offline("sam")
        runCurrent()
        relay.online("sam")
        advanceTimeBy(HOST_RETURN_GRACE_MILLIS - 1)
        runCurrent()
        assertTrue(host.awaySeats.value.isEmpty())

        advanceTimeBy(2)
        runCurrent()
        assertEquals(setOf(1), host.awaySeats.value)
    }

    @Test
    fun `a guest that lets its turn run out has the rest of it played by the CPU`() = runTest(dispatcher) {
        val host = hostWithGuest(samNoSix)
        passToJo(host)
        advanceTimeBy(NetHosting.GUEST_TURN_MILLIS - 1)
        runCurrent()
        assertEquals(0, host.game.value?.state?.lastEvent?.player)
        // Out of time: the CPU plays the rest of Jo's turn, after its usual wait.
        advanceTimeBy(1_000)
        runCurrent()
        val after = assertNotNull(host.game.value)
        assertEquals(1, after.state.lastEvent?.player)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(0, host.game.value?.state?.current)

        // Sam's turn, at this phone: never timed.
        advanceTimeBy(NetHosting.GUEST_TURN_MILLIS * 2)
        runCurrent()
        assertEquals(0, host.game.value?.state?.current)
    }

    @Test
    fun `a guest that plays once its time is out takes its turn back from the CPU`() = runTest(dispatcher) {
        val host = hostWithGuest(joSixAfterSam)
        passToJo(host)
        advanceTimeBy(NetHosting.GUEST_TURN_MILLIS)
        runCurrent()
        // The CPU is about to roll for Jo, but Jo rolls first: a 6.
        jo.send(NetMessage.Roll)
        runCurrent()
        val rolled = assertNotNull(host.game.value).state
        assertIs<TurnPhase.AwaitingMove>(rolled.phase)
        assertEquals(1, rolled.current)
        // And the move is Jo's to make, in Jo's own time.
        advanceTimeBy(NetHosting.GUEST_TURN_MILLIS - 1)
        runCurrent()
        assertEquals(rolled, host.game.value?.state)
    }

    @Test
    fun `a guest is warned before its turn runs out - and only then`() = runTest(dispatcher) {
        passToJo(hostWithGuest(samNoSix))
        advanceTimeBy(NetHosting.GUEST_TURN_MILLIS - NetHosting.TURN_WARNING_MILLIS - 1)
        runCurrent()
        assertTrue(hostSent.none { it.second == NetMessage.TurnEnding })
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf("jo"), hostSent.filter { it.second == NetMessage.TurnEnding }.map { it.first })
    }

    @Test
    fun `the host's Play Again keeps each guest in its seat - the CPU playing a seat whose guest left - and sends the new game`() = runTest(dispatcher) {
        val host = hostWithGuest()
        val first = assertNotNull(host.game.value)
        relay.sent.clear()
        assertTrue(host.playAgain { "Player $it" })
        runCurrent()
        val again = assertNotNull(host.game.value)
        assertTrue(again.id != first.id)
        assertEquals(PlayerType.ONLINE, again.players[1].type)
        assertEquals("Jo", again.players[1].name)
        assertEquals(SavedGameJson.encode(again, withLog = false), (hostSent.first { it.first == "jo" }.second as NetMessage.Game).json)

        jo.send(NetMessage.Leave)
        runCurrent()
        assertTrue(host.playAgain { "Player $it" })
        runCurrent()
        val third = assertNotNull(host.game.value)
        assertEquals(PlayerType.ONLINE, third.players[1].type)
        assertEquals(setOf(1), host.awaySeats.value)
        assertEquals("Jo", third.players[1].name)
    }

    @Test
    fun `a guest joins by code - shows the host's game at its own seat - sends its roll on its turn - and records only its own seat`() = runTest(dispatcher) {
        val dao = InMemoryGameResultDao()
        val guest = viewModel(GameRecordRepository(dao))
        val host = joinedGuest(guest)
        assertIs<GuestState.Seated>(guest.guestState.value)

        val start = StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 1), first = 1, id = "a".repeat(32))
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(start)))
        runCurrent()
        assertEquals(1, guest.game.value?.guestSeat)
        assertFalse(guest.game.value!!.currentPlaysElsewhere)
        guest.roll()
        runCurrent()
        assertEquals("jo" to NetMessage.Roll, host.received.last())
        // Nothing rolled here: the host rolls.
        assertNull(guest.game.value?.state?.lastEvent)

        // The host's game, finished: Jo's seat recorded here as this phone's own, Sam's not.
        val home = start.state.board.homeProgress
        val finished = start.copy(
            state = start.state.copy(phase = TurnPhase.Finished, finishingOrder = listOf(1, 0), players = start.state.players.map { it.copy(pawns = List(4) { home }) }),
            playMillis = 60_000,
            finishMillis = mapOf(1 to 50_000L, 0 to 60_000L),
        )
        host.send("jo", NetMessage.Game(2, SavedGameJson.encode(finished)))
        runCurrent()
        val rows = dao.allByPlayer()
        assertEquals(listOf("Jo"), rows.map { it.playerName })
        assertTrue(rows.single().isPrimaryPlayer)
    }

    /** How many coroutines [viewModel] has running. */
    private fun running(viewModel: GameViewModel): Int = checkNotNull(viewModel.viewModelScope.coroutineContext[Job]).children.count { it.isActive }

    @Test
    fun `a lobby closed leaves nothing of it running - and one opened again has the new room's code`() = runTest(dispatcher) {
        val host = viewModel()
        host.setupForm.setPlayerCount(2)
        host.setupForm.setPlayerType(2, PlayerType.ONLINE)
        val before = running(host)
        repeat(3) {
            host.openLobby(relay.phone("sam")) { "Player $it" }
            runCurrent()
            host.closeLobby()
            runCurrent()
        }
        assertEquals(before, running(host))
        assertNull(host.roomCode.value)

        host.openLobby(relay.phone("sam")) { "Player $it" }
        runCurrent()
        assertEquals(relay.codes.single(), host.roomCode.value)
    }

    @Test
    fun `a game left leaves nothing of it running - and shows it ended`() = runTest(dispatcher) {
        val guest = viewModel()
        val before = running(guest)
        joinedGuest(guest)
        guest.leaveJoined()
        runCurrent()
        assertEquals(before, running(guest))
        assertEquals(GuestState.Ended, guest.guestState.value)
    }

    @Test
    fun `a code with no game behind it fails as no game - and once cleared, another join can be made`() = runTest(dispatcher) {
        val guest = viewModel()
        guest.join(relay.phone("jo"), "ABCDEF", "Jo", null)
        runCurrent()
        assertEquals(GuestState.Failed(LinkFailure.NO_ROOM), guest.guestState.value)

        guest.clearJoined()
        assertNull(guest.guestState.value)
        val host = ScriptedHost(relay)
        guest.join(relay.phone("jo"), host.code, "Jo", null)
        runCurrent()
        assertEquals("jo" to NetMessage.Hello(PROTOCOL_VERSION, "Jo", null), host.received.single())
    }

    @Test
    fun `a phone off the internet fails to join as offline`() = runTest(dispatcher) {
        val guest = viewModel()
        val host = ScriptedHost(relay)
        relay.offline("jo")
        guest.join(relay.phone("jo"), host.code, "Jo", null)
        runCurrent()
        assertEquals(GuestState.Failed(LinkFailure.OFFLINE), guest.guestState.value)
    }

    @Test
    fun `a guest that loses the host in a game joins its room again - gets its seat back - and plays on - or gives up in time`() = runTest(dispatcher) {
        val guest = viewModel()
        val host = joinedGuest(guest)
        val start = StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), first = 0, id = "a".repeat(32))
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(start)))
        runCurrent()

        relay.offline("jo")
        runCurrent()
        assertIs<GuestState.Reconnecting>(guest.guestState.value)
        // The board stays up meanwhile.
        assertEquals(1, guest.game.value?.guestSeat)
        // Still offline: each try fails, and the next waits its turn.
        advanceTimeBy(NetJoining.REJOIN_RETRY_MILLIS * 3)
        runCurrent()
        assertIs<GuestState.Reconnecting>(guest.guestState.value)
        assertEquals(1, host.received.count { it.second is NetMessage.Hello })

        // Back online: the next try joins the room by its code, and asks for the seat back with its token.
        relay.online("jo")
        advanceTimeBy(NetJoining.REJOIN_RETRY_MILLIS)
        runCurrent()
        assertEquals("jo" to NetMessage.Hello(PROTOCOL_VERSION, "Jo", null, token = "t1"), host.received.last())
        host.send("jo", NetMessage.Welcome(1, "t1"))
        host.send("jo", NetMessage.Game(2, SavedGameJson.encode(start.copy(state = start.state.copy(current = 1)))))
        runCurrent()
        assertIs<GuestState.Playing>(guest.guestState.value)
        guest.roll()
        runCurrent()
        assertEquals("jo" to NetMessage.Roll, host.received.last())

        // Lost again, and the room not joined in time.
        relay.offline("jo")
        runCurrent()
        assertIs<GuestState.Reconnecting>(guest.guestState.value)
        advanceTimeBy(NetJoining.RECONNECT_MILLIS + 1)
        runCurrent()
        assertEquals(GuestState.Lost, guest.guestState.value)
        // And it stops trying.
        relay.online("jo")
        advanceTimeBy(NetJoining.REJOIN_RETRY_MILLIS * 2)
        runCurrent()
        assertEquals(GuestState.Lost, guest.guestState.value)
        assertEquals(1, host.received.count { (it.second as? NetMessage.Hello)?.token != null })
    }

    @Test
    fun `a guest whose host's room has gone stops waiting at once - one whose host is away waits for it`() = runTest(dispatcher) {
        val start = StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), first = 0, id = "a".repeat(32))
        val away = viewModel()
        val awayHost = joinedGuest(away)
        awayHost.send("jo", NetMessage.Game(1, SavedGameJson.encode(start)))
        runCurrent()
        relay.offline("host")
        advanceTimeBy(NetJoining.REJOIN_RETRY_MILLIS * 5)
        runCurrent()
        assertIs<GuestState.Reconnecting>(away.guestState.value)
        relay.online("host")
        advanceTimeBy(NetJoining.REJOIN_RETRY_MILLIS)
        runCurrent()
        assertEquals("jo" to NetMessage.Hello(PROTOCOL_VERSION, "Jo", null, token = "t1"), awayHost.received.last())

        // The room closed: the next try finds it gone, and stops, long before the time to give up.
        awayHost.close()
        advanceTimeBy(NetJoining.REJOIN_RETRY_MILLIS)
        runCurrent()
        assertEquals(GuestState.Lost, away.guestState.value)
    }

    @Test
    fun `a guest the relay won't let back in stops waiting at once`() = runTest(dispatcher) {
        val start = StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), first = 0, id = "a".repeat(32))
        val guest = viewModel()
        val host = joinedGuest(guest)
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(start)))
        runCurrent()
        relay.offline("host")
        advanceTimeBy(NetJoining.REJOIN_RETRY_MILLIS)
        runCurrent()
        assertIs<GuestState.Reconnecting>(guest.guestState.value)

        relay.unverified("jo")
        relay.online("host")
        advanceTimeBy(NetJoining.REJOIN_RETRY_MILLIS)
        runCurrent()
        assertEquals(GuestState.Lost, guest.guestState.value)
    }

    @Test
    fun `a guest whose host won't have it back gives up`() = runTest(dispatcher) {
        val guest = viewModel()
        val host = joinedGuest(guest)
        val start = StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), first = 0, id = "a".repeat(32))
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(start)))
        runCurrent()
        relay.drop("jo")
        runCurrent()
        assertEquals("jo" to NetMessage.Hello(PROTOCOL_VERSION, "Jo", null, token = "t1"), host.received.last())
        host.send("jo", NetMessage.Refused(RefusedReason.STARTED))
        runCurrent()
        assertEquals(GuestState.Lost, guest.guestState.value)
    }

    @Test
    fun `a guest can't play again itself - and shows the host's next game afresh`() = runTest(dispatcher) {
        val guest = viewModel()
        val host = joinedGuest(guest)
        val start = StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), first = 0, id = "a".repeat(32))
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(start)))
        runCurrent()
        host.send("jo", NetMessage.Game(2, SavedGameJson.encode(start.copy(state = start.state.copy(current = 1)))))
        runCurrent()
        assertEquals(1, guest.game.value?.steps)

        assertFalse(guest.playAgain { "Player $it" })
        assertEquals("a".repeat(32), guest.game.value?.id)

        val next = start.copy(id = "b".repeat(32), startedAtEpochMillis = 2_000L)
        host.send("jo", NetMessage.Game(3, SavedGameJson.encode(next)))
        runCurrent()
        assertEquals("b".repeat(32), guest.game.value?.id)
        assertEquals(0, guest.game.value?.steps)
        assertEquals(1, guest.game.value?.guestSeat)
    }
}
