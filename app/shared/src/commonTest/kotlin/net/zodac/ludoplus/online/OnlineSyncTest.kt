package net.zodac.ludoplus.online

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.achievements.CloudAchievements
import net.zodac.ludoplus.data.achievements.InMemoryAchievementStore
import net.zodac.ludoplus.data.records.UnpostedWin
import net.zodac.ludoplus.model.Achievement
import net.zodac.ludoplus.model.AchievementCounter
import net.zodac.ludoplus.model.AchievementsState
import net.zodac.ludoplus.model.GameMode

/** Records every call; [remote] is what it says is unlocked, null if it can't be asked. */
private class SyncServices(account: String?, var remote: Set<String>? = emptySet()) : GameServices by NoGameServices {
    val mutableState = MutableStateFlow<GameServicesState>(
        if (account == null) GameServicesState.SignedOut() else GameServicesState.SignedIn(OnlineAccount(account, null, account)),
    )
    override val state: StateFlow<GameServicesState> = mutableState
    val unlocked = mutableListOf<String>()
    val progress = mutableMapOf<String, Int>()
    /** Every progress the service was handed, in order; while [takesProgress] is false it can't be handed any. */
    val progressSends = mutableListOf<Pair<String, Int>>()
    var takesProgress = true
    var asked = 0
    override suspend fun unlockedAchievementIds(): Set<String>? = remote.also { asked++ }
    /** While [takesUnlocks] is false it can't be handed any. */
    var takesUnlocks = true
    override suspend fun unlock(achievementId: String): Boolean =
        takesUnlocks.also { if (it) unlocked += achievementId }
    override suspend fun setProgress(achievementId: String, steps: Int): Boolean =
        takesProgress.also {
            if (it) {
                progress[achievementId] = steps
                progressSends += achievementId to steps
            }
        }
    /** Every score the service took, by leaderboard key; while [takesScores] is false it takes none. */
    val posted = mutableListOf<Pair<String, Long>>()
    var takesScores = true
    override suspend fun submitScore(leaderboardKey: String, score: Long): Boolean =
        takesScores.also {
            seen("submitScore")
            if (it) posted += leaderboardKey to score
        }

    /** The sync's progress, read at each call made of the service: what the Settings card would show then. */
    var syncProgress: (() -> SyncProgress?)? = null
    val progressSeen = mutableListOf<Pair<String, SyncProgress?>>()
    private fun seen(call: String) {
        syncProgress?.let { progressSeen += call to it() }
    }

    /** The account's cloud save as the service would answer a read of it. */
    var cloud: CloudSaveRead = CloudSaveRead.Empty
    var cloudReads = 0
    val cloudWrites = mutableListOf<ByteArray>()
    /** Another device's save, committed after this one's read and before its write. */
    var writtenMeanwhile: ByteArray? = null
    var merge: ((ByteArray, ByteArray) -> ByteArray)? = null
    override suspend fun readCloudSave(merge: (local: ByteArray, remote: ByteArray) -> ByteArray): CloudSaveRead {
        cloudReads++
        seen("readCloudSave")
        this.merge = merge
        return cloud
    }
    override suspend fun writeCloudSave(data: ByteArray, merge: (local: ByteArray, remote: ByteArray) -> ByteArray): ByteArray? {
        seen("writeCloudSave")
        if (cloud == CloudSaveRead.Failed) return null
        val written = writtenMeanwhile?.let { merge(data, it) } ?: data
        cloudWrites += written
        cloud = CloudSaveRead.Found(written)
        return written
    }
    /** The save last written, decoded. */
    val saved: CloudSave? get() = cloudWrites.lastOrNull()?.let(CloudSaveCodec::decode)
}

