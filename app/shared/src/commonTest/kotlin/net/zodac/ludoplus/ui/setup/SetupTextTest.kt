package net.zodac.ludoplus.ui.setup

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import net.zodac.ludoplus.Showcase
import net.zodac.ludoplus.TestScreen
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.gameViewModel
import net.zodac.ludoplus.model.CustomMode
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.data.records.GameRecordRepository
import net.zodac.ludoplus.data.records.InMemoryGameResultDao
import net.zodac.ludoplus.model.HouseRule
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.model.TeamMode
import net.zodac.ludoplus.netplay.InMemoryRelay
import net.zodac.ludoplus.netplay.LocalNetplay
import net.zodac.ludoplus.platform.LocalPlatformServices
import net.zodac.ludoplus.ui.common.SilentPlatformServices
import net.zodac.ludoplus.ui.common.stringResource
import net.zodac.ludoplus.ui.game.GameViewModel
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/** The screen this class's tests are drawn on. */
private val SCREEN = TestScreen(411, 891)

/**
 * The New Game form's words - and that an empty name field shows its seat's default as a hint, not as text that was typed.
 * On a wide phone: at 360dp a computer player's difficulties are their initials (see DifficultySelector).
 */
class SetupTextTest : UiTest() {

    private val showcase = Showcase { compose }

    private fun show(viewModel: GameViewModel = gameViewModel()) = showcase.show {
        CompositionLocalProvider(LocalPlatformServices provides SilentPlatformServices) {
            LudoPlusTheme { GameSetupScreen(viewModel = viewModel, onStartGame = {}, onBack = {}) }
        }
    }

    @Test
    fun `the form's words - its title and section - a seat's default as a hint - a clash with it - and the seat chips and difficulties`() = uiTest(SCREEN) {
        val viewModel = gameViewModel()
        show(viewModel)
        listOf("New Game", "Game Mode: Classic", "Start Game").forEach { compose.onAllNodesWithText(it).assertCountEquals(1) }

        // An empty name field shows its seat's default as a hint - and a name typed over it replaces it.
        compose.onNodeWithText("Player 1").assertExists()
        viewModel.setupForm.setPlayerName(1, "Wolfgang")
        compose.waitForIdle()
        compose.onNodeWithText("Wolfgang").assertExists()
        compose.onAllNodesWithText("Player 1").assertCountEquals(0)
        compose.onNodeWithContentDescription("Player 1 name").assertExists()

        // A seat's default clashes with another seat that typed the same words.
        val clash = gameViewModel()
        clash.setupForm.setPlayerType(2, PlayerType.HUMAN)
        clash.setupForm.setPlayerType(3, PlayerType.HUMAN)
        clash.setupForm.setPlayerName(2, "player 3")
        show(clash)
        compose.onNodeWithText("Names must be unique").assertExists()

        // The seat chips and a computer player's difficulties are named: seats 2 to 4 are computer players by default.
        show(gameViewModel())
        compose.onAllNodesWithText("CPU").assertCountEquals(3)
        listOf("Easy", "Medium", "Hard").forEach { compose.onAllNodesWithText(it).assertCountEquals(3) }
    }

    @Test
    fun `a name typed reaches the form - shown as the form keeps it - and trimmed once the field is left`() = uiTest(SCREEN) {
        val viewModel = gameViewModel()
        viewModel.setupForm.setPlayerType(2, PlayerType.HUMAN)
        show(viewModel)
        fun name(slot: Int) = viewModel.setupForm.setup.value.allSlots[slot - 1].name

        compose.onNodeWithContentDescription("Player 1 name").performClick()
        compose.onNodeWithContentDescription("Player 1 name").performTextInput("Ann")
        compose.waitForIdle()
        assertEquals("Ann", name(1))
        // The form turns a tab into a space; the field shows the name as the form keeps it.
        compose.onNodeWithContentDescription("Player 1 name").performTextReplacement("Al\tBo ")
        compose.waitForIdle()
        assertEquals("Al Bo ", name(1))
        compose.onNodeWithContentDescription("Player 1 name").assert(hasText("Al Bo "))
        // The trailing space stays while the field is in use, and goes once another is.
        compose.onNodeWithContentDescription("Player 2 name").performClick()
        compose.waitForIdle()
        assertEquals("Al Bo", name(1))
        compose.onNodeWithContentDescription("Player 1 name").assert(hasText("Al Bo"))
    }

