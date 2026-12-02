@file:OptIn(ExperimentalAtomicApi::class)

package net.zodac.ludoplus.ui.game

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import net.zodac.ludoplus.platform.LocalPlatformServices
import net.zodac.ludoplus.platform.SoundEffect
import net.zodac.ludoplus.platform.SoundPlayer
import net.zodac.ludoplus.ui.common.delayWhileResumed

/** Quieter than the die's landing: a step sounds on every square a pawn moves, so full volume would be a clatter. */
private const val STEP_VOLUME = 0.5f

/**
 * The game's sound effects - the die landing, a pawn's steps, a capture, a pawn home, and the end-of-game fanfare - played through
 * the platform's [SoundPlayer]. [release] tears the player down when nothing needs it any more - see
 * [rememberAppSoundEffects], which owns that lifecycle for the whole app.
 */
class SoundEffects(createPlayer: () -> SoundPlayer) {

    /** Built (and its clips decoded) by [load], or else on the first sound actually played, so a session with
     * sound off never pays for it - and one where it's switched on mid-game loads it then. */
    private val player by lazy(createPlayer)

    @Volatile
    private var playerCreated = false

    /** Set by [release]: nothing is built or played after it. */
    @Volatile
    private var released = false

    /** Whether the player has been released: once only, by whichever of [release] and a [load] under way sees the other. */
    private val playerReleased = AtomicBoolean(false)

    /** Follows the Settings screen's "Sound effects" switch, set once by [rememberAppSoundEffects] - every play
     * call below returns before touching the player while this is false, since the setting can flip mid-session
     * without recreating this instance. */
    var enabled: Boolean = true

    private fun playSound(effect: SoundEffect, volume: Float) {
        if (!enabled || released) return
        playerCreated = true
        player.play(effect, volume)
    }

    /**
     * Builds the player and starts decoding its clips ahead of the first sound. Safe off the main thread, and alongside
     * [release]: a player built as it's released is released too.
     */
    fun load() {
        if (released) return
        player
        playerCreated = true
        if (released) releasePlayer()
    }

    fun playDieLanding() = playSound(SoundEffect.DIE_LANDING, 1f)

    fun playStep() = playSound(SoundEffect.PAWN_STEP, STEP_VOLUME)

    fun playCapture() = playSound(SoundEffect.CAPTURE, 1f)

    fun playHome() = playSound(SoundEffect.PAWN_HOME, 1f)

    fun playCelebration() = playSound(SoundEffect.CELEBRATION, 1f)

    /** Holds a clip still playing (the fanfare, say) while the app is in the background; [resume] carries on. */
    fun pause() {
        if (playerCreated && !released) player.pause()
    }

    fun resume() {
        if (playerCreated && !released) player.resume()
    }

    fun release() {
        released = true
        if (playerCreated) releasePlayer()
    }

    private fun releasePlayer() {
        if (playerReleased.compareAndSet(expectedValue = false, newValue = true)) player.release()
    }
}

/** How long after launch, with the app in front, the app's [SoundEffects] are loaded - once the menu has settled. */
private const val SOUND_LOAD_DELAY_MILLIS = 1000L

/** The app's one [SoundEffects] - see [rememberAppSoundEffects] - or null outside the app (a lone screen in a test). */
val LocalSoundEffects = staticCompositionLocalOf<SoundEffects?> { null }

/**
 * The [SoundEffects] every screen plays through: the app's one ([LocalSoundEffects]), so its clips are
 * decoded once rather than on each game's first roll and again for its fanfare. Outside the app, one of
 * its own, scoped to the current composition and released when it leaves.
 */
@Composable
fun rememberSoundEffects(): SoundEffects = LocalSoundEffects.current ?: rememberScopedSoundEffects()

/**
 * The app's one [SoundEffects], for [LocalSoundEffects]: loaded off the main thread a moment after
 * launch when [soundEnabled] says sound is on (otherwise on its first sound), held while the app is in the
 * background and released when the app leaves composition. It follows [soundEnabled] from then on, so no screen sets it.
 */
@Composable
fun rememberAppSoundEffects(soundEnabled: Flow<Boolean>): SoundEffects {
    val soundEffects = rememberScopedSoundEffects()
    // Silent until the setting has been read.
    // Read here, not in the effect: a read inside it wouldn't run it again when the setting changes.
    val enabled = soundEnabled.collectAsStateWithLifecycle(initialValue = false).value
    SideEffect { soundEffects.enabled = enabled }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(soundEffects) {
        lifecycle.delayWhileResumed(SOUND_LOAD_DELAY_MILLIS)
        if (soundEnabled.first()) withContext(Dispatchers.Default) { soundEffects.load() }
    }
    return soundEffects
}

/** A [SoundEffects] scoped to the current composition - loaded once and released when it leaves,
 * so a screen recomposing doesn't reload the clips or leak a player behind it. */
@Composable
private fun rememberScopedSoundEffects(): SoundEffects {
    val platform = LocalPlatformServices.current
    val soundEffects = remember(platform) { SoundEffects(platform::createSoundPlayer) }
    // Nothing sounds in the background: a clip under way is held, and carries on when the app is back.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { soundEffects.pause() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { soundEffects.resume() }
    DisposableEffect(soundEffects) { onDispose { soundEffects.release() } }
    return soundEffects
}
