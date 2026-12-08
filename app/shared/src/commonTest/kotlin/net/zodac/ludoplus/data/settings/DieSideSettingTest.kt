package net.zodac.ludoplus.data.settings

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.zodac.ludoplus.data.InMemoryPreferences

/** The saved "Die side". */
class DieSideSettingTest {

    // The saved name, written by hand: what's on a phone already must keep reading back.
    private val dieSideKey = stringPreferencesKey("die_side")

    @Test
    fun `the die side defaults to Left - a saved choice reads back - and an unknown one is the default`() = runTest {
        fun fresh() = InMemoryPreferences().let { it to SettingsRepository(it) }

        assertEquals(DieSide.LEFT, fresh().second.dieSide.first())

        val (_, savedRepository) = fresh()
        savedRepository.setDieSide(DieSide.RIGHT)
        assertEquals(DieSide.RIGHT, savedRepository.dieSide.first())

        val (unknownStore, unknownRepository) = fresh()
        unknownStore.edit { it[dieSideKey] = "MIDDLE" }
        assertEquals(DieSide.LEFT, unknownRepository.dieSide.first())
    }

    @Test
    fun `the die side goes in the cloud save - and another device takes it`() = runTest {
        val repository = SettingsRepository(InMemoryPreferences())
        repository.setDieSide(DieSide.RIGHT)
        val save = repository.cloudSettings()
        assertEquals(SettingValue.Text("RIGHT"), save["die_side"]?.value)
        val other = SettingsRepository(InMemoryPreferences())
        other.mergeCloud(save)
        assertEquals(DieSide.RIGHT, other.dieSide.first())
    }
}
