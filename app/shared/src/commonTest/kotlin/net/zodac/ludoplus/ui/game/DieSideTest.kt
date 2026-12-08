package net.zodac.ludoplus.ui.game

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertTrue
import net.zodac.ludoplus.Showcase
import net.zodac.ludoplus.TestScreen
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.data.settings.DieSide
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.platform.LocalPlatformServices
import net.zodac.ludoplus.ui.common.SilentPlatformServices
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/** The "Die side" setting: the die on the screen's left or right of the line saying what to do, in portrait and landscape. */
class DieSideTest : UiTest() {

    private val players = listOf(PlayerConfig(1, PlayerType.HUMAN, "Alex"), PlayerConfig(2, PlayerType.HUMAN, "Sam"))
    private val showcase = Showcase { compose }

    /** The die's bounds and the prompt's, with the die on [side]. */
    private fun show(side: DieSide, direction: LayoutDirection = LayoutDirection.Ltr): Pair<DpRect, DpRect> {
        showcase.show {
            CompositionLocalProvider(
                LocalPlatformServices provides SilentPlatformServices,
                LocalDieSide provides side,
                LocalLayoutDirection provides direction,
            ) {
                LudoPlusTheme {
                    GameContent(
                        StartedGame(GameMode.CLASSIC, players, GameState.new(GameMode.CLASSIC, 2, first = 0), first = 0, playMillis = 0),
                        onRoll = {}, onMove = {}, onBack = {}, onResults = {},
                    )
                }
            }
        }
        val die = compose.onNode(hasContentDescription("Die", substring = true)).getBoundsInRoot()
        val prompt = compose.onNodeWithText("Alex, tap the die to roll.").getBoundsInRoot()
        return die to prompt
    }

    private fun assertDieLeft(bounds: Pair<DpRect, DpRect>) {
        val (die, prompt) = bounds
        assertTrue(die.right <= prompt.left, "The die ($die) is left of the prompt ($prompt)")
    }

    private fun assertDieRight(bounds: Pair<DpRect, DpRect>) {
        val (die, prompt) = bounds
        assertTrue(die.left >= prompt.right, "The die ($die) is right of the prompt ($prompt)")
    }

    @Test
    fun `in portrait the die is on the left by default and on the right when picked`() = uiTest(TestScreen(360, 800)) {
        assertDieLeft(show(DieSide.LEFT))
        assertDieRight(show(DieSide.RIGHT))
    }

    @Test
    fun `in landscape the die is on the left by default and on the right when picked`() = uiTest(TestScreen(891, 411)) {
        assertDieLeft(show(DieSide.LEFT))
        assertDieRight(show(DieSide.RIGHT))
    }

    @Test
    fun `in a right-to-left language the sides are still the screen's`() = uiTest(TestScreen(360, 800)) {
        assertDieLeft(show(DieSide.LEFT, LayoutDirection.Rtl))
        assertDieRight(show(DieSide.RIGHT, LayoutDirection.Rtl))
    }
}
