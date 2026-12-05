package net.zodac.ludoplus.ui.game

import androidx.lifecycle.viewModelScope
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.zodac.ludoplus.app.AchievementEvent
import net.zodac.ludoplus.app.AchievementEvents
import net.zodac.ludoplus.app.AchievementUnlocker
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.achievements.InMemoryAchievementStore
import net.zodac.ludoplus.data.game.InProgressGameRepository
import net.zodac.ludoplus.data.records.GameRecordRepository
import net.zodac.ludoplus.data.records.InMemoryGameResultDao
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.game.TurnPhase
import net.zodac.ludoplus.game.TutorialScript
import net.zodac.ludoplus.model.Achievement
import net.zodac.ludoplus.model.AchievementCounter
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.HouseRule

/** The game screen's view model earns achievements from the game it plays, each step once - and the tutorial only its own. */
@OptIn(ExperimentalCoroutinesApi::class)
class GameAchievementsTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(
        store: InMemoryAchievementStore,
        saved: InProgressGameRepository = InProgressGameRepository(InMemoryPreferences(), backgroundScope),
        hour: Int = 14,
        tutorial: TutorialScript? = null,
        pacing: GamePacing = GamePacing(thinkMillis = 700, pawnsAnimated = false, dieAnimated = false),
    ) = GameViewModel(
        SettingsRepository(InMemoryPreferences()),
        saved,
        GameRecordRepository(InMemoryGameResultDao(finishedGame = true)),
        Random(7),
        elapsedMillis = { 0L },
        tutorial = tutorial,
        achievements = AchievementUnlocker(store, now = { 1L }),
        localHour = { hour },
        isDebugBuild = true,
    ).also {
        it.setPacing(pacing)
        runCurrent()
    }

    @Test
    fun `a game played out stores what player 1 did - each roll, capture, and pawn home counted once`() = runTest(dispatcher) {
        val store = InMemoryAchievementStore()
        val viewModel = viewModel(store)
        viewModel.startGame { "Player $it" }
        runCurrent()
        assertTrue(Achievement.THE_JOURNEY_BEGINS in store.unlocked)
        assertTrue(Achievement.MIDNIGHT_RUN !in store.unlocked)

        // Player 1 plays its first move each time; the CPUs play themselves.
        var rolls = 0
        val state = { assertNotNull(viewModel.game.value).state }
        while (!state().isFinished) {
            if (state().current != 0) {
                advanceTimeBy(1_000)
                runCurrent()
                continue
            }
            when (val phase = state().phase) {
                is TurnPhase.AwaitingMove -> viewModel.move(phase.moves.first().pawn)
                else -> {
                    viewModel.roll()
                    rolls++
                }
            }
            runCurrent()
        }
        runCurrent()
        val me = state().players[0]
        val counters = store.mutableState.value.counters
        assertEquals(1, counters[AchievementCounter.GAMES_PLAYED])
        assertEquals(rolls, counters[AchievementCounter.DIE_ROLLS])
        assertEquals(me.pawnsHome(state().board), counters[AchievementCounter.PAWNS_HOME])
        assertEquals(me.captures, counters[AchievementCounter.CAPTURES] ?: 0)
        assertEquals(if (state().winner == 0) 1 else 0, counters[AchievementCounter.GAMES_WON] ?: 0)
        assertEquals(state().winner == 0, Achievement.FIRST_VICTORY in store.unlocked)
        assertTrue(Achievement.HOME_SWEET_HOME in store.unlocked)
    }

    @Test
    fun `a game started after midnight is a Midnight Run - and one continued from its save is Let's Finish This`() = runTest(dispatcher) {
        val store = InMemoryAchievementStore()
        val saved = InProgressGameRepository(InMemoryPreferences(), backgroundScope)
        viewModel(store, saved, hour = 2).startGame { "Player $it" }
        runCurrent()
        assertTrue(Achievement.MIDNIGHT_RUN in store.unlocked)
        assertTrue(Achievement.LETS_FINISH_THIS !in store.unlocked)

        assertTrue(viewModel(store, saved).resumeGame())
        runCurrent()
        assertTrue(Achievement.LETS_FINISH_THIS in store.unlocked)
    }

    @Test
    fun `a game is saved with what its tracker kept - and one continued from its save carries on from it`() = runTest(dispatcher) {
        val store = InMemoryAchievementStore()
        val saved = InProgressGameRepository(InMemoryPreferences(), backgroundScope)
        val viewModel = viewModel(store, saved)
        viewModel.startGame { "Player $it" }
        runCurrent()
        assertEquals(0, assertNotNull(viewModel.game.value).state.current)
        viewModel.roll()
        runCurrent()
        // The game played has none: only its save.
        assertEquals(null, assertNotNull(viewModel.game.value).achievements)
        assertTrue(assertNotNull(assertNotNull(saved.load()).achievements).seenFromStart)

        // Leaving counts the roll.
        viewModel.setForeground(false)
        runCurrent()
        assertEquals(1, store.mutableState.value.counters[AchievementCounter.DIE_ROLLS])

        val resumed = viewModel(store, saved)
        assertTrue(resumed.resumeGame())
        runCurrent()
        assertEquals(null, assertNotNull(resumed.game.value).achievements)
        resumed.setForeground(false)
        runCurrent()
        assertTrue(assertNotNull(assertNotNull(saved.load()).achievements).seenFromStart)
        assertEquals(1, store.mutableState.value.counters[AchievementCounter.DIE_ROLLS])
    }

    @Test
    fun `a Classic game with a house rule that has no achievement earns nothing - started, played out, or continued`() = runTest(dispatcher) {
        val store = InMemoryAchievementStore()
        val saved = InProgressGameRepository(InMemoryPreferences(), backgroundScope)
        val viewModel = viewModel(store, saved, hour = 2)
        viewModel.setupForm.setHouseRule(HouseRule.ENDLESS_SIXES, on = true)
        viewModel.startGame { "Player $it" }
        runCurrent()
        val state = { assertNotNull(viewModel.game.value).state }
        assertEquals(setOf(HouseRule.ENDLESS_SIXES), state().rules.houseRules)
        assertEquals(null, state().rules.rollAgainLimit)
        assertTrue(viewModel(store, saved).resumeGame())
        runCurrent()
        while (!state().isFinished) {
            if (state().current != 0) {
                advanceTimeBy(1_000)
                runCurrent()
                continue
            }
            when (val phase = state().phase) {
                is TurnPhase.AwaitingMove -> viewModel.move(phase.moves.first().pawn)
                else -> viewModel.roll()
            }
            runCurrent()
        }
        runCurrent()
        assertEquals(emptySet(), store.unlocked)
        assertEquals(emptyMap(), store.mutableState.value.counters)
    }

    @Test
    fun `a game of any other mode earns - from its start to its end - but only what that mode can`() = runTest(dispatcher) {
        for (mode in GameMode.entries - GameMode.CLASSIC) {
            val store = InMemoryAchievementStore()
            val viewModel = viewModel(store, hour = 2)
            viewModel.setupForm.setGameMode(mode)
            viewModel.startGame { "Player $it" }
            runCurrent()
            val state = { assertNotNull(viewModel.game.value).state }
            assertEquals(mode.rules.pawnsPerPlayer, state().rules.pawnsPerPlayer)
            assertEquals(mode.rules.dice, state().rules.dice)
            while (!state().isFinished) {
                if (state().current != 0) {
                    advanceTimeBy(1_000)
                    runCurrent()
                    continue
                }
                when (val phase = state().phase) {
                    is TurnPhase.AwaitingMove -> viewModel.move(phase.moves.first())
                    else -> viewModel.roll()
                }
                runCurrent()
            }
            runCurrent()
            assertTrue(store.unlocked.containsAll(setOf(Achievement.THE_JOURNEY_BEGINS, Achievement.WHERE_WERE_GOING_WE_DONT_NEED_RULES, Achievement.MIDNIGHT_RUN)), "$mode")
            assertEquals(emptyList(), store.unlocked.filterNot { it.isEarnableIn(mode) }, "$mode")
            val counters = store.mutableState.value.counters
            assertEquals(1, counters[AchievementCounter.GAMES_PLAYED], "$mode")
            // This mode, towards Grand Tour, with the Classic game recorded before.
            assertEquals(2, counters[AchievementCounter.MODES_FINISHED], "$mode")
        }
    }

    /** A game of player 1's, its first roll set to be a 6, and the banners it puts up from there. */
    private fun TestScope.firstSix(store: InMemoryAchievementStore, pacing: GamePacing): Pair<GameViewModel, List<AchievementEvent>> {
        val viewModel = viewModel(store, pacing = pacing)
        viewModel.startGame { "Player $it" }
        runCurrent()
        val banners = mutableListOf<AchievementEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { AchievementEvents.events.toList(banners) }
        viewModel.onDieLongPressed()
        viewModel.pickNextRoll(6)
        return viewModel to banners
    }

    private val List<AchievementEvent>.unlocked get() = filterIsInstance<AchievementEvent.Unlocked>().map { it.achievement }

    @Test
    fun `a roll's achievement is stored at once - but its banner waits for the die to settle`() = runTest(dispatcher) {
        val store = InMemoryAchievementStore()
        val (viewModel, banners) = firstSix(store, GamePacing())
        viewModel.roll()
        runCurrent()
        assertTrue(Achievement.OFF_THE_MARK in store.unlocked)
        advanceTimeBy(DIE_TUMBLE_MILLIS - 1L)
        runCurrent()
        assertEquals(emptyList(), banners.unlocked)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(Achievement.OFF_THE_MARK), banners.unlocked)
    }

    @Test
    fun `with the die's tumble off - a roll's banner is up at once`() = runTest(dispatcher) {
        val (viewModel, banners) = firstSix(InMemoryAchievementStore(), GamePacing(dieAnimated = false))
        viewModel.roll()
        runCurrent()
        assertEquals(listOf(Achievement.OFF_THE_MARK), banners.unlocked)
    }

    @Test
    fun `a banner waiting for the die holds while the game is off screen`() = runTest(dispatcher) {
        val (viewModel, banners) = firstSix(InMemoryAchievementStore(), GamePacing())
        viewModel.roll()
        runCurrent()
        viewModel.setForeground(false)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(emptyList(), banners.unlocked)
        viewModel.setForeground(true)
        advanceTimeBy(DIE_TUMBLE_MILLIS.toLong())
        runCurrent()
        assertEquals(listOf(Achievement.OFF_THE_MARK), banners.unlocked)
    }

    @Test
    fun `leaving the game as the die tumbles puts the banner up at once`() = runTest(dispatcher) {
        val (viewModel, banners) = firstSix(InMemoryAchievementStore(), GamePacing())
        viewModel.roll()
        runCurrent()
        // Off screen behind the leave confirmation, and then gone.
        viewModel.setHeld(true)
        viewModel.viewModelScope.cancel()
        runCurrent()
        assertEquals(listOf(Achievement.OFF_THE_MARK), banners.unlocked)
    }

    @Test
    fun `the tutorial earns nothing - played to its end`() = runTest(dispatcher) {
        val store = InMemoryAchievementStore()
        val viewModel = viewModel(store, tutorial = TutorialScript.CLASSIC)
        viewModel.startTutorial(defaultName = "Player 1", cpuName = "Green")
        runCurrent()
        // Through every step the script asks of the player, the CPU playing its own as they tap Next.
        repeat(200) {
            when (val phase = viewModel.game.value?.state?.phase) {
                is TurnPhase.AwaitingMove -> phase.moves.forEach { viewModel.move(it.pawn) }
                else -> viewModel.roll()
            }
            viewModel.tutorialNext()
            advanceTimeBy(2_000)
            runCurrent()
        }
        assertEquals(TurnPhase.Finished, viewModel.game.value?.state?.phase, "the tutorial played out")
        assertEquals(emptySet(), store.unlocked)
        assertEquals(emptyMap(), store.mutableState.value.counters)
    }
}
