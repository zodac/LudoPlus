package net.zodac.ludoplus.device

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.widget.Toast
import androidx.annotation.RawRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import net.zodac.ludoplus.R
import net.zodac.ludoplus.data.settings.ScreenOrientation
import net.zodac.ludoplus.platform.Accelerometer
import net.zodac.ludoplus.platform.HapticsPlayer
import net.zodac.ludoplus.platform.LicenceReports
import net.zodac.ludoplus.platform.PlatformServices
import net.zodac.ludoplus.platform.ProgressFiles
import net.zodac.ludoplus.platform.SoundPlayer
import net.zodac.ludoplus.platform.LicenceScroll
import net.zodac.ludoplus.platform.LicenseReport
import net.zodac.ludoplus.platform.SelectionClearer

/**
 * [PlatformServices] for Android. Holds the application context, never an Activity's: sound
 * players and sensors can outlive any single Activity instance across a configuration change.
 */
class AndroidPlatformServices(context: Context, override val progressFiles: ProgressFiles? = null) : PlatformServices {

    private val appContext = context.applicationContext

    override fun createSoundPlayer(): SoundPlayer = AndroidSoundPlayer(appContext)

    override fun createHapticsPlayer(): HapticsPlayer = AndroidHapticsPlayer(appContext)

    override fun createAccelerometer(): Accelerometer? = AndroidAccelerometer.create(appContext)

    /**
     * True while the system's animation scale is 0 - what "Remove animations" (Settings > Accessibility)
     * and the developer option of the same name set. Watched, so flipping it with the app open
     * takes effect without a restart.
     */
    override fun reduceMotion(): Flow<Boolean> = callbackFlow {
        val resolver = appContext.contentResolver
        fun read() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(read())
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        trySend(read())
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.distinctUntilChanged()

    /** Caps the frame clock `MainActivity` gives its window's recomposer, which also asks the screen for 60Hz - see [CappedFrameClock]. */
    override fun capFrameRate(maxFramesPerSecond: Int?) {
        CappedFrameClock.maxFramesPerSecond = maxFramesPerSecond
    }

    /** Asks `MainActivity` to lock its window to [orientation] - see [OrientationLock]. */
    override fun lockOrientation(orientation: ScreenOrientation) {
        OrientationLock.requested.value = orientation
    }

    private var transientMessage: Toast? = null

    /** Replaces the one still showing, so a run of messages (the version taps) doesn't queue up behind each other. */
    // The density the device ships at, before the display size setting changes it.
    override val defaultDensity: Float
        get() = DisplayMetrics.DENSITY_DEVICE_STABLE.toFloat() / DisplayMetrics.DENSITY_DEFAULT

    override fun showTransientMessage(message: String) {
        transientMessage?.cancel()
        transientMessage = Toast.makeText(appContext, message, Toast.LENGTH_SHORT).also { it.show() }
    }

    /** Android's share sheet, started from the application (so as a new task), never failing: no app to share to is a no-op. */
    override fun shareText(text: String, title: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        val chooser = Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val _ = runCatching { appContext.startActivity(chooser) }
    }

    /** Both generated into res/raw by the build - see the "Open-source licenses" section of app/android/build.gradle.kts. */
    override suspend fun loadLicenceReports(): LicenceReports = withContext(Dispatchers.IO) {
        LicenceReports(librariesJson = readRaw(R.raw.aboutlibraries), noticesJson = readRaw(R.raw.third_party_notices))
    }

    override fun createSelectionClearer(): SelectionClearer = TextViewSelectionClearer()

    @Composable
    override fun LicenceDocument(report: LicenseReport, scroll: LicenceScroll, modifier: Modifier) =
        TextViewLicenceDocument(report, scroll, modifier)

    private fun readRaw(@RawRes id: Int): String = appContext.resources.openRawResource(id).bufferedReader().use { it.readText() }
}