/** This device's side of the cloud save, in memory: merged in by the same rules the real stores follow. */
private class SyncCloudSave(var local: CloudSave = CloudSave()) : CloudSaveStore {
    var wipes = 0
    /** How many times the whole of it was read, every row: the [changeStamp] doesn't. */
    var snapshots = 0
    override suspend fun snapshot(): CloudSave = local.also { snapshots++ }
    override suspend fun changeStamp(): String = CloudSaveCodec.canonicalText(local)
    /** Each part merged in alone, in the order it was asked for. */
    val merged = mutableListOf<String>()
    private fun mergeIn(part: String, save: CloudSave) {
        merged += part
        local = CloudSaveMerge.merge(local, save).copy(version = CloudSaveCodec.VERSION)
    }
    override suspend fun mergeSettings(save: CloudSave) = mergeIn("settings", CloudSave(settings = save.settings))
    override suspend fun mergeGame(save: CloudSave) = mergeIn("game", CloudSave(inProgressGame = save.inProgressGame))
    override suspend fun mergeAchievements(save: CloudSave) = mergeIn("achievements", CloudSave(achievements = save.achievements))
    override suspend fun mergeRecords(save: CloudSave) = mergeIn("records", CloudSave(records = save.records, recordsResetAt = save.recordsResetAt))
    override suspend fun wipe() {
        wipes++
        local = CloudSave(achievements = local.achievements)
    }
}

private fun found(save: CloudSave) = CloudSaveRead.Found(CloudSaveCodec.encode(save))

/** One of player 1's postable wins: its mode, player count, score by the mode's ranking (turns or squares), and when it ended. */
private data class Win(val mode: GameMode, val players: Int, val score: Int, val at: Long)

/** Player 1's postable wins; the filtering by rules is `GameResultDao`'s, tested against Room. */
private class SyncWins(vararg wins: Win) {
    val wins = wins.toMutableList()
    fun best(mode: GameMode, players: Int, after: Long): UnpostedWin? =
        wins.filter { it.mode == mode && it.players == players && it.at > after }.takeIf { it.isNotEmpty() }?.let { played ->
            UnpostedWin(if (mode.ranking.largerIsBetter) played.maxOf { it.score } else played.minOf { it.score }, played.maxOf { it.at })
        }
}

class OnlineSyncTest {

    private val now = 1_000L

    private fun sync(
        services: SyncServices,
        store: InMemoryAchievementStore,
        settings: OnlineSettingsRepository,
        wins: SyncWins = SyncWins(),
        cloudSave: CloudSaveStore? = null,
    ) = OnlineSync(services, store, settings, wins::best, cloudSave, now = { now })

    private fun state(vararg unlocked: Achievement, counters: Map<AchievementCounter, Int> = emptyMap()) =
        AchievementsState(unlocked.associateWith { 5L }, counters)

    @Test
    fun `signed out - nothing is asked or sent`() = runTest {
        val services = SyncServices(account = null)
        val sync = sync(services, InMemoryAchievementStore(state(Achievement.THE_JOURNEY_BEGINS)), OnlineSettingsRepository(InMemoryPreferences()))
        assertEquals(0, sync.reconcile())
        assertEquals(0, services.asked)
        assertTrue(services.unlocked.isEmpty())
    }

    @Test
    fun `unlocks the service lacks are sent - and only those`() = runTest {
        val services = SyncServices("ann", remote = setOf(Achievement.THE_JOURNEY_BEGINS.id))
        sync(services, InMemoryAchievementStore(state(Achievement.THE_JOURNEY_BEGINS, Achievement.GOTCHA)), OnlineSettingsRepository(InMemoryPreferences())).reconcile()
        assertEquals(listOf(Achievement.GOTCHA.id), services.unlocked)
    }

    @Test
    fun `unlocks only the service has are restored here - as of now - with no counters touched`() = runTest {
        val services = SyncServices("ann", remote = setOf(Achievement.THE_JOURNEY_BEGINS.id, Achievement.SEASONED.id))
        val store = InMemoryAchievementStore(state(Achievement.THE_JOURNEY_BEGINS, counters = mapOf(AchievementCounter.GAMES_PLAYED to 7)))
        assertEquals(1, sync(services, store, OnlineSettingsRepository(InMemoryPreferences())).reconcile())
        assertEquals(mapOf(Achievement.THE_JOURNEY_BEGINS to 5L, Achievement.SEASONED to now), store.mutableState.value.unlockedAt)
        assertEquals(mapOf(AchievementCounter.GAMES_PLAYED to 7), store.mutableState.value.counters)
        assertTrue(services.unlocked.isEmpty())
    }

