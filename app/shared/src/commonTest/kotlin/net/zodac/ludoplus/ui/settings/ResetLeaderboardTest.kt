package net.zodac.ludoplus.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.zodac.ludoplus.TestScreen
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.app.LocalAppContainer
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.achievements.InMemoryAchievementStore
import net.zodac.ludoplus.data.records.GameRecordRepository
import net.zodac.ludoplus.data.records.GameResultDao
import net.zodac.ludoplus.data.records.InMemoryGameResultDao
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.inMemoryAppContainer
import net.zodac.ludoplus.online.GameServices
import net.zodac.ludoplus.online.GameServicesState
import net.zodac.ludoplus.online.LocalGameServices
import net.zodac.ludoplus.online.NoGameServices
import net.zodac.ludoplus.online.OnlineAccount
import net.zodac.ludoplus.online.OnlineSyncRequests
import net.zodac.ludoplus.platform.LocalPlatformServices
import net.zodac.ludoplus.ui.common.SilentPlatformServices
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/** The screen this class's tests are drawn on. */
private val SCREEN = TestScreen(360, 800)

/** A service signed in as [state] says, by the name "Test Games". */
private class ResetServices(state: GameServicesState) : GameServices by NoGameServices {
    override val serviceName = "Test Games"
    override val state: StateFlow<GameServicesState> = MutableStateFlow(state)
}

private const val MESSAGE = "Every recorded game will be deleted, emptying the Leaderboard and Statistics. This can't be undone, and another " +
    "device's progress won't bring them back. Achievements, settings, and a game in progress are not affected."

/** Settings' Reset leaderboard: a button row that asks first, then forgets every game recorded. */
class ResetLeaderboardTest : UiTest() {

    private val records = GameRecordRepository(InMemoryGameResultDao(finishedGame = true))
    private val syncs = OnlineSyncRequests()
    private val viewModel = SettingsViewModel(
        SettingsRepository(InMemoryPreferences()),
        InMemoryAchievementStore(),
        records = records,
        syncRequests = syncs,
        now = { 1_000L },
    )

    private fun show(services: GameServices = NoGameServices) {
        compose.setContent {
            CompositionLocalProvider(
                LocalAppContainer provides inMemoryAppContainer(),
                LocalPlatformServices provides SilentPlatformServices,
                LocalGameServices provides services,
            ) {
                LudoPlusTheme { SettingsScreen(viewModel = viewModel, onBack = {}) }
            }
        }
    }

    private val count get() = runBlocking { records.cloudRecords().size }

    @Test
    fun `the row is one button - named, with what it does - that asks first - Cancel keeping every game`() = uiTest(SCREEN) {
        show()
        val row = compose.onNode(hasText("Reset leaderboard") and hasClickAction())
        // TalkBack: "Reset leaderboard, Delete every recorded game, button, double-tap to reset".
        row.performScrollTo()
        row.assert(hasText("Delete every recorded game"))
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        row.assert(SemanticsMatcher("double-tap to reset") { it.config[SemanticsActions.OnClick].label == "Reset" })
        row.performClick()
        compose.onNodeWithText("Reset leaderboard?").assertExists()
        compose.onNodeWithText(MESSAGE).assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Reset leaderboard?").assertDoesNotExist()
        assertEquals(1, count)
    }

    @Test
    fun `Reset forgets every game - and a game still counts as finished`() = uiTest(SCREEN) {
        show()
        compose.onNode(hasText("Reset leaderboard") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Reset") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Reset leaderboard?").assertDoesNotExist()
        assertEquals(0, count)
        assertEquals(1_000L, runBlocking { records.resetAt() })
        assertTrue(runBlocking { records.hasFinishedGame() })
    }

    @Test
    fun `signed in, it says the service's own leaderboards keep the scores sent to them`() = uiTest(SCREEN) {
        show(ResetServices(GameServicesState.SignedIn(OnlineAccount("Ann", null, "key"))))
        compose.onNode(hasText("Reset leaderboard") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("$MESSAGE Scores already sent to Test Games stay there.").assertExists()
    }
}

/** What Reset leaderboard asks of the online service. */
@OptIn(ExperimentalCoroutinesApi::class)
class ResetLeaderboardSyncTest {

    @BeforeTest
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a reset asks for a sync - taking it to the account's other devices - and one that can't be written asks for none`() = runTest {
        val syncs = OnlineSyncRequests()
        val asked = mutableListOf<Unit>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { syncs.requests.toList(asked) }
        val records = GameRecordRepository(InMemoryGameResultDao(finishedGame = true))
        SettingsViewModel(SettingsRepository(InMemoryPreferences()), InMemoryAchievementStore(), records = records, syncRequests = syncs).resetLeaderboard()
        advanceUntilIdle()
        assertEquals(1, asked.size)
        assertEquals(0, records.cloudRecords().size)

        val failing = object : GameResultDao by InMemoryGameResultDao(finishedGame = true) {
            override suspend fun deleteThrough(epochMillis: Long) = throw IllegalStateException("disk full")
        }
        SettingsViewModel(SettingsRepository(InMemoryPreferences()), InMemoryAchievementStore(), records = GameRecordRepository(failing), syncRequests = syncs)
            .resetLeaderboard()
        advanceUntilIdle()
        assertEquals(1, asked.size)
    }
}
