package net.zodac.ludoplus.ui.netplay

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.VerbatimTtsAnnotation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.gameViewModel
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.model.takeNameWidth
import net.zodac.ludoplus.netplay.Hosting
import net.zodac.ludoplus.netplay.InMemoryRelay
import net.zodac.ludoplus.netplay.Joining
import net.zodac.ludoplus.netplay.LinkEvent
import net.zodac.ludoplus.netplay.LinkFailure
import net.zodac.ludoplus.netplay.LocalNetplay
import net.zodac.ludoplus.netplay.NetMessage
import net.zodac.ludoplus.netplay.Netplay
import net.zodac.ludoplus.netplay.ScriptedHost
import net.zodac.ludoplus.platform.LocalPlatformServices
import net.zodac.ludoplus.platform.PlatformServices
import net.zodac.ludoplus.ui.common.SilentPlatformServices
import net.zodac.ludoplus.ui.game.GameSetupForm
import net.zodac.ludoplus.ui.game.GameViewModel
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/** The lobby's code, Share Code, and a room that can't be opened; the join page's failures, and trying again. */
class NetplayScreensTest : UiTest() {

    /** The platform, noting what it was asked to share. */
    private class SharingPlatform : PlatformServices by SilentPlatformServices {
        val shared = mutableListOf<Pair<String, String>>()

        override fun shareText(text: String, title: String) {
            shared += text to title
        }
    }

    /** A relay whose rooms never open, for [failure]: counting each try. */
    private class FailingNetplay(private val failure: LinkFailure) : Netplay {
        var hosted = 0
        override val available = true

        override fun host(name: String, code: String?, events: (LinkEvent) -> Unit): Hosting {
            hosted++
            return object : Hosting {
                override val code: StateFlow<String?> = MutableStateFlow(null)
                override val failure: StateFlow<LinkFailure?> = MutableStateFlow(this@FailingNetplay.failure)
                override val connected: StateFlow<Boolean> = MutableStateFlow(true)

                override fun send(endpoint: String, bytes: ByteArray) = Unit

                override fun close() = Unit

                override fun leave() = Unit
            }
        }

        override fun join(code: String, name: String, events: (LinkEvent) -> Unit): Joining = error("Not joining")
    }

    private fun hostViewModel(): GameViewModel = gameViewModel().apply {
        setupForm.setPlayerCount(2)
        setupForm.setPlayerType(2, PlayerType.ONLINE)
    }

    private fun showLobby(netplay: Netplay, platform: PlatformServices = SilentPlatformServices, viewModel: GameViewModel = hostViewModel()) {
        compose.setContent {
            CompositionLocalProvider(LocalNetplay provides netplay, LocalPlatformServices provides platform) {
                LudoPlusTheme { HostLobbyScreen(viewModel, onStart = {}, onBack = {}) }
            }
        }
    }

    private fun showJoin(netplay: Netplay, viewModel: GameViewModel = gameViewModel()) {
        compose.setContent {
            CompositionLocalProvider(LocalNetplay provides netplay, LocalPlatformServices provides SilentPlatformServices) {
                LudoPlusTheme { JoinScreen(viewModel, onPlaying = {}, onBack = {}) }
            }
        }
    }

    private val codeField = hasSetTextAction() and hasText("Game code")
    private val nameField = hasSetTextAction() and hasText("Your online display name")

