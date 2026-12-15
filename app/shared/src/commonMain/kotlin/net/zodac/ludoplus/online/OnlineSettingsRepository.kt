package net.zodac.ludoplus.online

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * What this device has done with the online service, in a file of its own ([net.zodac.ludoplus.data.PreferencesFile.ONLINE]),
 * never in the cloud save: which account it last synced with, how far each account's leaderboards have been sent wins,
 * and when each account's cloud save last matched it.
 */
class OnlineSettingsRepository(private val dataStore: DataStore<Preferences>) {

    /**
     * The account ([OnlineAccount.accountKey], a hash) this device last synced with, or null if it never has. A
     * different one signing in replaces the device's synced progress with its own, so accounts' data never mix.
     */
    val syncedAccount: Flow<String?> = dataStore.data.map { it[SYNCED_ACCOUNT_KEY] }

    suspend fun setSyncedAccount(accountKey: String) {
        dataStore.edit { it[SYNCED_ACCOUNT_KEY] = accountKey }
    }

    /**
     * When the newest game considered for [accountKey]'s leaderboard [leaderboardKey] ended
     * ([net.zodac.ludoplus.data.records.GameResult.endedAtEpochMillis]), or null if that account has had none from this
     * device. Kept per account, so each one gets this device's best wins once, whichever signed in last.
     */
    suspend fun winsPostedThrough(accountKey: String, leaderboardKey: String): Long? =
        dataStore.data.first()[winsPostedKey(accountKey, leaderboardKey)]

    suspend fun setWinsPostedThrough(accountKey: String, leaderboardKey: String, epochMillis: Long) {
        dataStore.edit { it[winsPostedKey(accountKey, leaderboardKey)] = epochMillis }
    }

    /** When [accountKey]'s cloud save last matched this device ("Saved"), or null if it never has. */
    fun cloudSavedAt(accountKey: String): Flow<Long?> = dataStore.data.map { it[cloudSavedKey(accountKey)] }

    suspend fun setCloudSavedAt(accountKey: String, epochMillis: Long) {
        dataStore.edit { it[cloudSavedKey(accountKey)] = epochMillis }
    }

    /**
     * Where the last sync left the cloud save and this device ([CloudSynced]), or null if no sync has, or one for another
     * account has since wiped this device. Kept on disk, so a launch with nothing new on either side neither reads the
     * save nor writes it.
     */
    suspend fun cloudSynced(): CloudSynced? {
        val prefs = dataStore.data.first()
        return CloudSynced(
            accountKey = prefs[CLOUD_SYNCED_ACCOUNT_KEY] ?: return null,
            saveHash = prefs[CLOUD_SYNCED_SAVE_KEY] ?: return null,
            stamp = prefs[CLOUD_SYNCED_STAMP_KEY] ?: return null,
        )
    }

    suspend fun setCloudSynced(synced: CloudSynced?) {
        dataStore.edit {
            if (synced == null) {
                it -= CLOUD_SYNCED_ACCOUNT_KEY
                it -= CLOUD_SYNCED_SAVE_KEY
                it -= CLOUD_SYNCED_STAMP_KEY
            } else {
                it[CLOUD_SYNCED_ACCOUNT_KEY] = synced.accountKey
                it[CLOUD_SYNCED_SAVE_KEY] = synced.saveHash
                it[CLOUD_SYNCED_STAMP_KEY] = synced.stamp
            }
        }
    }

    private companion object {
        /** Permanent: stored preference keys. */
        val CLOUD_SYNCED_ACCOUNT_KEY = stringPreferencesKey("cloud_synced_account")
        val CLOUD_SYNCED_SAVE_KEY = stringPreferencesKey("cloud_synced_save")
        val CLOUD_SYNCED_STAMP_KEY = stringPreferencesKey("cloud_synced_stamp")

        fun cloudSavedKey(accountKey: String) = longPreferencesKey("cloud_saved:$accountKey")

        fun winsPostedKey(accountKey: String, leaderboardKey: String) = longPreferencesKey("wins_posted:$accountKey:$leaderboardKey")

        val SYNCED_ACCOUNT_KEY = stringPreferencesKey("synced_account")
    }
}

/**
 * A cloud save's contents in [accountKey], as their SHA-256 in hex ([saveHash]), and this device's
 * [CloudSaveStore.changeStamp] as it was read for them.
 */
data class CloudSynced(val accountKey: String, val saveHash: String, val stamp: String)
