package net.zodac.ludoplus.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.zodac.ludoplus.app.AppContainer
import net.zodac.ludoplus.data.settings.AnimationLevel
import net.zodac.ludoplus.data.settings.CaptureAnimation
import net.zodac.ludoplus.data.settings.DieSide
import net.zodac.ludoplus.data.settings.FrameRate
import net.zodac.ludoplus.data.settings.IdleTimeout
import net.zodac.ludoplus.data.settings.MotionGroup
import net.zodac.ludoplus.data.settings.MotionSettings
import net.zodac.ludoplus.data.settings.ScreenOrientation
import net.zodac.ludoplus.data.settings.SettingsRepository

/**
 * The Advanced page's settings, as saved. [level] is the Animations level [motion] is the preset of, or null where it
 * matches none (no level is picked); [captureAnimation], [showMoveLog], [dieSide], and [stopAtFirstWinner] are no part of either.
 */
data class GraphicsSettings(
    val orientation: ScreenOrientation,
    val motion: MotionSettings,
    val captureAnimation: CaptureAnimation = CaptureAnimation.default,
    val showMoveLog: Boolean = true,
    val dieSide: DieSide = DieSide.default,
    val stopAtFirstWinner: Boolean = false,
) {
    val level: AnimationLevel? get() = AnimationLevel.matching(motion)
}

/**
 * The Advanced page, opened from Settings: the Move log, the Die side, the Orientation, the Animations level, and the
 * Advanced settings.
 */
class GraphicsViewModel(private val settingsRepository: SettingsRepository) : ViewModel() {

    /** Null until every one has loaded, so the page never draws a default before the player's own. */
    val settings: StateFlow<GraphicsSettings?> = combine(
        combine(settingsRepository.screenOrientation, settingsRepository.motionSettings, settingsRepository.captureAnimation, ::GraphicsSettings),
        settingsRepository.showMoveLog,
        settingsRepository.dieSide,
        settingsRepository.stopAtFirstWinner,
    ) { graphics, showMoveLog, dieSide, stopAtFirstWinner ->
        graphics.copy(showMoveLog = showMoveLog, dieSide = dieSide, stopAtFirstWinner = stopAtFirstWinner)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setScreenOrientation(orientation: ScreenOrientation) {
        viewModelScope.launch { settingsRepository.setScreenOrientation(orientation) }
    }

    /** Picks [level], putting every group of the Advanced settings back to its preset. */
    fun setAnimationLevel(level: AnimationLevel) {
        viewModelScope.launch { settingsRepository.setAnimationLevel(level) }
    }

    /** Sets [group] to [rate], the other groups as they are. */
    fun setFrameRate(group: MotionGroup, rate: FrameRate) = setMotion { it.with(group, rate) }

    fun setIdleTimeout(timeout: IdleTimeout) = setMotion { it.copy(idleTimeout = timeout) }

    /** Sets how a captured pawn goes back to its yard, the Animations level as it is. */
    fun setCaptureAnimation(animation: CaptureAnimation) {
        viewModelScope.launch { settingsRepository.setCaptureAnimation(animation) }
    }

    fun setShowMoveLog(show: Boolean) {
        viewModelScope.launch { settingsRepository.setShowMoveLog(show) }
    }

    fun setDieSide(side: DieSide) {
        viewModelScope.launch { settingsRepository.setDieSide(side) }
    }

    fun setStopAtFirstWinner(stop: Boolean) {
        viewModelScope.launch { settingsRepository.setStopAtFirstWinner(stop) }
    }

    private fun setMotion(change: (MotionSettings) -> MotionSettings) {
        val current = settings.value?.motion ?: return
        viewModelScope.launch { settingsRepository.setMotionSettings(change(current)) }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { GraphicsViewModel(container.settingsRepository) }
        }
    }
}
