package net.zodac.ludoplus.online

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.achievements.AchievementsRepository
import net.zodac.ludoplus.data.game.InProgressGameRepository
import net.zodac.ludoplus.data.records.GameRecordRepository
import net.zodac.ludoplus.data.records.InMemoryGameResultDao
import net.zodac.ludoplus.data.records.InMemoryRecordsResetStore
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.model.AchievementCounter

class CloudSaveStampTest {

    private val now = 1_800_000_000_000L

    /** The app's files, kept between launches: each [launch] opens them afresh, as a relaunch would. */
    private class Files {
        val records = InMemoryGameResultDao()
        val achievements = InMemoryPreferences()
        val settings = InMemoryPreferences()
        val game = InMemoryPreferences()
        val resets = InMemoryRecordsResetStore()
    }

    private fun launch(files: Files, scope: CoroutineScope) = LocalCloudSave(
        AchievementsRepository(files.achievements, now = { now }),
        GameRecordRepository(files.records, resets = files.resets),
        SettingsRepository(files.settings, now = { now }),
        InProgressGameRepository(files.game, scope, now = { now }),
    )

    @Test
    fun `the stamp is the same in a new launch - and moves with a record or a reset made there`() = runTest {
        val files = Files()
        GameRecordRepository(files.records, resets = files.resets).mergeCloud(listOf(cloudRecord("phone", at = 10L)))
        val first = launch(files, backgroundScope).changeStamp()
        assertEquals(first, launch(files, backgroundScope).changeStamp())

        GameRecordRepository(files.records, resets = files.resets).mergeCloud(listOf(cloudRecord("game", at = 20L)))
        val afterGame = launch(files, backgroundScope).changeStamp()
        assertNotEquals(first, afterGame)

        GameRecordRepository(files.records, resets = files.resets).reset(atEpochMillis = 30L)
        val afterReset = launch(files, backgroundScope).changeStamp()
        assertNotEquals(afterGame, afterReset)

        // No row left to drop: the later reset still goes with the save.
        GameRecordRepository(files.records, resets = files.resets).reset(atEpochMillis = 40L)
        assertNotEquals(afterReset, launch(files, backgroundScope).changeStamp())
    }

    @Test
    fun `the time played alone doesn't move the stamp - another counter does`() = runTest {
        val files = Files()
        val achievements = AchievementsRepository(files.achievements, now = { now })
        val store = launch(files, backgroundScope)
        val first = store.changeStamp()
        achievements.record(emptyMap(), mapOf(AchievementCounter.PLAY_SECONDS to 600))
        assertEquals(first, store.changeStamp())
        achievements.record(emptyMap(), mapOf(AchievementCounter.GAMES_PLAYED to 1))
        assertNotEquals(first, store.changeStamp())
    }
}
