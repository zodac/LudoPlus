package net.zodac.ludoplus.ui.game

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlin.test.Test
import net.zodac.ludoplus.Showcase
import net.zodac.ludoplus.TestScreen
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.game.InProgressGameRepository
import net.zodac.ludoplus.data.game.SavedGameJson
import net.zodac.ludoplus.data.records.GameRecordRepository
import net.zodac.ludoplus.data.records.InMemoryGameResultDao
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.game.TurnPhase
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.netplay.InMemoryRelay
import net.zodac.ludoplus.netplay.NetMessage
import net.zodac.ludoplus.netplay.PROTOCOL_VERSION
import net.zodac.ludoplus.netplay.ScriptedGuest
import net.zodac.ludoplus.netplay.ScriptedHost
import net.zodac.ludoplus.platform.LocalPlatformServices
import net.zodac.ludoplus.ui.common.SilentPlatformServices
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/** The board's note of an online game's link, on a guest's phone and on the host's, as it's shown and spoken. */
class NetplayNoticeTest : UiTest() {

    private val showcase = Showcase { compose }

    private fun viewModel() = GameViewModel(SettingsRepository(InMemoryPreferences()), InProgressGameRepository(InMemoryPreferences()), GameRecordRepository(InMemoryGameResultDao()))

    private fun show(viewModel: GameViewModel) = showcase.show {
        CompositionLocalProvider(LocalPlatformServices provides SilentPlatformServices) {
            LudoPlusTheme { GameScreen(viewModel, onBackToMenu = {}) }
        }
    }

    private val relay = InMemoryRelay()