    @Test
    fun `climbing totals send their progress - streaks and untouched ones don't`() = runTest {
        val services = SyncServices("ann")
        val store = InMemoryAchievementStore(state(counters = mapOf(AchievementCounter.GAMES_PLAYED to 7, AchievementCounter.WIN_STREAK to 2)))
        sync(services, store, OnlineSettingsRepository(InMemoryPreferences())).reconcile()
        assertEquals(7, services.progress[Achievement.REGULAR.id])
        assertEquals(7, services.progress[Achievement.SEASONED.id])
        assertFalse(Achievement.HOT_STREAK.id in services.progress)
        assertFalse(Achievement.UNTOUCHABLE.id in services.progress)
        assertFalse(Achievement.WELL_ROLLED.id in services.progress)
    }

    @Test
    fun `a climbing total is sent again only once it has changed - or when it couldn't be handed over - or on the next launch`() = runTest {
        val services = SyncServices("ann")
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val store = InMemoryAchievementStore(state(counters = mapOf(AchievementCounter.GAMES_PLAYED to 7)))
        val sync = sync(services, store, settings)
        sync.reconcile()
        val first = services.progressSends.toList()
        assertTrue((Achievement.REGULAR.id to 7) in first)

        // Back from the background with nothing new: nothing sent.
        sync.reconcile()
        assertEquals(first, services.progressSends)

        // A game played: only the totals that moved.
        store.record(emptyMap(), mapOf(AchievementCounter.GAMES_PLAYED to 8))
        sync.reconcile()
        val moved = services.progressSends.drop(first.size)
        assertTrue((Achievement.REGULAR.id to 8) in moved)
        assertTrue(moved.all { (_, steps) -> steps == 8 }, "only the games-played totals moved: $moved")

        // One the service couldn't be handed is tried again next time.
        store.record(emptyMap(), mapOf(AchievementCounter.GAMES_PLAYED to 9))
        services.takesProgress = false
        sync.reconcile()
        services.takesProgress = true
        val beforeRetry = services.progressSends.size
        sync.reconcile()
        assertTrue((Achievement.REGULAR.id to 9) in services.progressSends.drop(beforeRetry))

        // The next launch sends them all once more.
        val sentThisLaunch = services.progressSends.size
        sync(services, store, settings).reconcile()
        assertEquals(first.map { it.first }.toSet(), services.progressSends.drop(sentThisLaunch).map { it.first }.toSet())
    }

    @Test
    fun `an unlock the service couldn't be handed leaves the sync unsettled - so coming back syncs again`() = runTest {
        val services = SyncServices("ann")
        val sync = sync(services, InMemoryAchievementStore(state(Achievement.GOTCHA)), OnlineSettingsRepository(InMemoryPreferences()))
        services.takesUnlocks = false
        sync.reconcile()
        assertTrue(sync.needsSyncOnReturning())

        services.takesUnlocks = true
        sync.reconcile()
        assertEquals(listOf(Achievement.GOTCHA.id), services.unlocked)
        assertFalse(sync.needsSyncOnReturning())
    }

    @Test
    fun `the first account merges with the device - and so does the same one again`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val store = InMemoryAchievementStore(state(Achievement.THE_JOURNEY_BEGINS))
        val ann = SyncServices("ann", remote = setOf(Achievement.SEASONED.id))
        sync(ann, store, settings).reconcile()
        assertEquals("ann", settings.syncedAccount.first())
        assertEquals(listOf(Achievement.THE_JOURNEY_BEGINS.id), ann.unlocked)
        assertEquals(setOf(Achievement.THE_JOURNEY_BEGINS, Achievement.SEASONED), store.mutableState.value.unlockedAt.keys)