    private fun awaitText(text: String) = compose.waitUntil(timeoutMillis = 5_000) {
        compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `the lobby shows its code large - one stop for TalkBack, its characters spoken one by one - and shares it`() = uiTest {
        val relay = InMemoryRelay()
        val platform = SharingPlatform()
        showLobby(relay.phone("sam"), platform)
        compose.waitUntil(timeoutMillis = 5_000) { relay.codes.isNotEmpty() }
        val code = relay.codes.single()
        awaitText(code)

        awaitText("Share the following code with other players so they can join the game.")
        compose.onNodeWithText("Online").assertExists()
        assertTrue(compose.onAllNodes(hasText("Game code")).fetchSemanticsNodes().isEmpty())
        val node = compose.onNodeWithText(code).fetchSemanticsNode()
        val texts = node.config.getOrNull(SemanticsProperties.Text).orEmpty()
        assertEquals(listOf(code), texts.map { it.text })
        assertEquals(listOf(VerbatimTtsAnnotation(code)), texts[0].getTtsAnnotations(0, code.length).map { it.item })

        compose.onNode(hasText("Share Code") and hasClickAction()).performClick()
        assertEquals(
            listOf("Join my game of LudoPlus! Open New Game, choose Join with a code, and enter $code." to "Share the game code"),
            platform.shared,
        )
    }

    @Test
    fun `a room that can't be opened for want of the relay says it's busy - and Try Again opens another`() = uiTest {
        roomFails(LinkFailure.BUSY, "Online play is busy just now. Try again in a few minutes.")
    }

    @Test
    fun `a room that can't be opened for want of the internet says so - and Try Again opens another`() = uiTest {
        roomFails(LinkFailure.OFFLINE, "This phone isn't online. Connect to the internet, then try again.")
    }

    @Test
    fun `a room this phone isn't let in to open says Google Play couldn't check it - and Try Again opens another`() = uiTest {
        roomFails(
            LinkFailure.UNVERIFIED,
            "Google Play couldn't check this phone, so it can't play online. Install the app from Google Play, update Google Play, then try again.",
        )
    }

    private fun roomFails(failure: LinkFailure, message: String) {
        val netplay = FailingNetplay(failure)
        showLobby(netplay)
        awaitText(message)
        assertEquals(0, compose.onAllNodes(hasText("Share Code")).fetchSemanticsNodes().size)

        compose.onNode(hasText("Try Again") and hasClickAction()).performClick()
        compose.waitUntil(timeoutMillis = 5_000) { netplay.hosted == 2 }
    }

    @Test
    fun `a code with no game behind it - a host away - and no internet, each said - and the code stays, to join again`() = uiTest {
        val relay = InMemoryRelay()
        showJoin(relay.phone("jo"))
        awaitText("Please enter the code for the game you wish to join.")
        compose.onNode(codeField).performTextInput("abc-234")
        compose.onNode(hasText("Join") and hasClickAction()).performClick()

        awaitText("There is no existing game code, please confirm it with the host.")
        compose.onNode(codeField).assert(hasText("ABC234"))
        compose.onNode(hasText("Join") and hasClickAction()).assertIsEnabled()

        val host = ScriptedHost(relay, id = "sam")
        relay.offline("sam")
        compose.onNode(codeField).performTextReplacement(host.code)
        compose.onNode(hasText("Join") and hasClickAction()).performClick()
        awaitText("That game's host has lost its connection. Try again in a moment.")

        relay.offline("jo")
        compose.onNode(hasText("Join") and hasClickAction()).performClick()
        awaitText("This phone isn't online. Connect to the internet, then try again.")
        assertTrue(compose.onAllNodes(hasText("There is no existing game code", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `a phone the relay won't let in - joining says Google Play couldn't check it, and the code stays`() = uiTest {
        val relay = InMemoryRelay()
        val host = ScriptedHost(relay, id = "sam")
        relay.unverified("jo")
        showJoin(relay.phone("jo"))
        compose.onNode(codeField).performTextInput(host.code)
        compose.onNode(hasText("Join") and hasClickAction()).performClick()

        awaitText("Google Play couldn't check this phone, so it can't play online. Install the app from Google Play, update Google Play, then try again.")
        compose.onNode(codeField).assert(hasText(host.code))
        compose.onNode(hasText("Join") and hasClickAction()).assertIsEnabled()
    }

    @Test
    fun `the join page offers New Game's first name until a game is joined - then the name joined under, kept apart from it`() = uiTest {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.batch { setPlayerName(1, "Ann") }
        val relay = InMemoryRelay()
        val host = ScriptedHost(relay, id = "sam")
        showJoin(relay.phone("jo"), gameViewModel(settings))
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodes(nameField and hasText("Ann")).fetchSemanticsNodes().isNotEmpty() }

        compose.onNode(nameField).performTextReplacement(" Zed ")
        compose.onNode(codeField).performTextInput(host.code)
        compose.onNode(hasText("Join") and hasClickAction()).performClick()

        compose.waitForIdle()
        assertEquals("Zed", (relay.sent.single().message as NetMessage.Hello).name)
        assertEquals("Zed", settings.snapshot().onlineName)
        assertEquals("Ann", settings.snapshot().playerNameFor(1))
        assertEquals("Zed", gameViewModel(settings).also { it.setupForm.setupRestored.first { restored -> restored } }.onlineName())
    }

    @Test
    fun `a blank online name joins as Player 1 - and stays blank for next time, not New Game's name`() = uiTest {
        val settings = SettingsRepository(InMemoryPreferences())
        settings.batch { setPlayerName(1, "Ann") }
        val relay = InMemoryRelay()
        val host = ScriptedHost(relay, id = "sam")
        showJoin(relay.phone("jo"), gameViewModel(settings))
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodes(nameField and hasText("Ann")).fetchSemanticsNodes().isNotEmpty() }

        compose.onNode(nameField).performTextReplacement("")
        compose.onNode(nameField).assert(hasText("Player 1"))
        compose.onNode(codeField).performTextInput(host.code)
        compose.onNode(hasText("Join") and hasClickAction()).performClick()

        compose.waitForIdle()
        assertEquals("Player 1", (relay.sent.single().message as NetMessage.Hello).name)
        assertEquals("", settings.snapshot().onlineName)
        assertEquals("", gameViewModel(settings).also { it.setupForm.setupRestored.first { restored -> restored } }.onlineName())
    }

    @Test
    fun `an online name is held to a name's characters and a full table's width`() = uiTest {
        showJoin(InMemoryRelay().phone("jo"))
        compose.waitUntil(timeoutMillis = 5_000) { compose.onNode(nameField).fetchSemanticsNode().config.contains(SemanticsProperties.Disabled).not() }
        compose.onNode(nameField).performTextReplacement("Bartholomew")
        compose.onNode(nameField).assert(hasText("Bartholomew".takeNameWidth(GameSetupForm.NAME_CAP)))
        assertTrue("Bartholomew".takeNameWidth(GameSetupForm.NAME_CAP).length < "Bartholomew".length)
    }
}
