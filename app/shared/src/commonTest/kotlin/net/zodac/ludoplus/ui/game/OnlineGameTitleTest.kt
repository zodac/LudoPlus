package net.zodac.ludoplus.ui.game

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.VerbatimTtsAnnotation
import androidx.compose.ui.text.style.TextDecoration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import net.zodac.ludoplus.Showcase
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LogNote
import net.zodac.ludoplus.game.LogNoteKind
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.platform.LocalPlatformServices
import net.zodac.ludoplus.ui.common.SilentPlatformServices
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/**
 * An online game's title ("Online Classic") and its join code: in a tooltip on the title, and in the log's last heading. And
 * a player whose phone has left: their card struck through with the CPU's icon, and the log's notes of their going and coming back.
 */
class OnlineGameTitleTest : UiTest() {

    private val showcase = Showcase { compose }

    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun showGame(
        second: PlayerType,
        gameCode: String?,
        guestSeat: Int? = null,
        away: Set<Int> = emptySet(),
        notes: List<LogNote> = emptyList(),
    ) = showcase.show {
        val players = listOf(PlayerConfig(1, PlayerType.HUMAN, "Alex"), PlayerConfig(2, second, "Sam"))
        val game = StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), first = 0, guestSeat = guestSeat, notes = notes)
        CompositionLocalProvider(LocalPlatformServices provides SilentPlatformServices) {
            LudoPlusTheme { GameContent(game, onRoll = {}, onMove = {}, onBack = {}, onResults = {}, gameCode = gameCode, awaySeats = away) }
        }
    }

    @Test
    fun `a player whose phone has left has their name struck through - and TalkBack hears that the CPU plays for them`() = uiTest {
        showGame(PlayerType.ONLINE, gameCode = "K7QM3X", away = setOf(1))
        val name = compose.onNode(hasText("Sam"), useUnmergedTree = true).fetchSemanticsNode()
        val layout = mutableListOf<TextLayoutResult>()
        assertTrue(name.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layout) == true)
        assertEquals(TextDecoration.LineThrough, layout.single().layoutInput.style.textDecoration)
        compose.onNode(
            SemanticsMatcher("says the CPU plays for them") { "left the game, the CPU is playing for them" in it.config.getOrNull(SemanticsProperties.StateDescription).orEmpty() },
        ).assertExists()
        // Alex, still here, isn't.
        val alex = compose.onNode(hasText("Alex"), useUnmergedTree = true).fetchSemanticsNode()
        layout.clear()
        assertTrue(alex.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layout) == true)
        assertEquals(null, layout.single().layoutInput.style.textDecoration)
    }

    @Test
    fun `the log notes a player leaving and coming back among the moves`() = uiTest {
        showGame(
            PlayerType.ONLINE,
            gameCode = "K7QM3X",
            notes = listOf(LogNote(LogNoteKind.LEFT, 1, atEpochMillis = 1_000, after = 0), LogNote(LogNoteKind.BACK, 1, atEpochMillis = 2_000, after = 0)),
        )
        val left = compose.onNodeWithContentDescription("Sam left the game: the CPU plays for them until they're back.")
        val back = compose.onNodeWithContentDescription("Sam is back in the game.")
        // The newest first.
        assertTrue(back.getBoundsInRoot().top < left.getBoundsInRoot().top)
    }

    @Test
    fun `a local game keeps its mode's name and a plain Start`() = uiTest {
        showGame(PlayerType.AI, gameCode = null)
        compose.onNode(hasText("Classic") and heading).assertExists()
        compose.onNode(hasText("Start") and heading).assertExists()
        compose.onNode(hasText("Online Classic", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `an online game is titled Online - and its code is in the log's Start - heard character by character`() = uiTest {
        showGame(PlayerType.ONLINE, gameCode = "K7QM3X")
        compose.onNode(hasText("Online Classic, Game code: K7QM3X") and heading).assertExists()
        val start = compose.onNode(hasText("Start (game code K7QM3X)") and heading).fetchSemanticsNode()
        val text = start.config[SemanticsProperties.Text].single()
        assertEquals(listOf("K7QM3X"), text.getTtsAnnotations(0, text.length).map { (it.item as VerbatimTtsAnnotation).verbatim })
    }

    @Test
    fun `tapping the title shows the code - and TalkBack hears the title then the code - with the tap named`() = uiTest {
        showGame(PlayerType.ONLINE, gameCode = "K7QM3X")
        val title = compose.onNode(hasText("Online Classic, Game code: K7QM3X") and heading)
        val node = title.fetchSemanticsNode()
        assertEquals("Show the game code", node.config.getOrNull(SemanticsActions.OnClick)?.label)
        val spoken = node.config[SemanticsProperties.Text].single()
        assertEquals(listOf("K7QM3X"), spoken.getTtsAnnotations(0, spoken.length).map { (it.item as VerbatimTtsAnnotation).verbatim })
        compose.onNode(hasText("Game code: K7QM3X") and heading.not()).assertDoesNotExist()
        title.performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Game code: K7QM3X") and heading.not()).assertExists()
    }

    @Test
    fun `a guest's game is online too - and with no code yet - it's still titled Online with a plain Start`() = uiTest {
        showGame(PlayerType.HUMAN, gameCode = null, guestSeat = 1)
        compose.onNode(hasText("Online Classic") and heading).assertExists()
        compose.onNode(hasText("Start") and heading).assertExists()
    }
}
