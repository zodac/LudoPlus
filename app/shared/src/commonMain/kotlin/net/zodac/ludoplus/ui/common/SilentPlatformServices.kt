package net.zodac.ludoplus.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.zodac.ludoplus.platform.Accelerometer
import net.zodac.ludoplus.platform.HapticEffect
import net.zodac.ludoplus.platform.HapticsPlayer
import net.zodac.ludoplus.platform.LicenceReports
import net.zodac.ludoplus.platform.LicenceScroll
import net.zodac.ludoplus.platform.LicenseReport
import net.zodac.ludoplus.platform.NoSelectionClearer
import net.zodac.ludoplus.platform.PlatformServices
import net.zodac.ludoplus.platform.SelectionClearer
import net.zodac.ludoplus.platform.SoundEffect
import net.zodac.ludoplus.platform.SoundPlayer
import net.zodac.ludoplus.ui.settings.ComposeLicenceDocument

/** [PlatformServices] that does nothing at all - no sound, no vibration, no sensor, no messages, no
 * licences. For `@Preview`s, which have no device behind them. */
object SilentPlatformServices : PlatformServices {

    override fun createSoundPlayer(): SoundPlayer = object : SoundPlayer {
        override fun play(effect: SoundEffect, volume: Float) = Unit

        override fun release() = Unit
    }

    override fun createHapticsPlayer(): HapticsPlayer = object : HapticsPlayer {
        override fun play(effect: HapticEffect) = Unit
    }

    override fun createAccelerometer(): Accelerometer? = null

    override fun showTransientMessage(message: String) = Unit

    override suspend fun loadLicenceReports(): LicenceReports = LicenceReports.EMPTY

    override fun createSelectionClearer(): SelectionClearer = NoSelectionClearer

    @Composable
    override fun LicenceDocument(report: LicenseReport, scroll: LicenceScroll, modifier: Modifier) =
        ComposeLicenceDocument(report, scroll, modifier)
}
