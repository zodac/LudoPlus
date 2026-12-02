package net.zodac.ludoplus.ui.game

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.game.TutorialScript
import net.zodac.ludoplus.game.TutorialStep

/**
 * The guided game ([script]) a [GameViewModel] plays on its [table] (`.claude/TUTORIAL.md`): every roll and move is the
 * script's, only the step's own action is taken, and each step is shown once the action before it has played out, by
 * the screen's [pacing].
 */
internal class TutorialPlay(val script: TutorialScript, private val table: GameTable, private val pacing: () -> GamePacing) {

    private val progress = TutorialProgress(script)

    /**
     * The step for the coach card and the board: the one waited for, shown once the screen has played out the action
     * before it (the die's tumble, a pawn's move). Null between parts.
     */
    val step: StateFlow<TutorialStep?> = progress.shown

    /** Which of [script]'s parts is being played, from 0. */
    val part: StateFlow<Int> = progress.part

    /** Whether a tap on the Next button is taken ([next]). */
    val nextReady: StateFlow<Boolean> = progress.nextReady

    /** Every step of [script], part after part. */
    val steps: List<TutorialStep> = script.parts.flatMap { it.steps }

    /** How many parts [script] has. */
    val parts: Int = script.parts.size

    private var showing: Job? = null

    /** [state] rolled at a roll step once it's shown, by the script's number; null anywhere else, where a roll isn't taken. */
    fun roll(state: GameState): GameState? {
        val step = progress.current as? TutorialStep.Roll ?: return null
        if (progress.shown.value != step) return null
        return LudoEngine.applyRoll(state, step.value)
    }

    /** Whether [pawn] may move: only the move step's own pawn, once the step is shown. */
    fun allowsMove(pawn: Int): Boolean {
        val step = progress.current as? TutorialStep.Move ?: return false
        return step.pawn == pawn && progress.shown.value == step
    }

    /** On to the next step, shown once the action just taken has played out. */
    fun advance() {
        progress.next()
        val state = table.game?.state
        // Only the action's own animation: the coach doesn't think.
        val playOut = pacing().playOutMillis(state?.lastEvent, state?.board?.homeProgress ?: 0)
        showing?.cancel()
        showing = table.scope.launch {
            table.pausableDelay(playOut)
            if (progress.current != null) progress.show()
        }
    }

    /**
     * The Next button: the CPU takes the step shown, or at a part's end the next part is set out. The CPU plays only by
     * it, so the player has always read the coach's words first.
     */
    fun next() {
        val game = table.game ?: return
        if (!progress.nextReady.value) return
        when (val step = progress.current) {
            is TutorialStep.CpuRoll -> table.update(LudoEngine.applyRoll(game.state, step.value))
            is TutorialStep.CpuMove -> table.update(LudoEngine.move(game.state, step.pawn))
            is TutorialStep.Next -> startPart(progress.part.value + 1)
            is TutorialStep.Roll, is TutorialStep.Move, null -> return
        }
    }

    /** The first part's board, its first step shown: the game the tutorial starts with. */
    fun begin(): GameState {
        progress.begin(0)
        return script.start(0)
    }

    /** The coach card's back (-1) and forward (+1): the start of the part before or after, or of this one going back. */
    fun jump(direction: Int) {
        val target = if (direction < 0 && progress.step > 0) progress.part.value else progress.part.value + direction
        if (target !in script.parts.indices) return
        startPart(target)
    }

    /** Sets the board out for [part], from its first step. */
    private fun startPart(part: Int) {
        val game = table.game ?: return
        showing?.cancel()
        progress.begin(part)
        table.commit(game.copy(state = script.start(part)))
    }
}
