package net.zodac.ludoplus.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import net.zodac.ludoplus.data.settings.ScreenOrientation

/**
 * What the shared game and UI need from the device underneath them - sound, vibration, the
 * accelerometer, short transient messages and the Licences page's data and text view - and nothing
 * else. Each platform implements it once
 * (on Android, `AndroidPlatformServices` in the app module), and the root composable provides it
 * through [LocalPlatformServices]. Everything that *can* be written once, including the logic that
 * decides when to play a sound or what counts as a shake, stays out of here - an implementation
 * only moves bytes to and from the hardware.
 */
interface PlatformServices {

    /** A fresh player with every [SoundEffect] loaded - the caller [SoundPlayer.release]s it. */
    fun createSoundPlayer(): SoundPlayer

    fun createHapticsPlayer(): HapticsPlayer

    /** Null on hardware with no accelerometer - shake-to-roll then simply never fires. */
    fun createAccelerometer(): Accelerometer?

    /**
     * Whether the system is asking for less motion, and every change to that while the app runs. A
     * platform that can't tell says false - see [net.zodac.ludoplus.ui.common.LocalReduceMotion] for
     * what it changes.
     */
    fun reduceMotion(): Flow<Boolean> = flowOf(false)

    /**
     * The most animation frames a second to draw, or null for as many as the screen shows - from the player's
     * motion settings (`MotionSettings.maxFramesPerSecond`: the fastest group's rate). A platform that can't cap them ignores this.
     */
    fun capFrameRate(maxFramesPerSecond: Int?) {}

    /** Turns the app with the device, or keeps it in one orientation - the player's "Orientation" setting. A platform that can't lock it ignores this. */
    fun lockOrientation(orientation: ScreenOrientation) {}

    /**
     * The device's own pixels to a dp, before the player's display size setting: a larger display size draws more pixels
     * to a dp than this ([isDisplayZoomed]). Null on a platform that can't tell, taken as no larger display size.
     */
    val defaultDensity: Float? get() = null

    /**
     * Where the player keeps progress files ([net.zodac.ludoplus.online.ProgressFileCodec]): null in a build without them,
     * which hides Settings' card for them. On Android, the github app's alone (`.claude/DESIGN.md`, "Distribution").
     */
    val progressFiles: ProgressFiles? get() = null

    /** A short message that shows for a moment and needs no response - each platform's own (a toast, on Android). */
    fun showTransientMessage(message: String)

    /** Offers [text] to the platform's other apps (Android's share sheet, titled [title]); nothing where there's no way to. */
    fun shareText(text: String, title: String) {}

    /** The build-generated open-source licence reports the Licences dialog lists - see [LicenceReports]. */
    suspend fun loadLicenceReports(): LicenceReports

    /** A fresh [SelectionClearer] for one Licences dialog, matched to what [LicenceDocument] draws. */
    fun createSelectionClearer(): SelectionClearer

    /**
     * The licence report as a scrollable column of cards, each selectable on its own, with tappable
     * links and "Show licence text" toggles. Platform-specific because text selection is: see
     * TextViewLicenceDocument in :app:android for why Android's are platform TextViews rather than
     * Compose text. It keeps [scroll] up to date, and scrolls when asked through it, so the dialog
     * can draw the app's own scrollbar beside it rather than the document drawing one of its own.
     */
    @Composable
    fun LicenceDocument(report: LicenseReport, scroll: LicenceScroll, modifier: Modifier)
}

/**
 * The two reports the Licences dialog is built from, as each platform's build generated them: the
 * AboutLibraries library list and the collected Apache-2.0 NOTICE files (see the "Open-source
 * licenses" section of app/android/build.gradle.kts).
 */
class LicenceReports(val librariesJson: String, val noticesJson: String) {
    companion object {
        /** Nothing to list - for a platform whose build doesn't generate the reports yet. */
        val EMPTY = LicenceReports(librariesJson = """{"libraries":[],"licenses":{}}""", noticesJson = "{}")
    }
}

val LocalPlatformServices = staticCompositionLocalOf<PlatformServices> {
    error("No PlatformServices provided - the root composable provides one for the platform it runs on")
}

/** Every sound the game makes. Each platform maps these to its own copy of the clips. */
enum class SoundEffect {
    /** The die landing on the board. */
    DIE_LANDING,

    /** A pawn's step onto a square, once for each square it moves. */
    PAWN_STEP,

    /** A pawn landing on an opponent's and sending it back to its yard. */
    CAPTURE,

    /** A pawn reaching home. */
    PAWN_HOME,

    /** The winner's fanfare. */
    CELEBRATION,
}

interface SoundPlayer {

    /** Plays [effect] at [volume] (0-1). A clip still loading plays as soon as it's ready. */
    fun play(effect: SoundEffect, volume: Float)

    /** Holds every clip still playing where it is, for the app going to the background - [resume] carries on. */
    fun pause() = Unit

    /** Carries on the clips [pause] held. */
    fun resume() = Unit

    fun release()
}

/** Every vibration the game makes - named for what it accompanies, so each platform can pick the
 * closest thing its own haptics offer rather than all of them sharing one amplitude. [millis] is how
 * long it lasts on a platform that times its own vibrations; one with fixed taps ignores it. */
enum class HapticEffect(val millis: Long) {
    /** A pawn being picked or its pick taken back: slightly shorter than the select/deselect sound clips, so the buzz
     * resolves just before the click finishes. */
    SELECT_TICK(150L),

    /** A pawn captured and sent back to its yard. */
    CAPTURE_BUZZ(336L),
}

interface HapticsPlayer {
    fun play(effect: HapticEffect)

    /** Stops a vibration under way, for the app going to the background. */
    fun cancel() = Unit
}

/**
 * Raw accelerometer readings, gravity included, in m/s² along the screen's axes as it's currently
 * turned - x to its right, y to its top, z out of it towards the viewer - so a reading means the
 * same on screen whichever way round the app is displayed. At rest, the axis pointing up reads
 * +9.81 (Android's convention: the reaction to gravity, not gravity itself). Shake detection only
 * uses the size of the motion; the googly-eyed logo dice (see DieMotion.feel) need the direction.
 *
 * The rate is a request, not a promise - a platform may deliver readings more often - and every
 * reading wakes the app, so a caller asks for no more than it needs (see ShakeDetector's idle rate).
 */
interface Accelerometer {

    /** Starts delivering readings, about [samplesPerSecond] a second. */
    fun start(samplesPerSecond: Int = DEFAULT_SAMPLES_PER_SECOND, onSample: (x: Float, y: Float, z: Float) -> Unit)

    /** Changes the rate of readings already being delivered; does nothing while stopped. */
    fun setSamplesPerSecond(samplesPerSecond: Int)

    fun stop()

    companion object {
        /** About every 20ms - smooth enough for the googly dice, and what shake detection is tuned for. */
        const val DEFAULT_SAMPLES_PER_SECOND = 50
    }
}

/** Whether [density] - a screen's pixels to a dp - is the player's larger display size: more than [PlatformServices.defaultDensity]. */
fun PlatformServices.isDisplayZoomed(density: Float): Boolean = defaultDensity?.let { density > it * DISPLAY_ZOOM_TOLERANCE } ?: false

// A hair over the default, so a rounding of the device's own density isn't taken for a larger display size.
private const val DISPLAY_ZOOM_TOLERANCE = 1.01f
