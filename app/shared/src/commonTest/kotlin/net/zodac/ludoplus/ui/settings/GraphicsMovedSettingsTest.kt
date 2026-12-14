package net.zodac.ludoplus.ui.settings

import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import net.zodac.ludoplus.TestScreen
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.settings.DieSide
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/**
 * The Advanced page's Move log and Die side, first in its top card (above the Orientation and Animations), and its Stop at first winner, last in the
 * Advanced settings' Gameplay card.
 */
class GraphicsMovedSettingsTest : UiTest() {

    private fun showPage(repository: SettingsRepository) {
        val viewModel = GraphicsViewModel(repository)
        compose.setContent { LudoPlusTheme { GraphicsScreen(viewModel = viewModel, onBack = {}) } }
    }

    @Test
    fun `Move log is on until turned off - which is saved`() = uiTest(TestScreen(360, 800)) {
        val repository = SettingsRepository(InMemoryPreferences())
        showPage(repository)
        val moveLog = compose.onNode(hasText("Move log") and isToggleable())
        moveLog.performScrollTo().assertIsOn()
        moveLog.performClick()
        compose.waitForIdle()
        moveLog.assertIsOff()
        assertFalse(repository.showMoveLog.first())
    }

    @Test
    fun `Die side is Left until Right is picked - which is saved`() = uiTest(TestScreen(360, 800)) {
        val repository = SettingsRepository(InMemoryPreferences())
        showPage(repository)
        compose.onNodeWithText("Die side").performScrollTo().assertExists()
        val left = compose.onNode(hasText("Left") and isSelectable())
        val right = compose.onNode(hasText("Right") and isSelectable())
        left.assertIsSelected()
        right.assertIsNotSelected()

        right.performScrollTo().performClick()
        compose.waitForIdle()
        right.assertIsSelected()
        left.assertIsNotSelected()
        assertEquals(DieSide.RIGHT, repository.dieSide.first())
    }

    @Test
    fun `Stop at first winner is in the Gameplay card - off until turned on - which is saved`() = uiTest(TestScreen(360, 800)) {
        val repository = SettingsRepository(InMemoryPreferences())
        showPage(repository)
        compose.onNodeWithText("Advanced settings").performScrollTo().assertExists()
        // Closed with its card.
        compose.onNodeWithText("Stop at first winner").assertDoesNotExist()
        compose.onNodeWithText("Gameplay").performScrollTo().performClick()

        val stop = compose.onNode(hasText("Stop at first winner") and isToggleable())
        stop.performScrollTo().assertIsOff()
        stop.performClick()
        compose.waitForIdle()
        stop.assertIsOn()
        assertTrue(repository.stopAtFirstWinner.first())
    }
}