        // Earned signed out, then the same account again: sent up, nothing wiped.
        store.record(mapOf(Achievement.GOTCHA to 9L), emptyMap())
        val again = SyncServices("ann", remote = setOf(Achievement.THE_JOURNEY_BEGINS.id, Achievement.SEASONED.id))
        sync(again, store, settings).reconcile()
        assertEquals(listOf(Achievement.GOTCHA.id), again.unlocked)
        assertEquals(setOf(Achievement.THE_JOURNEY_BEGINS, Achievement.SEASONED, Achievement.GOTCHA), store.mutableState.value.unlockedAt.keys)
    }

    @Test
    fun `a different account replaces the device's achievements and progress with its own - sending it nothing of the last one's`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val store = InMemoryAchievementStore(state(Achievement.THE_JOURNEY_BEGINS, counters = mapOf(AchievementCounter.GAMES_PLAYED to 7)))
        sync(SyncServices("ann", remote = setOf(Achievement.THE_JOURNEY_BEGINS.id)), store, settings).reconcile()

        val bob = SyncServices("bob", remote = setOf(Achievement.SEASONED.id))
        assertEquals(1, sync(bob, store, settings).reconcile())
        assertEquals(setOf(Achievement.SEASONED), store.mutableState.value.unlockedAt.keys)
        assertEquals(emptyMap(), store.mutableState.value.counters)
        assertTrue(bob.unlocked.isEmpty() && bob.progress.isEmpty())
        assertEquals("bob", settings.syncedAccount.first())
    }

    @Test
    fun `a different account that can't be asked wipes nothing`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val store = InMemoryAchievementStore(state(Achievement.THE_JOURNEY_BEGINS))
        sync(SyncServices("ann", remote = setOf(Achievement.THE_JOURNEY_BEGINS.id)), store, settings).reconcile()
        sync(SyncServices("bob", remote = null), store, settings).reconcile()
        assertTrue(store.mutableState.value.isUnlocked(Achievement.THE_JOURNEY_BEGINS))
        assertEquals("ann", settings.syncedAccount.first())
    }

    @Test
    fun `a service that can't be asked sends and restores nothing - and is tried again next time`() = runTest {
        val services = SyncServices("ann", remote = null)
        val store = InMemoryAchievementStore(state(Achievement.THE_JOURNEY_BEGINS))
        val sync = sync(services, store, OnlineSettingsRepository(InMemoryPreferences()))
        assertEquals(0, sync.reconcile())
        assertTrue(services.unlocked.isEmpty())
        services.remote = emptySet()
        sync.reconcile()
        assertEquals(listOf(Achievement.THE_JOURNEY_BEGINS.id), services.unlocked)
    }

    @Test
    fun `an account's first sync gets this device's best win on each board played - and only those boards`() = runTest {
        val services = SyncServices("ann")
        val wins = SyncWins(
            Win(GameMode.CLASSIC, 4, 44, 10L),
            Win(GameMode.CLASSIC, 4, 38, 20L),
            Win(GameMode.CLASSIC, 4, 41, 30L),
            Win(GameMode.CLASSIC, 2, 30, 25L),
            Win(GameMode.TWO_DICE, 6, 52, 15L),
            // Ranked by the squares travelled and held: the most is the best.
            Win(GameMode.SURVIVAL, 4, 600, 15L),
            Win(GameMode.SURVIVAL, 4, 640, 16L),
            Win(GameMode.COLOUR_RUSH, 3, 20, 17L),
            Win(GameMode.COLOUR_RUSH, 3, 18, 18L),
        )
        sync(services, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), wins = wins).reconcile()
        assertEquals(listOf("classic_2p" to 30L, "classic_4p" to 38L, "colour_rush_3p" to 20L, "survival_4p" to 640L, "two_dice_6p" to 52L), services.posted)
    }

    @Test
    fun `after that - only newer wins are sent - each one's turns even when slower than the best`() = runTest {
        val services = SyncServices("ann")
        val wins = SyncWins(Win(GameMode.CLASSIC, 4, 38, 20L))
        val sync = sync(services, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), wins = wins)
        sync.reconcile()
        sync.reconcile()
        assertEquals(listOf("classic_4p" to 38L), services.posted)

        // The service keeps each player's best itself; a slower win still counts on today's and this week's boards.
        wins.wins += Win(GameMode.CLASSIC, 4, 50, 40L)
        sync.reconcile()
        assertEquals(listOf("classic_4p" to 38L, "classic_4p" to 50L), services.posted)
    }

    @Test
    fun `wins played signed out are sent on signing in - the fastest of them`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val wins = SyncWins(Win(GameMode.PORTALS, 3, 25, 20L))
        val store = InMemoryAchievementStore(state())
        sync(SyncServices("ann"), store, settings, wins = wins).reconcile()

        wins.wins += listOf(Win(GameMode.PORTALS, 3, 24, 40L), Win(GameMode.PORTALS, 3, 21, 50L), Win(GameMode.PORTALS, 3, 23, 60L))
        val again = SyncServices("ann")
        sync(again, store, settings, wins = wins).reconcile()
        assertEquals(listOf("portals_3p" to 21L), again.posted)
    }

    @Test
    fun `a win the service didn't take is sent again next time`() = runTest {
        val services = SyncServices("ann").apply { takesScores = false }
        val wins = SyncWins(Win(GameMode.CLASSIC, 8, 70, 20L))
        val sync = sync(services, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), wins = wins)
        sync.reconcile()
        services.takesScores = true
        sync.reconcile()
        assertEquals(listOf("classic_8p" to 70L), services.posted)
    }

    @Test
    fun `each account gets this device's best once - another signing in gets them too`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val wins = SyncWins(Win(GameMode.CLASSIC, 5, 48, 20L))
        val store = InMemoryAchievementStore(state())
        sync(SyncServices("ann"), store, settings, wins = wins).reconcile()
        val bob = SyncServices("bob")
        sync(bob, store, settings, wins = wins).reconcile()
        assertEquals(listOf("classic_5p" to 48L), bob.posted)

        // Ann again: nothing new for her.
        val annAgain = SyncServices("ann")
        sync(annAgain, store, settings, wins = wins).reconcile()
        assertTrue(annAgain.posted.isEmpty())
    }

    @Test
    fun `no win is sent signed out`() = runTest {
        val signedOut = SyncServices(account = null)
        sync(signedOut, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), wins = SyncWins(Win(GameMode.CLASSIC, 4, 38, 20L))).reconcile()
        assertTrue(signedOut.posted.isEmpty())
    }

    private fun records(vararg labels: String) = labels.mapIndexed { index, label -> cloudRecord(label, at = 10L + index) }

    @Test
    fun `the cloud save is read - merged in here - and the union written back - then Last saved is now`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val services = SyncServices("ann").apply { cloud = found(CloudSave(records = records("tablet"))) }
        val local = SyncCloudSave(CloudSave(records = records("phone")))
        sync(services, InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()
        assertEquals(setOf("phone", "tablet"), local.local.records.map { it.uuidLabel }.toSet())
        assertEquals(setOf("phone", "tablet"), services.saved?.records?.map { it.uuidLabel }?.toSet())
        assertEquals(now, settings.cloudSavedAt("ann").first())
    }

    @Test
    fun `a save that already holds everything here isn't written again - but counts as saved`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val services = SyncServices("ann").apply { cloud = found(CloudSave(records = records("phone"))) }
        sync(services, InMemoryAchievementStore(state()), settings, cloudSave = SyncCloudSave(CloudSave(records = records("phone")))).reconcile()
        assertTrue(services.cloudWrites.isEmpty())
        assertEquals(now, settings.cloudSavedAt("ann").first())
    }

    @Test
    fun `a relaunch with nothing changed on either side reads no rows - merges nothing - and writes nothing`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val services = SyncServices("ann")
        val local = SyncCloudSave(CloudSave(records = records("phone")))
        sync(services, InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()
        assertEquals(1, services.cloudWrites.size)
        assertEquals(1, local.snapshots)

        // Each launch starts a new sync, with only what's on disk to go on.
        sync(services, InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()
        sync(services, InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()
        assertEquals(1, services.cloudWrites.size)
        assertEquals(1, local.snapshots)
        assertEquals(emptyList(), local.merged)
        assertEquals(now, settings.cloudSavedAt("ann").first())
    }

    @Test
    fun `a relaunch after a change here writes it - and one after another device's write reads it`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val services = SyncServices("ann")
        val local = SyncCloudSave(CloudSave(records = records("phone")))
        sync(services, InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()

        local.local = local.local.copy(records = local.local.records + cloudRecord("game", at = 20L))
        sync(services, InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()
        assertEquals(2, services.cloudWrites.size)
        assertEquals(setOf("phone", "game"), services.saved?.records?.map { it.uuidLabel }?.toSet())

        services.cloud = found(CloudSaveMerge.merge(checkNotNull(services.saved), CloudSave(records = records("tablet"))))
        sync(services, InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()
        assertEquals(setOf("phone", "game", "tablet"), local.local.records.map { it.uuidLabel }.toSet())
    }

    @Test
    fun `a relaunch reads an account's save again once another account has wiped this device`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val services = SyncServices("ann").apply { cloud = found(CloudSave(records = records("ann's game"))) }
        val local = SyncCloudSave()
        sync(services, InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()
        val anns = services.cloud

        services.mutableState.value = GameServicesState.SignedIn(OnlineAccount("bob", null, "bob"))
        services.cloud = CloudSaveRead.Empty
        sync(services, InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()
        assertEquals(1, local.wipes)
        assertEquals(null, settings.cloudSynced()?.takeIf { it.accountKey == "ann" })

        services.mutableState.value = GameServicesState.SignedIn(OnlineAccount("ann", null, "ann"))
        services.cloud = anns
        sync(services, InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()
        assertEquals(setOf("ann's game"), local.local.records.map { it.uuidLabel }.toSet())
    }

    @Test
    fun `an account with no save yet is given this device's`() = runTest {
        val services = SyncServices("ann").apply { cloud = CloudSaveRead.Empty }
        sync(services, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), cloudSave = SyncCloudSave(CloudSave(records = records("phone")))).reconcile()
        assertEquals(listOf("phone"), services.saved?.records?.map { it.uuidLabel })
    }

    @Test
    fun `a save that can't be read isn't written - nor marked saved - but achievements and wins still go up`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val services = SyncServices("ann").apply { cloud = CloudSaveRead.Failed }
        sync(services, InMemoryAchievementStore(state(Achievement.THE_JOURNEY_BEGINS)), settings, cloudSave = SyncCloudSave(CloudSave(records = records("phone")))).reconcile()
        assertTrue(services.cloudWrites.isEmpty())
        assertEquals(null, settings.cloudSavedAt("ann").first())
        assertEquals(listOf(Achievement.THE_JOURNEY_BEGINS.id), services.unlocked)
    }

    @Test
    fun `another device's save written meanwhile is merged in here too`() = runTest {
        val services = SyncServices("ann").apply {
            cloud = CloudSaveRead.Empty
            writtenMeanwhile = CloudSaveCodec.encode(CloudSave(records = records("tablet")))
        }
        val local = SyncCloudSave(CloudSave(records = records("phone")))
        sync(services, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), cloudSave = local).reconcile()
        assertEquals(setOf("phone", "tablet"), local.local.records.map { it.uuidLabel }.toSet())
    }

    @Test
    fun `a different account wipes this device's save data and restores its own`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val local = SyncCloudSave(CloudSave(records = records("ann's game")))
        sync(SyncServices("ann"), InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()

        val bob = SyncServices("bob").apply { cloud = found(CloudSave(records = records("bob's game"))) }
        sync(bob, InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()
        assertEquals(1, local.wipes)
        assertEquals(listOf("bob's game"), local.local.records.map { it.uuidLabel })
        // Bob's save gets nothing of Ann's.
        assertTrue(bob.cloudWrites.isEmpty())
    }

    @Test
    fun `a different account whose save can't be read wipes nothing - and isn't recorded as synced`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val store = InMemoryAchievementStore(state(Achievement.THE_JOURNEY_BEGINS))
        val local = SyncCloudSave(CloudSave(records = records("ann's game")))
        sync(SyncServices("ann", remote = setOf(Achievement.THE_JOURNEY_BEGINS.id)), store, settings, cloudSave = local).reconcile()

        val bob = SyncServices("bob").apply { cloud = CloudSaveRead.Failed }
        assertEquals(0, sync(bob, store, settings, cloudSave = local).reconcile())
        assertEquals(0, local.wipes)
        assertTrue(store.mutableState.value.isUnlocked(Achievement.THE_JOURNEY_BEGINS))
        assertEquals("ann", settings.syncedAccount.first())
        assertTrue(bob.posted.isEmpty() && bob.unlocked.isEmpty())
    }

    @Test
    fun `a newer app's save is merged in here - and never written over`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val newer = CloudSave(version = CloudSaveCodec.VERSION + 1, records = records("tablet"))
        val services = SyncServices("ann").apply { cloud = found(newer) }
        val local = SyncCloudSave(CloudSave(records = records("phone")))
        sync(services, InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()
        assertEquals(setOf("phone", "tablet"), local.local.records.map { it.uuidLabel }.toSet())
        assertTrue(services.cloudWrites.isEmpty())
        assertEquals(null, settings.cloudSavedAt("ann").first())
        // Settling a conflict keeps the newer app's copy whole, too.
        val newerBytes = CloudSaveCodec.encode(newer)
        assertTrue(services.merge!!(CloudSaveCodec.encode(CloudSave(records = records("phone"))), newerBytes).contentEquals(newerBytes))
    }

    @Test
    fun `two copies in conflict are settled as their union - and an unreadable one gives way`() = runTest {
        val services = SyncServices("ann")
        sync(services, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), cloudSave = SyncCloudSave()).reconcile()
        val merge = services.merge!!
        val phone = CloudSaveCodec.encode(CloudSave(records = records("phone")))
        val tablet = CloudSaveCodec.encode(CloudSave(records = records("tablet")))
        assertEquals(setOf("phone", "tablet"), CloudSaveCodec.decode(merge(phone, tablet))?.records?.map { it.uuidLabel }?.toSet())
        assertTrue(merge(phone, "garbage".encodeToByteArray()).contentEquals(phone))
        assertTrue(merge("garbage".encodeToByteArray(), tablet).contentEquals(tablet))
    }

    @Test
    fun `an achievement the merged counters have reached is unlocked quietly - and sent to the service`() = runTest {
        val services = SyncServices("ann").apply { cloud = found(CloudSave(records = records("tablet"))) }
        val store = InMemoryAchievementStore(state(counters = mapOf(AchievementCounter.GAMES_PLAYED to Achievement.SEASONED.target)))
        sync(services, store, OnlineSettingsRepository(InMemoryPreferences()), cloudSave = SyncCloudSave()).reconcile()
        assertEquals(now, store.mutableState.value.unlockedAt[Achievement.SEASONED])
        assertTrue(Achievement.SEASONED.id in services.unlocked)
    }

    @Test
    fun `the service unreachable is reported - and cleared once a sync gets through or on signing out`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val services = SyncServices("ann").apply { cloud = CloudSaveRead.Failed }
        val sync = sync(services, InMemoryAchievementStore(state()), settings, cloudSave = SyncCloudSave())
        sync.reconcile()
        assertTrue(sync.unreachable.value)
        services.cloud = CloudSaveRead.Empty
        sync.reconcile()
        assertFalse(sync.unreachable.value)
        services.remote = null
        sync.reconcile()
        assertTrue(sync.unreachable.value)
        services.mutableState.value = GameServicesState.SignedOut()
        sync.reconcile()
        assertFalse(sync.unreachable.value)
    }

    @Test
    fun `a save the service wouldn't take is reported as unreachable`() = runTest {
        val services = object : GameServices by SyncServices("ann") {
            override suspend fun readCloudSave(merge: (local: ByteArray, remote: ByteArray) -> ByteArray): CloudSaveRead = CloudSaveRead.Empty
            override suspend fun writeCloudSave(data: ByteArray, merge: (local: ByteArray, remote: ByteArray) -> ByteArray): ByteArray? = null
        }
        val sync = OnlineSync(services, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), SyncWins()::best, SyncCloudSave(CloudSave(records = records("phone"))), now = { now })
        sync.reconcile()
        assertTrue(sync.unreachable.value)
    }

    @Test
    fun `a sync says which step it is on - of how many - and nothing once it ends`() = runTest {
        val services = SyncServices("ann").apply { cloud = found(CloudSave(records = records("tablet"))) }
        val wins = SyncWins(Win(GameMode.CLASSIC, 4, 38, 20L))
        // This device has a game the save lacks, so there is something to upload.
        val sync = sync(services, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), wins = wins, cloudSave = SyncCloudSave(CloudSave(records = records("phone"))))
        services.syncProgress = { sync.progress.value }
        sync.reconcile(showProgress = true)
        assertEquals<List<Pair<String, SyncProgress?>>>(
            listOf(
                "readCloudSave" to SyncProgress(SyncStep.DOWNLOADING, 1, 7),
                "writeCloudSave" to SyncProgress(SyncStep.UPLOADING, 6, 7),
                "submitScore" to SyncProgress(SyncStep.LEADERBOARDS, 7, 7),
            ),
            services.progressSeen,
        )
        assertEquals(null, sync.progress.value)
    }

    @Test
    fun `with no cloud save - a sync has only its own four steps`() = runTest {
        val services = SyncServices("ann")
        val sync = sync(services, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), wins = SyncWins(Win(GameMode.CLASSIC, 4, 38, 20L)))
        services.syncProgress = { sync.progress.value }
        sync.reconcile(showProgress = true)
        assertEquals<List<Pair<String, SyncProgress?>>>(listOf("submitScore" to SyncProgress(SyncStep.LEADERBOARDS, 4, 4)), services.progressSeen)
    }

    @Test
    fun `signed out - no sync is shown`() = runTest {
        val sync = sync(SyncServices(account = null), InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), cloudSave = SyncCloudSave())
        sync.reconcile()
        assertEquals(null, sync.progress.value)
    }

    @Test
    fun `a quiet sync - not a sign-in's - shows no progress at all`() = runTest {
        val services = SyncServices("ann").apply { cloud = found(CloudSave(records = records("tablet"))) }
        val sync = sync(services, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), wins = SyncWins(Win(GameMode.CLASSIC, 4, 38, 20L)), cloudSave = SyncCloudSave())
        services.syncProgress = { sync.progress.value }
        sync.reconcile()
        assertTrue(services.progressSeen.all { it.second == null })
    }

    @Test
    fun `the save is merged settings first - then the game in progress - achievements - and records`() = runTest {
        val local = SyncCloudSave()
        val services = SyncServices("ann").apply { cloud = found(CloudSave(records = records("tablet"))) }
        sync(services, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), cloudSave = local).reconcile()
        assertEquals(listOf("settings", "game", "achievements", "records"), local.merged)
    }

    @Test
    fun `another account's wipe comes before any of its save is merged in`() = runTest {
        val settings = OnlineSettingsRepository(InMemoryPreferences())
        val local = SyncCloudSave(CloudSave(records = records("ann's game")))
        sync(SyncServices("ann"), InMemoryAchievementStore(state()), settings, cloudSave = local).reconcile()
        local.merged.clear()
        val bob = SyncServices("bob").apply { cloud = found(CloudSave(records = records("bob's game"))) }
        sync(bob, InMemoryAchievementStore(state()), settings, cloudSave = SyncCloudSaveOrder(local)).reconcile()
        assertEquals(listOf("wipe", "settings", "game", "achievements", "records"), local.merged)
    }

    @Test
    fun `a sign-in's sync marks its account synced when it ends - even when it couldn't get through - a quiet one doesn't`() = runTest {
        val services = SyncServices("ann", remote = null)
        val sync = sync(services, InMemoryAchievementStore(state()), OnlineSettingsRepository(InMemoryPreferences()), cloudSave = SyncCloudSave())
        sync.reconcile()
        assertEquals(null, sync.signInSynced.value)
        sync.reconcile(showProgress = true)
        assertEquals("ann", sync.signInSynced.value)
        sync.forgetSignInSync()
        assertEquals(null, sync.signInSynced.value)
    }
}

/** [inner], noting its wipe in [SyncCloudSave.merged] too, so its place in the order shows. */
private class SyncCloudSaveOrder(private val inner: SyncCloudSave) : CloudSaveStore by inner {
    override suspend fun wipe() {
        inner.merged += "wipe"
        inner.wipe()
    }
}
