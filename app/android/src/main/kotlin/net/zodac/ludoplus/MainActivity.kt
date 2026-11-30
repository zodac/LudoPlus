package net.zodac.ludoplus

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.compositionContext
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import net.zodac.ludoplus.device.AndroidAppContainer
import net.zodac.ludoplus.device.AndroidPlatformServices
import net.zodac.ludoplus.device.CappedFrameClock
import net.zodac.ludoplus.device.OrientationLock
import net.zodac.ludoplus.device.activityOrientation
import net.zodac.ludoplus.device.preferRefreshRateFor
import net.zodac.ludoplus.ui.LudoPlusApp
import net.zodac.ludoplus.ui.common.ScreenIdle
import net.zodac.ludoplus.ui.common.stringsLanguageConfiguration

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        // On a phone whose language the app has no translation for, the whole Activity runs in the language the strings
        // fell back to (English): Android's own text and the layout direction too, not just the app's words.
        stringsLanguageConfiguration()?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Draws behind the system bars, which is the platform default from Android 15 (targetSdk
        // 35) onwards rather than an opt-in: screens handle the insets themselves, via Scaffold or
        // windowInsetsPadding, so the backdrop runs edge to edge under a transparent status bar.
        // Not androidx's edge-to-edge helper: it calls Window's APIs deprecated by Android 15. The
        // bars' colours, contrast, and the cutout are in the window theme (themes.xml).
        WindowCompat.setDecorFitsSystemWindows(window, false)
        super.onCreate(savedInstanceState)
        val container = AndroidAppContainer.get(this)
        val platform = AndroidPlatformServices(this, Distribution.progressFiles(this))
        val gameServices = Distribution.gameServices(this)
        val store = Distribution.store(this)
        val ads = Distribution.ads(this)
        val netplay = Distribution.netplay(this)
        // The window's recomposer, built as Compose would build it itself, but on a frame clock that can be capped
        // for the player's "Animations" level - see CappedFrameClock. setContent's ComposeView finds it on the
        // decor view, its parent, and composes with it instead of making its own. Its effects run under screenIdle, which
        // freezes infinite animations on a screen nobody's touching.
        val screenIdle = ScreenIdle()
        if (useCappedFrameClock) {
            val ui = AndroidUiDispatcher.CurrentThread
            val frameClock = CappedFrameClock(checkNotNull(ui[MonotonicFrameClock]) { "The UI dispatcher has no frame clock" })
            window.decorView.compositionContext = window.decorView.createLifecycleAwareWindowRecomposer(ui + frameClock + screenIdle, lifecycle)
        }
        // And a capped level asks the screen for 60Hz where it can drop to it, rather than only skipping its refreshes.
        lifecycleScope.launch {
            CappedFrameClock.maxFramesPerSecondChanges.collect { window.preferRefreshRateFor(it) }
        }
        // The player's "Orientation" setting.
        lifecycleScope.launch {
            OrientationLock.changes.collect { requestedOrientation = it.activityOrientation }
        }
        setContent {
            LudoPlusApp(container = container, platform = platform, gameServices = gameServices, store = store, ads = ads, netplay = netplay, screenIdle = screenIdle)
        }
    }

    companion object {
        /**
         * Off only in a test driving this Activity through a Compose test rule: the rule installs its own window
         * recomposer, on its own test clock (through `WindowRecomposerPolicy`), which one set here would bypass -
         * the test's clock would then never move the app.
         */
        @VisibleForTesting
        var useCappedFrameClock = true
    }
}
