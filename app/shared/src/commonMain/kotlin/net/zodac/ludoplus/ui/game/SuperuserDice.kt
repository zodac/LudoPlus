package net.zodac.ludoplus.ui.game

import kotlin.random.Random
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LudoEngine

/**
 * Superuser mode (debug builds only): a tester's cheat for checking achievements. A long press on the die turns it on
 * (with a toast), and each long press after that offers the next roll's number, whoever rolls it - a person's tap or a
 * CPU's turn. Never where it isn't [available] (a release build, or the tutorial). Fair rolls are drawn from [random].
 */
internal class SuperuserDice(val available: Boolean, private val random: Random) {

    private val _active = MutableStateFlow(false)

    /** Whether superuser mode is on. */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _pickerShown = MutableStateFlow(false)

    /** Whether the superuser's pick of the next roll is up. */
    val pickerShown: StateFlow<Boolean> = _pickerShown.asStateFlow()

    private val _nextRoll = MutableStateFlow<Int?>(null)

    /** The number the next roll will be, picked in superuser mode; null for a fair roll. */
    val nextRoll: StateFlow<Int?> = _nextRoll.asStateFlow()

    // A Channel, not a StateFlow: a one-shot toast rather than state to replay.
    private val _toastMessages = Channel<String>(Channel.BUFFERED)
    val toastMessages: Flow<String> = _toastMessages.receiveAsFlow()

    /** A long press on the die: turns superuser mode on, then offers the next roll's number. */
    fun onDieLongPressed() {
        if (!available) return
        if (!_active.value) {
            _active.value = true
            _toastMessages.trySend("Superuser mode activated! Long-press the die to set the next roll") // i18n: not translated - a debug-build developer toast
        } else {
            _pickerShown.value = true
        }
    }

    /**
     * The superuser's pick for the next roll ([value] on the die, no higher than [dieFaces], where known), or null to put
     * the picker away with the roll left fair.
     */
    fun pickNextRoll(value: Int?, dieFaces: Int?) {
        _pickerShown.value = false
        if (!_active.value || value == null) return
        _nextRoll.value = value.coerceIn(1, dieFaces ?: value)
    }

    /** [state]'s next roll: the superuser's pick, once, or else a fair one. */
    fun rolled(state: GameState): GameState {
        val picked = _nextRoll.value ?: return LudoEngine.roll(state, random)
        _nextRoll.value = null
        // With two dice, the pick is the first; the second is fair.
        return LudoEngine.applyDice(state, listOf(picked) + List(state.rules.dice - 1) { random.nextInt(1, state.rules.dieFaces + 1) })
    }
}
