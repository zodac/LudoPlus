package net.zodac.ludoplus.data.settings

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.zodac.ludoplus.data.InMemoryPreferences

/** The saved "Captures" animation. */
class CaptureAnimationSettingTest {

    // The saved name, written by hand: what's on a phone already must keep reading back.
    private val captureAnimationKey = stringPreferencesKey("capture_animation")

    @Test
    fun `captures default to Bounce - a saved choice reads back - and an unknown one is the default`() = runTest {
        fun fresh() = InMemoryPreferences().let { it to SettingsRepository(it) }

        // Nothing saved is the default: thrown back to the yard, as before the setting.
        assertEquals(CaptureAnimation.BOUNCE, fresh().second.captureAnimation.first())

        // A saved choice reads back.
        val (_, savedRepository) = fresh()
        savedRepository.setCaptureAnimation(CaptureAnimation.REWIND)
        assertEquals(CaptureAnimation.REWIND, savedRepository.captureAnimation.first())

        // An unknown saved choice reads as the default.
        val (unknownStore, unknownRepository) = fresh()
        unknownStore.edit { it[captureAnimationKey] = "SPIN" }
        assertEquals(CaptureAnimation.BOUNCE, unknownRepository.captureAnimation.first())
    }

    @Test
    fun `the choice is no part of the Animations level - and picking a level leaves it be`() = runTest {
        val repository = SettingsRepository(InMemoryPreferences())
        repository.setAnimationLevel(AnimationLevel.HIGH)
        repository.setCaptureAnimation(CaptureAnimation.REWIND)
        assertEquals(AnimationLevel.HIGH, AnimationLevel.matching(repository.motionSettings.first()))
        repository.setAnimationLevel(AnimationLevel.LOW)
        assertEquals(CaptureAnimation.REWIND, repository.captureAnimation.first())
        // This device's, as the Orientation and the Animations level are: never in the cloud save.
        assertFalse("capture_animation" in repository.cloudSettings().keys)
    }
}
