package net.zodac.ludoplus.online

import net.zodac.ludoplus.data.achievements.AchievementStore
import net.zodac.ludoplus.data.achievements.AchievementsRepository
import net.zodac.ludoplus.data.game.InProgressGameRepository
import net.zodac.ludoplus.data.records.GameRecordRepository
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.game.AchievementEngine
import net.zodac.ludoplus.model.AchievementCounter
import okio.ByteString.Companion.encodeUtf8

/**
 * This device's side of a [CloudSave]: read it whole, or merge a save into it store by store. Each merge follows
 * [CloudSaveMerge]'s rules, so nothing here is lost.
 */
interface CloudSaveStore {

    /** Everything on this device that a [CloudSave] holds. */
    suspend fun snapshot(): CloudSave

    /**
     * What changes whenever [snapshot] would, for comparing: the same stamp twice, in one launch or two, means nothing has
     * changed between them. It may be far cheaper to read than the [snapshot].
     */
    suspend fun changeStamp(): String = digest(CloudSaveCodec.canonicalText(snapshot()))

    suspend fun mergeSettings(save: CloudSave)

    suspend fun mergeGame(save: CloudSave)

    suspend fun mergeAchievements(save: CloudSave)

    suspend fun mergeRecords(save: CloudSave)

    /**
     * Wipes everything a [CloudSave] holds but the achievements ([AchievementStore.resetAll] is theirs), as on a new
     * device, ready for another account's save.
     */
    suspend fun wipe()
}

/** [CloudSaveStore] over the app's own repositories. */
class LocalCloudSave(
    private val achievements: AchievementsRepository,
    private val records: GameRecordRepository,
    private val settings: SettingsRepository,
    private val inProgressGame: InProgressGameRepository,
) : CloudSaveStore {

    override suspend fun snapshot(): CloudSave = withoutRecords().copy(records = records.cloudRecords(), recordsResetAt = records.resetAt())

    /**
     * The [snapshot] but for the records and their reset, which aren't read, every row of them, just to see that none has changed, and
     * the time played, which moves every few minutes: it goes with the next save that has something else to send.
     */
    override suspend fun changeStamp(): String {
        val save = withoutRecords().let { save ->
            save.copy(achievements = save.achievements.copy(deviceCounters = save.achievements.deviceCounters.mapValues { (_, counters) -> counters - AchievementCounter.PLAY_SECONDS.id }))
        }
        return digest("${records.fingerprint()}\n${CloudSaveCodec.canonicalText(save)}")
    }

    private suspend fun withoutRecords() = CloudSave(
        achievements = achievements.cloudAchievements(),
        settings = settings.cloudSettings(),
        inProgressGame = inProgressGame.cloudGame(),
    )

    override suspend fun mergeSettings(save: CloudSave) = settings.mergeCloud(save.settings)

    override suspend fun mergeGame(save: CloudSave) = inProgressGame.mergeCloud(save.inProgressGame)

    // Under the store's lock, so no game reads the counters before this and writes them after.
    override suspend fun mergeAchievements(save: CloudSave) = achievements.locked { achievements.mergeCloud(save.achievements) }

    override suspend fun mergeRecords(save: CloudSave) = records.mergeCloud(save.records, save.recordsResetAt)

    override suspend fun wipe() {
        records.wipe()
        settings.wipeSynced()
        inProgressGame.wipe()
    }
}

/** [text]'s SHA-256, in hex: short enough to keep on disk. */
private fun digest(text: String): String = text.encodeUtf8().sha256().hex()

/**
 * The parts of a merge, in the order every merge takes them: a progress file's ([ProgressTransfer], [ImportStep.merge]),
 * and from Play Games a cloud save's. Each flow's own steps name these, so both show the same.
 */
enum class MergeStep {
    SETTINGS,
    GAME,
    ACHIEVEMENTS,
    RECORDS,
}

/** All of [save] merged in, in [MergeStep]'s order, telling [onStep] each part as it starts. */
suspend fun CloudSaveStore.merge(save: CloudSave, onStep: (MergeStep) -> Unit = {}) {
    for (step in MergeStep.entries) {
        onStep(step)
        mergePart(step, save)
    }
}

/** The one [step] of [save] merged in. */
suspend fun CloudSaveStore.mergePart(step: MergeStep, save: CloudSave) = when (step) {
    MergeStep.SETTINGS -> mergeSettings(save)
    MergeStep.GAME -> mergeGame(save)
    MergeStep.ACHIEVEMENTS -> mergeAchievements(save)
    MergeStep.RECORDS -> mergeRecords(save)
}

/**
 * Records, quietly, every achievement the merged counters have reached ([AchievementEngine.evaluateProgress]): another
 * device's counts can carry one past a target neither reached alone. After every merge.
 */
suspend fun AchievementStore.unlockReachedTargets(now: Long) = locked {
    val update = AchievementEngine.evaluateProgress(current(), now)
    record(update.unlockedAt(), emptyMap())
}
