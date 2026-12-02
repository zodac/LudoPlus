package net.zodac.ludoplus.ui.game

import kotlinx.coroutines.CoroutineScope
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.StartedGame

/**
 * The game a [GameViewModel] plays, as the parts it hands a job to see it: hosting an online game ([NetHosting]) and the
 * guided game ([TutorialPlay]).
 */
internal interface GameTable {
    val scope: CoroutineScope

    /** The game being played, or null before one is started. */
    val game: StartedGame?

    /** A delay that doesn't run while the game is off screen or held. */
    suspend fun pausableDelay(millis: Long)

    /** Makes [game] the one being played. */
    fun commit(game: StartedGame)

    /** The current player's roll or move has brought the game to [state]. */
    fun update(state: GameState)

    /** [state]'s next roll. */
    fun rolled(state: GameState): GameState

    /** The computer plays the current turn, if it's its to play. */
    fun playCpuTurn()

    /** The computer stops playing the current turn. */
    fun stopCpuTurn()
}
