package net.zodac.ludoplus.ui.game

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import kotlin.test.Test
import kotlin.test.assertEquals
import net.zodac.ludoplus.TestScreen
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.game.GameEvent
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.Move
import net.zodac.ludoplus.game.TurnPhase
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PawnPosition
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.platform.LocalPlatformServices
import net.zodac.ludoplus.ui.common.SilentPlatformServices
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/** The game screen while a finished game's last move plays out: as it was at that move, until the board is reviewed from the results. */
class FinishingMoveTest : UiTest() {

    private val names = listOf("Alex", "Lucky", "Ace", "Fluke")

    /** A Survival game of four, Alex to play, with [left] pawns each and the rest of its state from [change]. */
    private fun survival(left: List<Int>, change: (GameState) -> GameState = { it }): StartedGame {
        val new = GameState.new(GameMode.SURVIVAL, left.size, rules = GameMode.SURVIVAL.rules.forPlayers(left.size), first = 0)
        val state = new.copy(players = new.players.mapIndexed { i, it -> it.copy(pawns = List(6) { pawn -> if (pawn < left[i]) 0 else PawnPosition.OUT_PROGRESS }) })
        val players = names.mapIndexed { i, name -> PlayerConfig(i + 1, if (i == 0) PlayerType.HUMAN else PlayerType.AI, name) }
        return StartedGame(GameMode.SURVIVAL, players, change(state))
    }

    private fun spoken(name: String): String? =
        compose.onNode(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
            .fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    private fun overtimeNotice(): String =
        compose.onNodeWithText("Overtime in", substring = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)!!.joinToString()

    @Test
    fun `a Survival game's last move keeps its notice - and the turn - as they were - until the board is reviewed`() = uiTest(TestScreen(411, 891)) {
        val playing = survival(listOf(3, 1, 4, 3))
        // Alex's move knocks out the last of the others: three players out, the rounds to Overtime counted for one.
        val over = survival(listOf(3, 0, 0, 0)) {
            it.copy(knockedOut = listOf(1, 2, 3), finishingOrder = listOf(0), phase = TurnPhase.Finished, lastEvent = GameEvent.Moved(0, 3, Move(0, 0, 3), finished = false))
        }
        var game by mutableStateOf(playing)
        var reviewing by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalPlatformServices provides SilentPlatformServices) {
                LudoPlusTheme { GameContent(game, onRoll = {}, onMove = {}, onBack = {}, onResults = {}, reviewing = reviewing) }
            }
        }
        val notice = overtimeNotice()
        assertEquals("3 pawns left, playing now, currently joint 2nd", spoken("Alex"))

        game = game.copy(state = over.state)
        compose.waitForIdle()
        assertEquals(notice, overtimeNotice(), "the notice as it was")
        assertEquals("3 pawns left, playing now, 1st place", spoken("Alex"))

        reviewing = true
        compose.waitForIdle()
        compose.onNodeWithText("Overtime in", substring = true).assertDoesNotExist()
        assertEquals("3 pawns left, 1st place", spoken("Alex"))
    }
}