    @Test
    fun `a guest that loses the host hears it reconnecting - then that the host ended the game`() = uiTest(TestScreen(411, 891)) {
        val host = ScriptedHost(relay)
        val guest = guest(host)
        val game = StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), first = 0, id = "a".repeat(32))
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(game)))
        compose.waitForIdle()
        show(guest)
        compose.onNodeWithText("Reconnecting", substring = true).assertDoesNotExist()

        // Its link drops, and it joins the room again at once.
        relay.drop("jo")
        compose.waitForIdle()
        compose.onNodeWithText("Reconnecting to the host...").assertExists()

        // The host has ended it.
        host.send("jo", NetMessage.Ended)
        compose.waitForIdle()
        compose.onNodeWithText("The host ended the game.").assertExists()
    }

    @Test
    fun `a guest whose host leaves hears it's waited for`() = uiTest(TestScreen(411, 891)) {
        val host = ScriptedHost(relay)
        val guest = guest(host)
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), id = "a".repeat(32)))))
        compose.waitForIdle()
        show(guest)

        host.leave()
        compose.waitForIdle()
        compose.onNodeWithText("The host has left. Waiting up to 5 minutes for them to come back...").assertExists()
        compose.onNodeWithText("Keep Playing Offline").assertDoesNotExist()
    }

    @Test
    fun `a guest whose host is gone for good can keep playing offline - the game no longer online`() = uiTest(TestScreen(411, 891)) {
        val host = ScriptedHost(relay)
        val guest = guest(host)
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), id = "a".repeat(32)))))
        compose.waitForIdle()
        show(guest)
        compose.onNodeWithText("Keep Playing Offline").assertDoesNotExist()

        host.send("jo", NetMessage.Ended)
        compose.waitForIdle()
        compose.onNodeWithText("The host ended the game.").assertExists()
        compose.onNodeWithText("Keep Playing Offline").assertHasClickAction().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("The host ended the game.").assertDoesNotExist()
        compose.onNodeWithText("Keep Playing Offline").assertDoesNotExist()
        compose.onNodeWithText("Online Classic").assertDoesNotExist()
        compose.onNodeWithText("The game is no longer online: the CPU plays for the players on other phones.").assertExists()
    }

    @Test
    fun `the host hears which guest dropped out - and that the CPU plays for them - until they're back`() = uiTest(TestScreen(411, 891)) {
        val host = viewModel()
        compose.waitForIdle()
        host.setupForm.setPlayerCount(3)
        host.setupForm.setPlayerType(2, PlayerType.ONLINE)
        host.setupForm.setPlayerType(3, PlayerType.ONLINE)
        host.openLobby(relay.phone("sam")) { "Player $it" }
        val code = checkNotNull(host.roomCode.value)
        val jo = ScriptedGuest(relay, "jo", code)
        val ada = ScriptedGuest(relay, "ada", code)
        compose.waitForIdle()
        jo.send(NetMessage.Hello(PROTOCOL_VERSION, "Jo", null))
        ada.send(NetMessage.Hello(PROTOCOL_VERSION, "Ada", null))
        compose.waitForIdle()
        check(host.startHostedGame { "Player $it" })
        show(host)

        relay.drop("jo")
        compose.waitForIdle()
        compose.onNodeWithText("Jo dropped out: the CPU plays for now").assertExists()

        val token = (jo.received.first { it is NetMessage.Welcome } as NetMessage.Welcome).token
        val back = ScriptedGuest(relay, "jo", code)
        compose.waitForIdle()
        back.send(NetMessage.Hello(PROTOCOL_VERSION, "Jo", null, token))
        compose.waitForIdle()
        compose.onNodeWithText("dropped out", substring = true).assertDoesNotExist()
    }

    @Test
    fun `the host left alone hears the game is paused - and when it stops being online`() = uiTest(TestScreen(411, 891)) {
        val host = viewModel()
        compose.waitForIdle()
        host.setupForm.setPlayerCount(2)
        host.setupForm.setPlayerType(2, PlayerType.ONLINE)
        host.openLobby(relay.phone("sam")) { "Player $it" }
        val jo = ScriptedGuest(relay, "jo", checkNotNull(host.roomCode.value))
        compose.waitForIdle()
        jo.send(NetMessage.Hello(PROTOCOL_VERSION, "Jo", null))
        compose.waitForIdle()
        check(host.startHostedGame { "Player $it" })
        show(host)

        jo.send(NetMessage.Leave)
        compose.waitForIdle()
        compose.onNodeWithText("Everyone else has left, so the game is paused. If nobody comes back within 5 minutes, it stops being online.").assertExists()
        compose.onNodeWithContentDescription("Everyone else has left: the game is paused until someone comes back.").assertExists()
    }

    @Test
    fun `the host that loses its connection hears the others are waiting for it - until it's back`() = uiTest(TestScreen(411, 891)) {
        val host = viewModel()
        compose.waitForIdle()
        host.setupForm.setPlayerCount(2)
        host.setupForm.setPlayerType(2, PlayerType.ONLINE)
        host.openLobby(relay.phone("sam")) { "Player $it" }
        val jo = ScriptedGuest(relay, "jo", checkNotNull(host.roomCode.value))
        compose.waitForIdle()
        jo.send(NetMessage.Hello(PROTOCOL_VERSION, "Jo", null))
        compose.waitForIdle()
        check(host.startHostedGame { "Player $it" })
        show(host)

        relay.offline("sam")
        compose.waitForIdle()
        compose.onNodeWithText("You've lost your connection: the others are waiting for you to come back.").assertExists()
        compose.onNodeWithText("dropped out", substring = true).assertDoesNotExist()

        relay.online("sam")
        compose.waitForIdle()
        compose.onNodeWithText("lost your connection", substring = true).assertDoesNotExist()
    }

    /** A guest's phone, Jo's, joined to [host]'s room by its code, and seated at seat 2. */
    private fun guest(host: ScriptedHost): GameViewModel {
        val guest = viewModel()
        guest.join(relay.phone("jo"), host.code, "Jo", null)
        compose.waitForIdle()
        host.send("jo", NetMessage.Welcome(1, "t1"))
        return guest
    }

    private val players = listOf(PlayerConfig(1, PlayerType.HUMAN, "Sam"), PlayerConfig(2, PlayerType.ONLINE, "Jo"))

    @Test
    fun `a guest hears that its turn is nearly up - until it's played`() = uiTest(TestScreen(411, 891)) {
        val host = ScriptedHost(relay)
        val guest = guest(host)
        val game = StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 1), first = 1, id = "a".repeat(32))
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(game)))
        compose.waitForIdle()
        show(guest)
        compose.onNodeWithText("nearly up", substring = true).assertDoesNotExist()

        host.send("jo", NetMessage.TurnEnding)
        compose.waitForIdle()
        compose.onNodeWithText("Your turn is nearly up: play now, or the CPU will.").assertExists()

        host.send("jo", NetMessage.Game(2, SavedGameJson.encode(game.copy(state = LudoEngine.applyRoll(game.state, 3)))))
        compose.waitForIdle()
        compose.onNodeWithText("nearly up", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a guest's Game Over has no Play Again - it says the host's starts the next game - which then shows`() = uiTest(TestScreen(411, 891)) {
        val host = ScriptedHost(relay)
        val guest = guest(host)
        val start = StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), first = 0, id = "a".repeat(32))
        val home = start.state.board.homeProgress
        val finished = start.copy(
            state = start.state.copy(phase = TurnPhase.Finished, finishingOrder = listOf(1, 0), players = start.state.players.map { it.copy(pawns = List(4) { home }) }),
            finishMillis = mapOf(1 to 0L, 0 to 0L),
        )
        host.send("jo", NetMessage.Game(1, SavedGameJson.encode(finished)))
        compose.waitForIdle()
        show(guest)
        compose.onNodeWithText("If the host plays again, the new game starts here.").assertExists()
        compose.onNodeWithText("Play Again").assertDoesNotExist()
        compose.onNodeWithText("Main Menu").assertExists()

        host.send("jo", NetMessage.Game(2, SavedGameJson.encode(start.copy(id = "b".repeat(32), startedAtEpochMillis = 2_000L))))
        compose.waitForIdle()
        compose.onNodeWithText("If the host plays again", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Main Menu").assertDoesNotExist()
    }
}
