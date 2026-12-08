package net.zodac.ludoplus.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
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
import net.zodac.ludoplus.app.LocalAppContainer
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.settings.DieSide
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.inMemoryAppContainer
import net.zodac.ludoplus.platform.LocalPlatformServices
import net.zodac.ludoplus.ui.common.SilentPlatformServices
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/** The Settings page's Die side row, last in the switches card: Left (the default) or Right. */
class SettingsDieSideTest : UiTest() {

    @Test
    fun `Die side is Left until Right is picked - which is saved`() = uiTest(TestScreen(360, 800)) {
        val repository = SettingsRepository(InMemoryPreferences())
        val viewModel = settingsViewModel(settings = repository)
        compose.setContent {
            CompositionLocalProvider(
                LocalAppContainer provides inMemoryAppContainer(),
                LocalPlatformServices provides SilentPlatformServices,
            ) {
                LudoPlusTheme { SettingsScreen(viewModel = viewModel, onBack = {}) }
            }
        }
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
}
