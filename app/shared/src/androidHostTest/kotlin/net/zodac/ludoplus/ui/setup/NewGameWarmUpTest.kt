package net.zodac.ludoplus.ui.setup

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.records.GameRecordRepository
import net.zodac.ludoplus.data.records.InMemoryGameResultDao
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.ui.common.OFFSCREEN_WARM_UP_TAG
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/**
 * The New Game page's hidden warm-up draws the page from the saved choices, out of a screen reader's reach, writes none
 * of them, then goes away.
 *
 * Android only, as [net.zodac.ludoplus.ui.records.LeaderboardWarmUpTest] is: the start delay waits on the test clock
 * only there.
 */
class NewGameWarmUpTest : UiTest() {

    @Test
    fun drawsThePageFromTheSavedChoicesThenGoesAway() = uiTest {
        // An earlier test in this process may already have run it (the menu shows it), and it runs once.
        resetNewGameWarmUpForTest()
        val preferences = InMemoryPreferences()
        val settings = SettingsRepository(preferences)
        runBlocking { settings.batch { setPlayerName(1, "Robin") } }
        val before = runBlocking { preferences.data.first() }
        compose.setContent {
            LudoPlusTheme { Box { NewGameWarmUp(settings, GameRecordRepository(InMemoryGameResultDao()), width = 360.dp) } }
        }
        compose.mainClock.autoAdvance = false
        fun onScreen() = compose.onAllNodesWithTag(OFFSCREEN_WARM_UP_TAG).fetchSemanticsNodes().isNotEmpty()

        // Nothing before the menu has settled...
        repeat(60) { compose.mainClock.advanceTimeByFrame() }
        assertFalse(onScreen())
        // ...then the page is drawn for a while...
        var drawn = false
        repeat(300) {
            compose.mainClock.advanceTimeByFrame()
            if (onScreen()) {
                drawn = true
                // ...out of a screen reader's reach.
                assertTrue(compose.onAllNodesWithText("Robin", substring = true).fetchSemanticsNodes().isEmpty(), "heard")
            }
        }
        assertTrue(drawn, "never drawn")
        // ...and then it's gone, having saved nothing.
        assertFalse(onScreen())
        assertEquals(before, runBlocking { preferences.data.first() })
    }
}
