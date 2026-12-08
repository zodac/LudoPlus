package net.zodac.ludoplus.data.records

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.first

/** When the game records were last reset ([GameRecordRepository.resetAt]): 0 if they never have been. */
interface RecordsResetStore {

    suspend fun resetAt(): Long

    suspend fun setResetAt(epochMillis: Long)
}

/** [RecordsResetStore] in a preferences file: the settings file ([net.zodac.ludoplus.data.PreferencesFile.SETTINGS]). */
class PreferencesRecordsResetStore(private val dataStore: DataStore<Preferences>) : RecordsResetStore {

    override suspend fun resetAt(): Long = dataStore.data.first()[RESET_AT_KEY] ?: 0

    override suspend fun setResetAt(epochMillis: Long) {
        dataStore.edit { if (epochMillis > 0) it[RESET_AT_KEY] = epochMillis else it.remove(RESET_AT_KEY) }
    }

    private companion object {
        /** Permanent: a stored preference key. */
        val RESET_AT_KEY = longPreferencesKey("records_reset_at")
    }
}

/** [RecordsResetStore] in memory, for a test. */
class InMemoryRecordsResetStore(private var resetAt: Long = 0) : RecordsResetStore {

    override suspend fun resetAt(): Long = resetAt

    override suspend fun setResetAt(epochMillis: Long) {
        resetAt = epochMillis
    }
}
