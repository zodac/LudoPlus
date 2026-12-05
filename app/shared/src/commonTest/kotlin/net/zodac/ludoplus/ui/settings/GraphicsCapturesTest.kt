package net.zodac.ludoplus.ui.settings

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import net.zodac.ludoplus.TestScreen
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.settings.AnimationLevel
import net.zodac.ludoplus.data.settings.CaptureAnimation
import net.zodac.ludoplus.data.settings.FrameRate
import net.zodac.ludoplus.data.settings.MotionGroup
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/** The Graphics page's Captures row, first in the Gameplay card: Bounce (the default) or Rewind. */
class GraphicsCapturesTest : UiTest() {

    private fun showPage(repository: SettingsRepository) {
        val viewModel = GraphicsViewModel(repository)
        compose.setContent { LudoPlusTheme { GraphicsScreen(viewModel = viewModel, onBack = {}) } }
        compose.onNodeWithText("Gameplay").performScrollTo().performClick()
    }

    @Test
    fun `Captures is Bounce until Rewind is picked - which is saved - and the Animations level keeps its pick`() = uiTest(TestScreen(360, 800)) {
        val repository = SettingsRepository(InMemoryPreferences())
        showPage(repository)
        compose.onNodeWithText("Captures").performScrollTo().assertExists()
        val bounce = compose.onNode(hasText("Bounce") and isSelectable())
        val rewind = compose.onNode(hasText("Rewind") and isSelectable())
        bounce.assertIsSelected()
        rewind.assertIsNotSelected().assertIsEnabled()

        rewind.performScrollTo().performClick()
        compose.waitForIdle()
        rewind.assertIsSelected()
        bounce.assertIsNotSelected()
        assertEquals(CaptureAnimation.REWIND, repository.captureAnimation.first())
        // Not one of the motion settings: the level's still picked.
        compose.onNode(hasText("High") and isSelectable()).assertIsSelected()
    }

    @Test
    fun `Captures is greyed while Pawn moves is Off - nothing goes back then - still showing its pick`() = uiTest(TestScreen(360, 800)) {
        val repository = SettingsRepository(InMemoryPreferences())
        repository.setCaptureAnimation(CaptureAnimation.REWIND)
        repository.setMotionSettings(AnimationLevel.default.motion.with(MotionGroup.PAWN_MOVE, FrameRate.OFF))
        showPage(repository)
        compose.onNodeWithText("Captures").performScrollTo().assertExists()
        compose.onNode(hasText("Rewind") and isSelectable()).assertIsSelected().assertIsNotEnabled()
        compose.onNode(hasText("Bounce") and isSelectable()).assertIsNotEnabled()
    }
}