    @Test
    fun `the type chip steps Local - CPU - Online - Local - a button TalkBack hears as its type and what a tap makes it`() = uiTest(SCREEN) {
        val viewModel = gameViewModel()
        showcase.show {
            CompositionLocalProvider(LocalPlatformServices provides SilentPlatformServices, LocalNetplay provides InMemoryRelay().phone("sam")) {
                LudoPlusTheme { GameSetupScreen(viewModel = viewModel, onStartGame = {}, onBack = {}) }
            }
        }
        // Seat 2's chip: seats 2 to 4 are computer players by default.
        fun chip(label: String) = compose.onAllNodesWithText(label)[0]
        fun SemanticsNodeInteraction.assertSays(label: String, action: String) = assert(hasText(label))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher("tap: $action") { it.config.getOrNull(SemanticsActions.OnClick)?.label == action })
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        chip("CPU").assertSays("CPU", "Change to Online").performClick()
        compose.waitForIdle()
        assertEquals(PlayerType.ONLINE, viewModel.setupForm.setup.value.playerSlots[1].type)
        // An Online seat's row says who takes it, in place of a name.
        compose.onNodeWithText("Will join online").assertExists()
        chip("Online").assertSays("Online", "Change to Local").performClick()
        compose.waitForIdle()
        assertEquals(PlayerType.HUMAN, viewModel.setupForm.setup.value.playerSlots[1].type)
        chip("Local").assertSays("Local", "Change to CPU").performClick()
        compose.waitForIdle()
        assertEquals(PlayerType.AI, viewModel.setupForm.setup.value.playerSlots[1].type)
    }

    @Test
    fun `without online play the type chip steps Local - CPU - Local`() = uiTest(SCREEN) {
        show()
        compose.onAllNodesWithText("CPU")[0]
            .assert(SemanticsMatcher("tap: Change to Local") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Change to Local" })
            .performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Local")[0]
            .assert(SemanticsMatcher("tap: Change to CPU") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Change to CPU" })
    }

    @Test
    fun `a narrower phone with online play - the difficulties still in full beside the wider Online chip`() = uiTest(TestScreen(380, 891)) {
        showcase.show {
            CompositionLocalProvider(LocalPlatformServices provides SilentPlatformServices, LocalNetplay provides InMemoryRelay().phone("sam")) {
                LudoPlusTheme { GameSetupScreen(viewModel = gameViewModel(), onStartGame = {}, onBack = {}) }
            }
        }
        listOf("Easy", "Medium", "Hard").forEach { compose.onAllNodesWithText(it).assertCountEquals(3) }
    }

    @Test
    fun `where online play is on - Start Game splits into Join and Start - Join named in full for TalkBack - each half its own action`() = uiTest(SCREEN) {
        var joined = 0
        var started = 0
        showcase.show {
            CompositionLocalProvider(LocalPlatformServices provides SilentPlatformServices, LocalNetplay provides InMemoryRelay().phone("sam")) {
                LudoPlusTheme { GameSetupScreen(viewModel = gameViewModel(), onStartGame = { started++ }, onBack = {}, onJoin = { joined++ }) }
            }
        }
        compose.onNodeWithText("Join with a code").assertDoesNotExist()
        compose.onNodeWithContentDescription("Join with a code").assertHasClickAction().performClick()
        assertEquals(1 to 0, joined to started)
        compose.onNodeWithText("Start Game").assertDoesNotExist()
        compose.onNodeWithText("Start").performClick()
        compose.waitForIdle()
        assertEquals(1 to 1, joined to started)
    }

    @Test
    fun `where online play is off - Start Game is the one button - with no Join`() = uiTest(SCREEN) {
        showcase.show {
            CompositionLocalProvider(LocalPlatformServices provides SilentPlatformServices) {
                LudoPlusTheme { GameSetupScreen(viewModel = gameViewModel(), onStartGame = {}, onBack = {}) }
            }
        }
        compose.onNodeWithText("Start Game").assertExists()
        compose.onNodeWithText("Join").assertDoesNotExist()
        compose.onNodeWithContentDescription("Join with a code").assertDoesNotExist()
    }

    @Test
    fun `the tutorial link shows until a first game is finished - and opens the tutorial`() = uiTest(SCREEN) {
        var opened = 0
        val viewModel = gameViewModel()
        var link by mutableStateOf(true)
        showcase.show {
            CompositionLocalProvider(LocalPlatformServices provides SilentPlatformServices) {
                LudoPlusTheme { GameSetupScreen(viewModel = viewModel, onStartGame = {}, onBack = {}, showTutorialLink = link, onTutorial = { opened++ }) }
            }
        }
        compose.onNodeWithText("New to the game? Play the tutorial").performClick()
        assertEquals(1, opened)
        link = false
        compose.waitForIdle()
        compose.onAllNodesWithText("New to the game? Play the tutorial").assertCountEquals(0)
    }

    @Test
    fun `the Players row - each number said as a count of players - picking one shows that many players`() = uiTest(SCREEN) {
        val viewModel = gameViewModel()
        show(viewModel)
        compose.onAllNodesWithText("Players").assertCountEquals(1)
        (2..8).forEach { compose.onNodeWithContentDescription("$it players").assertExists() }
        compose.onAllNodesWithContentDescription("Player 5 colour", substring = true).assertCountEquals(0)
        compose.onNodeWithContentDescription("8 players").performClick()
        compose.waitForIdle()
        assertEquals(8, viewModel.setupForm.setup.value.playerCount)
        compose.onAllNodesWithContentDescription("Player 8 colour, Purple").assertCountEquals(1)
    }

    @Test
    fun `under the players - the Game Mode picker - then House Rules - then Teams`() = uiTest(SCREEN) {
        val viewModel = gameViewModel(records = GameRecordRepository(InMemoryGameResultDao(finishedGame = true)))
        viewModel.setupForm.setPlayerCount(4)
        show(viewModel)
        fun top(title: String) = compose.onNode(hasText(title)).fetchSemanticsNode().boundsInRoot.top
        val mode = top("Game Mode: Classic")
        val houseRules = top("House Rules: None")
        val teams = top("Solo")
        assertTrue(mode < houseRules, "Game Mode at $mode, House Rules at $houseRules")
        assertTrue(houseRules < teams, "House Rules at $houseRules, Teams at $teams")
    }

    @Test
    fun `the pickers - each headline led by its title - each said as a button named by its title - its state the bare pick`() = uiTest(SCREEN) {
        show(gameViewModel(records = GameRecordRepository(InMemoryGameResultDao(finishedGame = true))))
        compose.onNode(hasContentDescription("Game Mode") and hasClickAction())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Classic. The official rules"))
        compose.onNode(hasContentDescription("House Rules") and hasClickAction())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "None. Common changes to the classic rules"))
        // No heading over them any more.
        listOf("Game Mode", "House Rules", "Teams").forEach { compose.onAllNodesWithText(it).assertCountEquals(0) }
    }

    @Test
    fun `the teams - three choices with 4, 6, or 8 players - Solo, Pairs, and 2 teams - what each makes said - and its two switches`() = uiTest(SCREEN) {
        val viewModel = gameViewModel()
        viewModel.setupForm.setPlayerCount(5)
        show(viewModel)
        compose.onNodeWithText("Teams need 4, 6, or 8 players").assertExists()
        viewModel.setupForm.setPlayerCount(6)
        compose.waitForIdle()
        // In the order offered.
        val lefts = listOf("Solo", "Pairs", "2 teams").map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.left }
        assertEquals(lefts.sorted(), lefts)
        compose.onAllNodesWithText("Partners can capture each other").assertCountEquals(0)
        compose.onNodeWithText("2 teams").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Two teams of 3, seats alternating").assertExists()
        viewModel.setupForm.setTeamMode(TeamMode.PAIRS)
        compose.waitForIdle()
        compose.onNodeWithText("3 teams of two, partners opposite").assertExists()
        // Each switch is one toggle, named by its words.
        compose.onNode(hasText("Partners can capture each other") and isToggleable()).performScrollTo().assertIsOff().performClick()
        compose.onNode(hasText("Roll for a partner once your pawns are home") and isToggleable()).assertIsOn()
        compose.waitForIdle()
        assertEquals(true, viewModel.setupForm.setup.value.partnerCaptures)
        assertEquals(listOf(0, 1, 2, 0, 1, 2), viewModel.setupForm.setup.value.teams)
    }

    @Test
    fun `the House Rules picker - locked until a game is finished - then none on - a switch each - and what a game with any on doesn't count towards`() = uiTest(SCREEN) {
        // Locked: one note in place of the picker.
        show(gameViewModel())
        compose.onNodeWithText("Finish a game to unlock house rules").assertExists()
        compose.onAllNodesWithText("House Rules: None").assertCountEquals(0)

        val viewModel = gameViewModel(records = GameRecordRepository(InMemoryGameResultDao(finishedGame = true)))
        show(viewModel)
        compose.onAllNodesWithText("Finish a game to unlock house rules").assertCountEquals(0)
        compose.onNodeWithText("House Rules: None").assertExists()
        compose.onNodeWithText("Common changes to the classic rules").assertExists().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Blockades").assertExists()
        compose.onNodeWithText("Two of your pawns on one tile blocks others").assertExists()
        compose.onNode(hasText("Must Capture") and isToggleable()).assertIsOff().performClick()
        compose.waitForIdle()
        assertEquals(setOf(HouseRule.MUST_CAPTURE), viewModel.setupForm.setup.value.houseRules)
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("House Rules: 1 enabled").assertExists()
        compose.onNodeWithText("Scores and most achievements won't count").assertExists()
    }

    @Test
    fun `the house rules in their names' alphabetical order - each saying what it changes`() = uiTest(SCREEN) {
        var shown = emptyList<Pair<String, String>>()
        showcase.show {
            LudoPlusTheme {
                val rules = houseRulesByTitle()
                shown = rules.map { stringResource(it.title) to stringResource(it.description) }
            }
        }
        assertEquals(
            listOf(
                "Blockades" to "Two of your pawns on one tile blocks others",
                "Endless 6s" to "Three 6s doesn't end your turn",
                "Free Start" to "Pawns can come out on any roll",
                "Guarded Starts" to "Start tiles only safe for that colour",
                "Must Capture" to "You must capture a pawn if possible",
                "No Capture Roll" to "No bonus roll on capture",
                "No Free Release" to "No early release, player must roll a 6",
                "No Home Roll" to "No bonus roll on reaching home",
            ),
            shown,
        )
    }

    @Test
    fun `the Pawns house rule - off by default - then one to six each but the mode's own number - kept for another mode`() = uiTest(SCREEN) {
        val viewModel = gameViewModel(records = GameRecordRepository(InMemoryGameResultDao(finishedGame = true)))
        show(viewModel)
        compose.onNode(hasContentDescription("House Rules") and hasClickAction()).performScrollTo()
        compose.onNode(hasContentDescription("House Rules") and hasClickAction()).performClick()
        compose.waitForIdle()
        // Its name said in words, not its symbol.
        compose.onAllNodesWithText("# of Pawns", substring = true).assertCountEquals(0)
        compose.onNode(hasText("Number of Pawns") and hasText("How many pawns per player?") and isToggleable()).assertIsOff().performClick()
        compose.waitForIdle()
        assertEquals(1, viewModel.setupForm.setup.value.playedPawns)
        // Classic's four aren't a choice.
        compose.onAllNodesWithContentDescription("4 pawns each").assertCountEquals(0)
        compose.onNodeWithContentDescription("1 pawn each").assertExists()
        compose.onNodeWithContentDescription("6 pawns each").performClick()
        compose.waitForIdle()
        assertEquals(6, viewModel.setupForm.setup.value.playedPawns)
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("House Rules: 1 enabled").assertExists()
        compose.onNodeWithText("Scores and most achievements won't count").assertExists()
        // Survival's own number: nothing to change there.
        viewModel.setupForm.setGameMode(GameMode.SURVIVAL)
        assertEquals(null, viewModel.setupForm.setup.value.playedPawns)
        viewModel.setupForm.setGameMode(GameMode.PORTALS)
        assertEquals(6, viewModel.setupForm.setup.value.playedPawns)
        assertTrue(viewModel.startGame { "Player $it" })
        val rules = checkNotNull(viewModel.game.value).state.rules
        assertEquals(6, rules.pawnsPerPlayer)
        assertTrue(rules.hasHouseRules)
    }

    @Test
    fun `a house rule that changes nothing in the mode picked is locked - saying so - and its pick kept for another mode`() = uiTest(SCREEN) {
        val viewModel = gameViewModel(records = GameRecordRepository(InMemoryGameResultDao(finishedGame = true)))
        viewModel.setupForm.setHouseRule(HouseRule.FREE_START, on = true)
        viewModel.setupForm.setHouseRule(HouseRule.BLOCKADES, on = true)
        viewModel.setupForm.setGameMode(GameMode.SURVIVAL)
        assertEquals(setOf(HouseRule.BLOCKADES), viewModel.setupForm.setup.value.playedHouseRules)
        show(viewModel)
        // The one locked isn't counted.
        compose.onNodeWithText("House Rules: 1 enabled").assertExists()
        compose.onNode(hasContentDescription("House Rules") and hasClickAction()).performScrollTo()
        compose.onNode(hasContentDescription("House Rules") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Free Start") and hasText("Changes nothing in Survival") and isToggleable()).assertIsOff().assertIsNotEnabled()
        compose.onNode(hasText("Blockades") and isToggleable()).assertIsOn()
        viewModel.setupForm.setGameMode(GameMode.CLASSIC)
        assertEquals(setOf(HouseRule.FREE_START, HouseRule.BLOCKADES), viewModel.setupForm.setup.value.playedHouseRules)
    }

    @Test
    fun `no custom mode can be made - one made before is picked - edited with a name and a house rule - its rules said in place of the House Rules picker - and deleted after asking`() = uiTest(SCREEN) {
        val viewModel = gameViewModel(records = GameRecordRepository(InMemoryGameResultDao(finishedGame = true)))
        show(viewModel)
        compose.onAllNodesWithText("New Custom Mode").assertCountEquals(0)
        compose.onAllNodesWithText("Edit").assertCountEquals(0)

        viewModel.saveCustomMode(CustomMode("custom_1", "House", GameMode.CLASSIC, setOf(HouseRule.FREE_START)))
        compose.waitForIdle()
        compose.onNodeWithText("Edit").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Edit Custom Mode").assertExists()
        // Nothing to save until it has a name and a house rule.
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextReplacement(" ")
        compose.onNodeWithText("Give it a name.").assertExists()
        compose.onNode(hasText("Save") and hasClickAction()).assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextReplacement("Classic")
        compose.onNodeWithText("There's a mode by that name already.").assertExists()
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextReplacement("Cut-Throat")
        compose.onNode(hasText("Free Start") and isToggleable()).performScrollTo().performClick()
        compose.onNodeWithText("Switch on a house rule: without one, it's just Classic.").assertExists()
        compose.onNode(hasText("Must Capture") and isToggleable()).performScrollTo().performClick()
        compose.onNode(hasText("Blockades") and isToggleable()).performScrollTo().performClick()
        compose.onNode(hasText("Save") and hasClickAction()).assertIsEnabled().performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Game Mode: Cut-Throat").assertExists()
        compose.onNodeWithText("Classic, with Blockades and Must Capture").assertExists()
        compose.onNodeWithText("House rules set by Cut-Throat: Blockades and Must Capture.").assertExists()
        compose.onNodeWithText("Delete").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Delete Cut-Throat?").assertExists()
        compose.onNodeWithText("It goes from New Game for good.").assertExists()
        compose.onAllNodes(hasText("Delete") and hasClickAction()).onLast().performClick()
        compose.waitForIdle()
        assertEquals(emptyList(), viewModel.setupForm.setup.value.customModes)
        compose.onAllNodesWithText("Cut-Throat").assertCountEquals(0)
    }

    @Test
    fun `a custom mode's name is held to the most a name takes - and saved as typed`() = uiTest {
        var saved: CustomMode? = null
        compose.setContent {
            LudoPlusTheme {
                CustomModeEditor(CustomMode("custom_1", "House", GameMode.CLASSIC, setOf(HouseRule.FREE_START)), emptyList(), onSave = { saved = it }, onDismiss = {})
            }
        }
        val field = compose.onNode(hasSetTextAction() and hasText("Name"))
        field.performTextReplacement("A".repeat(CustomMode.MAX_NAME_LENGTH + 6))
        field.assert(hasText("A".repeat(CustomMode.MAX_NAME_LENGTH)))
        field.performTextReplacement("Cut-Throat")
        compose.onNode(hasText("Save") and hasClickAction()).performClick()
        assertEquals(CustomMode("custom_1", "Cut-Throat", GameMode.CLASSIC, setOf(HouseRule.FREE_START)), saved)
    }
}
