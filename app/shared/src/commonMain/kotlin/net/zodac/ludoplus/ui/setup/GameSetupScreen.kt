package net.zodac.ludoplus.ui.setup

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.zodac.ludoplus.model.BoardGeometry
import net.zodac.ludoplus.model.CustomMode
import net.zodac.ludoplus.model.Difficulty
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.GameRules
import net.zodac.ludoplus.model.HouseRule
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.model.TeamMode
import net.zodac.ludoplus.netplay.LocalNetplay
import net.zodac.ludoplus.resources.Res
import net.zodac.ludoplus.resources.common_cancel
import net.zodac.ludoplus.resources.common_cpu_cd
import net.zodac.ludoplus.resources.common_default_player_name
import net.zodac.ludoplus.resources.house_rule_pawns
import net.zodac.ludoplus.resources.house_rule_pawns_description
import net.zodac.ludoplus.resources.house_rule_pawns_spoken_title
import net.zodac.ludoplus.resources.house_rule_pawns_spoken
import net.zodac.ludoplus.resources.setup_custom_delete
import net.zodac.ludoplus.resources.setup_custom_delete_message
import net.zodac.ludoplus.resources.setup_custom_delete_title
import net.zodac.ludoplus.resources.setup_custom_edit
import net.zodac.ludoplus.resources.setup_custom_mode_description
import net.zodac.ludoplus.resources.setup_difficulty_easy
import net.zodac.ludoplus.resources.setup_difficulty_hard
import net.zodac.ludoplus.resources.setup_difficulty_medium
import net.zodac.ludoplus.resources.setup_game_mode
import net.zodac.ludoplus.resources.setup_house_rule_idle
import net.zodac.ludoplus.resources.setup_house_rules
import net.zodac.ludoplus.resources.setup_house_rules_active_note
import net.zodac.ludoplus.resources.setup_house_rules_custom
import net.zodac.ludoplus.resources.setup_house_rules_description
import net.zodac.ludoplus.resources.setup_house_rules_locked
import net.zodac.ludoplus.resources.setup_join
import net.zodac.ludoplus.resources.setup_join_code
import net.zodac.ludoplus.resources.setup_names_unique
import net.zodac.ludoplus.resources.setup_online_seat
import net.zodac.ludoplus.resources.setup_partner_captures
import net.zodac.ludoplus.resources.setup_player_count_spoken
import net.zodac.ludoplus.resources.setup_player_name_cd
import net.zodac.ludoplus.resources.setup_players
import net.zodac.ludoplus.resources.setup_roll_for_partners
import net.zodac.ludoplus.resources.setup_start
import net.zodac.ludoplus.resources.setup_start_short
import net.zodac.ludoplus.resources.setup_teams_pairs_description
import net.zodac.ludoplus.resources.setup_teams_two_teams_description
import net.zodac.ludoplus.resources.setup_teams_unavailable
import net.zodac.ludoplus.resources.setup_title
import net.zodac.ludoplus.resources.setup_tutorial_link
import net.zodac.ludoplus.resources.setup_type_next_action
import net.zodac.ludoplus.resources.setup_type_online
import net.zodac.ludoplus.resources.setup_type_user
import net.zodac.ludoplus.ui.common.ChoicePicker
import net.zodac.ludoplus.ui.common.FittedSegmentedChoiceRow
import net.zodac.ludoplus.ui.common.HoldPageCover
import net.zodac.ludoplus.ui.common.LocalLandscapePage
import net.zodac.ludoplus.ui.common.LudoPlusDialog
import net.zodac.ludoplus.ui.common.MAIN_ACTION_HEIGHT
import net.zodac.ludoplus.ui.common.SplitButton
import net.zodac.ludoplus.ui.common.SplitHalf
import net.zodac.ludoplus.ui.common.MIN_READABLE_FONT_SIZE
import net.zodac.ludoplus.ui.common.ModifierPicker
import net.zodac.ludoplus.ui.common.ModifierSetting
import net.zodac.ludoplus.ui.common.ScreenScaffold
import net.zodac.ludoplus.ui.common.ScrollingColumn
import net.zodac.ludoplus.ui.common.SoraFontFamily
import net.zodac.ludoplus.ui.common.pluralStringResource
import net.zodac.ludoplus.ui.common.spokenList
import net.zodac.ludoplus.ui.common.stringResource
import net.zodac.ludoplus.ui.common.textScale
import net.zodac.ludoplus.ui.game.GameSetupForm
import net.zodac.ludoplus.ui.game.GameSetupState
import net.zodac.ludoplus.ui.game.GameViewModel
import net.zodac.ludoplus.ui.game.PlayerSetupSlot
import net.zodac.ludoplus.ui.icons.Symbols
import net.zodac.ludoplus.ui.common.SwitchRow
import androidx.compose.foundation.layout.PaddingValues

/**
 * Fixed width for the per-row User/CPU control, so the name fields above and below it all end at
 * the same place instead of stepping in and out with the label lengths.
 */
private val TYPE_CONTROL_WIDTH = 76.dp

/** What a chip adds round its label: its own padding on each side, and a little to spare. */
private val TYPE_CHIP_PADDING = 32.dp

/** Above this system font scale a player row stacks its controls (see [PlayerRow]). At 1.0 - and up to a
 * hair over it - the row is the one it has always been. */
private const val STACKED_PLAYER_ROW_FONT_SCALE = 1.05f

/** Shown under the form, and said by a screen reader on each clashing name field. */
@Composable
fun GameSetupScreen(
    viewModel: GameViewModel,
    onStartGame: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showTutorialLink: Boolean = false,
    onTutorial: () -> Unit = {},
    /** Opens the lobby, for a game with an Online seat. */
    onHost: () -> Unit = {},
    /** Opens joining a game another phone hosts, by its code: the split button's Join, where there can be one. */
    onJoin: () -> Unit = {},
) {
    val actions = remember(viewModel) {
        SetupActions(
            form = viewModel.setupForm,
            startGame = viewModel::startGame,
            hasOnlineSeats = { viewModel.setupHasOnlineSeats },
            saveCustomMode = viewModel::saveCustomMode,
            deleteCustomMode = viewModel::deleteCustomMode,
        )
    }
    GameSetupPage(actions, onStartGame, onBack, modifier, showTutorialLink, onTutorial, onHost, onJoin)
}

/**
 * What the New Game form does beyond filling in its own [form]: the game's view model's on the page, nothing in its
 * warm-up ([NewGameWarmUp]).
 */
internal class SetupActions(
    val form: GameSetupForm,
    /** Starts the game the form describes, or is false where it can't ([GameViewModel.startGame]). */
    val startGame: (defaultName: (Int) -> String) -> Boolean = { false },
    val hasOnlineSeats: () -> Boolean = { false },
    val saveCustomMode: (CustomMode) -> Unit = {},
    val deleteCustomMode: (String) -> Unit = {},
)

/** [GameSetupScreen], doing what [actions] do. */
@Composable
internal fun GameSetupPage(
    actions: SetupActions,
    onStartGame: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showTutorialLink: Boolean = false,
    onTutorial: () -> Unit = {},
    onHost: () -> Unit = {},
    onJoin: () -> Unit = {},
) {
    val setup by actions.form.setup.collectAsStateWithLifecycle()
    val setupRestored by actions.form.setupRestored.collectAsStateWithLifecycle()
    val activeSlots = setup.playerSlots
    val focusManager = LocalFocusManager.current

    val defaultNames = (1..BoardGeometry.MAX_PLAYERS).map { stringResource(Res.string.common_default_player_name, it) }
    val defaultName: (Int) -> String = { defaultNames[it - 1] }
    val duplicateNameSlots = setup.duplicateNameSlots(defaultName)
    val namesMustBeUnique = stringResource(Res.string.setup_names_unique)

    ScreenScaffold(title = stringResource(Res.string.setup_title), onBack = onBack, modifier = modifier, wide = true) {
        // Nothing but the title bar until the saved choices are back: drawing the form any sooner
        // shows the defaults for a few frames before they switch to
        // the last game's - and a Start Game tapped in that window would play the defaults. The page
        // cover is kept up over it meanwhile.
        if (!setupRestored) return@ScreenScaffold HoldPageCover()

        val playerCards = @Composable {
            PlayerCards(playerCount = setup.playerCount, activeSlots = activeSlots, duplicateNameSlots = duplicateNameSlots, namesMustBeUnique = namesMustBeUnique, defaultName = defaultName, form = actions.form)
        }
        val buttons = @Composable {
            // Until a first game is finished: the way to the guided tutorial.
            if (showTutorialLink) {
                TextButton(onClick = onTutorial, modifier = Modifier.fillMaxWidth()) {
                    Text(text = stringResource(Res.string.setup_tutorial_link), style = MaterialTheme.typography.titleSmall)
                }
            }
            if (duplicateNameSlots.isNotEmpty()) {
                Text(
                    text = namesMustBeUnique,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            val start = {
                // A name field still focused would keep blinking its cursor on the fading-out page, and the
                // keyboard up, for the frames the next screen takes to arrive.
                focusManager.clearFocus()
                when {
                    actions.hasOnlineSeats() -> onHost()
                    actions.startGame(defaultName) -> onStartGame()
                }
            }
            // Split into Join | Start where this phone can join a game another hosts; Join needs no valid form.
            if (LocalNetplay.current.available) {
                SplitButton(
                    start = SplitHalf(stringResource(Res.string.setup_join), onJoin, spoken = stringResource(Res.string.setup_join_code)),
                    end = SplitHalf(stringResource(Res.string.setup_start_short), start, enabled = duplicateNameSlots.isEmpty()),
                    minHeight = MAIN_ACTION_HEIGHT,
                )
            } else {
                Button(
                    onClick = start,
                    enabled = duplicateNameSlots.isEmpty(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = MAIN_ACTION_HEIGHT),
                ) {
                    Text(text = stringResource(Res.string.setup_start), style = MaterialTheme.typography.titleMedium)
                }
            }
        }

        if (LocalLandscapePage.current) {
            // Side by side: the players, then the game and the way in. Each side scrolls on its own, its scrollbar in the gap
            // or margin beside it, the button held under the second as it is under the whole form in portrait.
            Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                ScrollingColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) { playerCards() }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    ScrollingColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) { GameCards(setup = setup, actions = actions) }
                    buttons()
                }
            }
            return@ScreenScaffold
        }

        // The form scrolls on its own, and the Start Game button sits directly after it rather than
        // pinned to the foot of the screen, where an achievement banner can cover it. weight(1f,
        // fill = false) gives the form at most the height left over once the button is placed, and
        // lets it shrink to its own height when it needs less. A short form keeps the button right
        // underneath it; a form too tall for the screen scrolls (its scrollbar in the margin), with the button held at the bottom.
        ScrollingColumn(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            playerCards()
            GameCards(setup = setup, actions = actions)
        }
        buttons()
    }
}

/** The form's first half, one card: how many play, then each player's colour, name and type. */
@Composable
private fun PlayerCards(
    playerCount: Int,
    activeSlots: List<PlayerSetupSlot>,
    duplicateNameSlots: Set<Int>,
    namesMustBeUnique: String,
    defaultName: (Int) -> String,
    form: GameSetupForm,
) {
    // Every active seat gets a row, including player 1 (always Human, at this device) - one card
    // holding the count and all of them rather than a card per player: stacked cards, each with its own title,
    // padding and controls, is what pushed the form off the screen. The Players title heads the count; every
    // row names its own player.
    val colourHolders = activeSlots.associate { it.colour to it.slot }
    SetupCard(title = stringResource(Res.string.setup_players), rowSpacing = 2.dp) {
        PlayerCountSelector(selected = playerCount, onSelect = form::setPlayerCount)
        Spacer(modifier = Modifier.height(4.dp))
        activeSlots.forEachIndexed { index, slot ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            PlayerRow(
                slot = slot,
                isTypeLocked = slot.slot == 1,
                isNameDuplicate = slot.slot in duplicateNameSlots,
                namesMustBeUnique = namesMustBeUnique,
                defaultName = defaultName(slot.slot),
                colourHolders = colourHolders,
                onColourChange = { colour -> form.setPlayerColour(slot.slot, colour) },
                onTypeChange = { type -> form.setPlayerType(slot.slot, type) },
                onNameChange = { name -> form.setPlayerName(slot.slot, name) },
                onDifficultyChange = { difficulty -> form.setPlayerDifficulty(slot.slot, difficulty) },
            )
        }
    }
}

/**
 * The form's second half: the game mode, the house rules, and teams. No cards round them: each picker's headline carries
 * its title ("Game Mode: Classic"), and the teams' choices say what they are.
 */
@Composable
private fun GameCards(setup: GameSetupState, actions: SetupActions) {
    GameModeChoice(setup, actions)
    HouseRules(setup, actions.form)
    TeamsChoice(setup, actions.form)
}

/** The house rules: the custom mode's rules, the note while they're locked, or the picker. */
@Composable
private fun HouseRules(setup: GameSetupState, form: GameSetupForm) {
    // A custom mode sets the house rules itself: a line says which, in place of the switches.
    val custom = setup.customMode
    if (custom != null) {
        FormNote(stringResource(Res.string.setup_house_rules_custom, custom.name, houseRuleList(custom.houseRules)))
        return
    }
    // Until a first game is finished, a note in place of the picker; the picks are kept, but not played.
    if (!setup.houseRulesUnlocked) {
        FormNote(stringResource(Res.string.setup_house_rules_locked), locked = true)
        return
    }
    HouseRulesPicker(setup, form)
}

/** A line of the form standing in for a control: quieter than a pick, set in from the edge as a picker's own text is. */
@Composable
private fun FormNote(text: String, locked: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        fontStyle = if (locked) FontStyle.Italic else FontStyle.Normal,
        color = if (locked) disabledContentColour() else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    )
}

/**
 * The house rules ([HouseRule]): a field counting those on, opening a page of a switch each, with what it changes. While
 * any is on, the field says what the game then doesn't count towards.
 */
@Composable
private fun HouseRulesPicker(setup: GameSetupState, form: GameSetupForm) {
    ModifierPicker(
        title = stringResource(Res.string.setup_house_rules),
        description = stringResource(Res.string.setup_house_rules_description),
        activeNote = stringResource(Res.string.setup_house_rules_active_note),
        titled = true,
        // Pawns first: its numbers open under its switch, which at the list's foot would be out of sight. The rest by name.
        modifiers = listOf(pawnsModifier(setup, form)) + houseRulesByTitle().map { rule ->
            val applies = rule.appliesTo(setup.playedMode.rules)
            ModifierSetting(
                title = stringResource(rule.title),
                description = stringResource(rule.description),
                // One that changes nothing in the mode picked isn't played there; the pick is kept for another mode.
                enabled = applies && rule in setup.houseRules,
                onEnabledChange = { on -> form.setHouseRule(rule, on) },
                lockedNote = if (applies) null else idleHouseRuleNote(setup.playedMode),
            )
        },
    )
}

/** The Pawns house rule: how many each has, of the numbers that aren't the mode's own. Switched on, it's the fewest. */
@Composable
private fun pawnsModifier(setup: GameSetupState, form: GameSetupForm): ModifierSetting {
    val choices = GameRules.PAWN_CHOICES.filter { it != setup.playedMode.rules.pawnsPerPlayer }
    return ModifierSetting(
        title = stringResource(Res.string.house_rule_pawns),
        spokenTitle = stringResource(Res.string.house_rule_pawns_spoken_title),
        description = stringResource(Res.string.house_rule_pawns_description),
        // The mode's own number, picked in another mode, isn't played here; the pick is kept for that one.
        enabled = setup.playedPawns != null,
        onEnabledChange = { on -> form.setPawns(if (on) choices.first() else null) },
        valueLabels = choices.map { it.toString() },
        spokenValueLabels = choices.map { pluralStringResource(Res.plurals.house_rule_pawns_spoken, it, it) },
        selectedValue = choices.indexOf(setup.playedPawns).coerceAtLeast(0),
        onValueSelect = { form.setPawns(choices[it]) },
    )
}

/** The house rules ([HouseRule]) in their names' alphabetical order, as the player reads them. */
@Composable
internal fun houseRulesByTitle(): List<HouseRule> {
    val titles = HouseRule.entries.associateWith { stringResource(it.title) }
    return HouseRule.entries.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { titles.getValue(it) })
}

/** Why a house rule that changes nothing in [mode] is locked there: "Changes nothing in Survival". */
@Composable
internal fun idleHouseRuleNote(mode: GameMode): String = stringResource(Res.string.setup_house_rule_idle, stringResource(mode.displayName))

/** The most space between a [SetupCard]'s rows on a landscape page. */
private val LANDSCAPE_ROW_SPACING = 2.dp

/**
 * One section of the form - a card is M3's grouping surface for exactly this.
 *
 * [title] is optional: a section whose contents already label themselves (the player rows) doesn't
 * need a heading repeating it. [rowSpacing] is tightened further still for the player list, where
 * four rows (plus their dividers) need to fit on screen at once alongside every other card.
 * Tighter on a landscape page, where the form has height to spare for nothing.
 */
@Composable
private fun SetupCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    rowSpacing: Dp = 6.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        val landscape = LocalLandscapePage.current
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (landscape) 4.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (landscape) minOf(rowSpacing, LANDSCAPE_ROW_SPACING) else rowSpacing),
        ) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            content()
        }
    }
}

/** Material's disabled text colour: `onSurface` at 38%. */
@Composable
private fun disabledContentColour() = MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_CONTENT_ALPHA)

private const val DISABLED_CONTENT_ALPHA = 0.38f

/**
 * A player on one line: their name (editable for a Local player, automatic for a CPU) and the control
 * that switches between the types. No separate "Player N" label - the name field's own value (or,
 * for a CPU, the difficulty picker itself) already identifies the row.
 *
 * [isTypeLocked] is true only for player 1, who is always Human (this device's own player) - their
 * row has no [FilterChip], just an empty space the chip's width, so every row's name field still
 * ends at the same right edge. (It used to say "You"; the row needs no label to be player 1's.)
 */
@Composable
private fun PlayerRow(
    slot: PlayerSetupSlot,
    isTypeLocked: Boolean,
    isNameDuplicate: Boolean,
    namesMustBeUnique: String,
    defaultName: String,
    colourHolders: Map<PlayerColour, Int>,
    onColourChange: (PlayerColour) -> Unit,
    onTypeChange: (PlayerType) -> Unit,
    onNameChange: (String) -> Unit,
    onDifficultyChange: (Difficulty) -> Unit,
) {
    // The name (or difficulty) and the type chip share a row at the normal font size. At a larger one
    // the difficulty's three labels no longer fit beside the chip, so it drops beneath - the controls
    // keep the width their labels need instead of being squeezed or cut off.
    val fontScale = LocalDensity.current.textScale
    val nameFieldDescription = stringResource(Res.string.setup_player_name_cd, slot.slot)
    val userLabel = stringResource(Res.string.setup_type_user)
    val cpuLabel = stringResource(Res.string.common_cpu_cd)
    val stacked = fontScale > STACKED_PLAYER_ROW_FONT_SCALE
    val nameOrDifficulty: @Composable (Modifier) -> Unit = { controlModifier ->
        // The colour circle leads the name (or difficulty), whichever the row shows, so both seat types line up.
        Row(modifier = controlModifier, verticalAlignment = Alignment.CenterVertically) {
            PlayerColourPicker(slot = slot.slot, colour = slot.colour, holders = colourHolders, onColourChange = onColourChange)
            when (slot.type) {
                PlayerType.HUMAN -> CompactNameField(
                    value = slot.name,
                    onValueChange = onNameChange,
                    isError = isNameDuplicate,
                    placeholder = defaultName,
                    // The field has no visible label (its value names the row), so a screen reader is
                    // given one - and told why it's red, which the outline alone only shows.
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = nameFieldDescription
                        if (isNameDuplicate) error(namesMustBeUnique)
                    },
                )

                PlayerType.AI -> DifficultySelector(
                    selected = slot.difficulty,
                    onSelect = onDifficultyChange,
                    modifier = Modifier.weight(1f),
                )

                PlayerType.ONLINE -> Text(
                    text = stringResource(Res.string.setup_online_seat),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                )
            }
        }
    }
    // Grows with the font so "Local" and "CPU" fit; player 1's empty space grows with it, so every row still lines up.
    // ...and with the words: a translation can be wider than "Local", and a label that doesn't fit its chip would break mid-word, so
    // the chip is as wide as its longest label needs when that's more than the usual width.
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontFamily = SoraFontFamily, fontWeight = FontWeight.Bold)
    val onlineLabel = stringResource(Res.string.setup_type_online)
    val online = LocalNetplay.current.available
    val labelWidth = with(density) {
        // "Online" only where the chip can show it.
        listOfNotNull(userLabel, cpuLabel, onlineLabel.takeIf { online }).maxOf { measurer.measure(it, labelStyle).size.width }.toDp()
    }
    val typeControlWidth = maxOf(TYPE_CONTROL_WIDTH * fontScale.coerceAtLeast(1f), labelWidth + TYPE_CHIP_PADDING)
    val typeControl: @Composable () -> Unit = {
        if (isTypeLocked) {
            Spacer(modifier = Modifier.width(typeControlWidth))
        } else {
            // Local, then CPU, then (where other phones can join) an Online player, then Local again.
            val next = when (slot.type) {
                PlayerType.HUMAN -> PlayerType.AI
                PlayerType.AI -> if (online) PlayerType.ONLINE else PlayerType.HUMAN
                PlayerType.ONLINE -> PlayerType.HUMAN
            }
            fun labelOf(type: PlayerType) = when (type) {
                PlayerType.HUMAN -> userLabel
                PlayerType.AI -> cpuLabel
                PlayerType.ONLINE -> onlineLabel
            }
            val label = labelOf(slot.type)
            val nextAction = stringResource(Res.string.setup_type_next_action, labelOf(next))
            // Every type in the one colour, the chip's selected one: it's a button that steps through them, not a
            // switch, so TalkBack hears it as one - its type, and what a tap makes it - in place of a checkbox's state.
            FilterChip(
                selected = true,
                onClick = { onTypeChange(next) },
                label = {
                    // FilterChip's own Row left-aligns its label rather than centering it, so at a
                    // fixed chip width the leftover space all landed on one side - most visible as
                    // "CPU" and "Local" sitting at different horizontal positions. A label that fills
                    // the whole slot and centers its own text isn't subject to that.
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(label, fontFamily = SoraFontFamily, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                },
                modifier = Modifier.width(typeControlWidth).clearAndSetSemantics {
                    text = AnnotatedString(label)
                    role = Role.Button
                    onClick(label = nextAction) {
                        onTypeChange(next)
                        true
                    }
                },
            )
        }
    }

    if (stacked) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            nameOrDifficulty(Modifier.fillMaxWidth())
            // Player 1 has no switch, and on a line of its own its empty space would only leave a gap.
            if (!isTypeLocked) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { typeControl() }
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            nameOrDifficulty(Modifier.weight(1f))
            typeControl()
        }
    }
}

/**
 * A single-line name field shrunk close to [DifficultySelector]'s own height so toggling User/CPU
 * doesn't resize the whole row - the public `OutlinedTextField` composable enforces a 56dp minimum
 * height that isn't reachable through its own modifier/parameters, so this builds the same look
 * from [BasicTextField] plus [OutlinedTextFieldDefaults.decorator], which takes an explicit
 * [contentPadding][OutlinedTextFieldDefaults.contentPaddingWithoutLabel] instead.
 *
 * [onValueChange] hears what the player types; a [value] the caller changes itself is shown in the field.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactNameField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    placeholder: String = "",
) {
    val state = rememberTextFieldState(value)
    // The text last passed on, or taken from the caller: only a change from either side is passed to the other.
    val reported = remember { mutableStateOf(value) }
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { typed ->
            if (typed != reported.value) {
                reported.value = typed
                currentOnValueChange(typed)
            }
        }
    }
    LaunchedEffect(value) {
        if (value != reported.value) {
            reported.value = value
            state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val colors = OutlinedTextFieldDefaults.colors()
    BasicTextField(
        state = state,
        modifier = modifier.onFocusChanged { focusState ->
            // Trimmed only once the player has moved on, not on every keystroke - trimming a
            // trailing space the instant it's typed would make it impossible to type a second
            // word, and leading/trailing whitespace can't matter until the value is final anyway.
            if (!focusState.isFocused) {
                val typed = state.text.toString()
                val trimmed = typed.trim()
                if (trimmed != typed) state.setTextAndPlaceCursorAtEnd(trimmed)
            }
        },
        // Content: a name typed in a right-to-left script runs and aligns that way, whatever the app's own language.
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface, textDirection = TextDirection.Content),
        lineLimits = TextFieldLineLimits.SingleLine,
        // Names read as Capitalized Words, not lowercase - and this keeps the keyboard's own
        // shift state in sync with that after the field is cleared back to empty, which a plain
        // default keyboard doesn't do on its own (it just keeps whatever case the last edit left
        // it in).
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        interactionSource = interactionSource,
        decorator = OutlinedTextFieldDefaults.decorator(
            state = state,
            enabled = true,
            lineLimits = TextFieldLineLimits.SingleLine,
            outputTransformation = null,
            interactionSource = interactionSource,
            isError = isError,
            placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyMedium) },
            colors = colors,
            contentPadding = OutlinedTextFieldDefaults.contentPaddingWithoutLabel(top = 6.dp, bottom = 6.dp),
        ),
    )
}

/**
 * Compact Easy/Medium/Hard picker for one AI slot - a segmented row rather than a full row of
 * chips, since it has to fit inside the player row alongside the name column.
 *
 * The labels are sized together, so the three always match: [DIFFICULTY_LABEL_MAX_SIZE] when the widest
 * ("Medium") fits its segment, stepping down to [MIN_READABLE_FONT_SIZE] when it doesn't, and only if
 * even that is too wide - a narrow screen - all three become their initials (E / M / H) at that size.
 * A screen reader still hears the full word. See [FittedSegmentedChoiceRow].
 */
@Composable
fun DifficultySelector(selected: Difficulty, onSelect: (Difficulty) -> Unit, modifier: Modifier = Modifier) {
    FittedSegmentedChoiceRow(
        options = Difficulty.entries,
        selected = selected,
        onSelect = onSelect,
        label = { it.label() },
        modifier = modifier,
        maxFontSize = DIFFICULTY_LABEL_MAX_SIZE,
        // Tighter than M3's 12dp a side: with the colour circle beside it each segment is narrow.
        labelPadding = DIFFICULTY_LABEL_PADDING,
    )
}

private val DIFFICULTY_LABEL_PADDING = 2.dp
private val DIFFICULTY_LABEL_MAX_SIZE = 14.sp

@Composable
private fun Difficulty.label(): String = stringResource(
    when (this) {
        Difficulty.EASY -> Res.string.setup_difficulty_easy
        Difficulty.MEDIUM -> Res.string.setup_difficulty_medium
        Difficulty.HARD -> Res.string.setup_difficulty_hard
    },
)

/** The teams' choices, in the order they're offered. */
private val TEAM_MODE_ORDER = listOf(TeamMode.OFF, TeamMode.PAIRS, TeamMode.TWO_TEAMS)

/**
 * How the players make teams, with an even count of four or more: Solo, Pairs, or 2 teams, a line saying what that
 * makes of this game, and while teams are on, the switches for partners capturing each other and rolling for a partner.
 * Any other count says why there are none; the choice is kept for when the count changes back.
 */
@Composable
private fun TeamsChoice(setup: GameSetupState, form: GameSetupForm) {
    val count = setup.playerCount
    if (!TeamMode.allowsTeams(count)) {
        FormNote(stringResource(Res.string.setup_teams_unavailable))
        return
    }
    FittedSegmentedChoiceRow(
        options = TEAM_MODE_ORDER,
        selected = setup.teamMode,
        onSelect = form::setTeamMode,
        label = { stringResource(it.label) },
        modifier = Modifier.fillMaxWidth(),
    )
    val description = when (setup.teamMode) {
        TeamMode.OFF -> null
        TeamMode.TWO_TEAMS -> pluralStringResource(Res.plurals.setup_teams_two_teams_description, count / 2, count / 2)
        TeamMode.PAIRS -> pluralStringResource(Res.plurals.setup_teams_pairs_description, count / 2, count / 2)
    }
    if (description == null) return
    FormNote(description)
    SetupSwitch(stringResource(Res.string.setup_partner_captures), setup.partnerCaptures, form::setPartnerCaptures)
    SetupSwitch(stringResource(Res.string.setup_roll_for_partners), setup.rollForPartners, form::setRollForPartners)
}

/** An on/off choice: the whole row is the toggle, said as one ("Partners can capture each other, switch, off"). */
@Composable
private fun SetupSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    SwitchRow(
        checked,
        onCheckedChange,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        // In line with the notes above it.
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        // Set, not taken from a card round it: there is none.
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

/** How many play, 2 to 8: one segment a number, each said as "4 players". */
@Composable
private fun PlayerCountSelector(selected: Int, onSelect: (Int) -> Unit) {
    FittedSegmentedChoiceRow(
        options = (BoardGeometry.MIN_PLAYERS..BoardGeometry.MAX_PLAYERS).toList(),
        selected = selected,
        onSelect = onSelect,
        label = { it.toString() },
        spokenLabel = { pluralStringResource(Res.plurals.setup_player_count_spoken, it, it) },
        modifier = Modifier.fillMaxWidth(),
    )
}

/** A pick on the Game Mode card: a built-in mode, or one of the player's own. */
private sealed interface ModeOption {
    data class BuiltIn(val mode: GameMode) : ModeOption

    data class Custom(val mode: CustomMode) : ModeOption
}

/**
 * The mode picker: every built-in mode, then (once house rules are unlocked) the player's custom modes, each a name and
 * one line (a custom mode's: its base and house rules). Under it, while a custom mode is picked, its Edit and Delete; Delete
 * asks first. New ones can't be made: these are those made before that went.
 */
@Composable
private fun GameModeChoice(setup: GameSetupState, actions: SetupActions) {
    val form = actions.form
    val custom = setup.customMode
    val options = GameMode.entries.map(ModeOption::BuiltIn) + if (setup.houseRulesUnlocked) setup.customModes.map(ModeOption::Custom) else emptyList()
    ChoicePicker(
        title = stringResource(Res.string.setup_game_mode),
        titled = true,
        options = options,
        selected = custom?.let(ModeOption::Custom) ?: ModeOption.BuiltIn(setup.gameMode),
        onSelect = { option ->
            when (option) {
                is ModeOption.BuiltIn -> form.setGameMode(option.mode)
                is ModeOption.Custom -> form.selectCustomMode(option.mode.id)
            }
        },
        label = { option ->
            when (option) {
                is ModeOption.BuiltIn -> stringResource(option.mode.displayName)
                is ModeOption.Custom -> option.mode.name
            }
        },
        description = { option ->
            when (option) {
                is ModeOption.BuiltIn -> stringResource(option.mode.description)
                is ModeOption.Custom -> stringResource(Res.string.setup_custom_mode_description, stringResource(option.mode.base.displayName), houseRuleList(option.mode.houseRules))
            }
        },
    )
    // The custom mode being changed (null for none), and the one waiting to be deleted.
    var editing by remember { mutableStateOf<CustomMode?>(null) }
    var deleting by remember { mutableStateOf<CustomMode?>(null) }
    if (custom != null) {
        // Wrapping at a large font rather than running off the card.
        FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) {
            TextButton(onClick = { editing = custom }) { Text(stringResource(Res.string.setup_custom_edit)) }
            TextButton(onClick = { deleting = custom }) { Text(stringResource(Res.string.setup_custom_delete)) }
        }
    }
    editing?.let { mode ->
        CustomModeEditor(
            editing = mode,
            existing = setup.customModes,
            onSave = { changed ->
                editing = null
                actions.saveCustomMode(changed)
            },
            onDismiss = { editing = null },
        )
    }
    deleting?.let { mode ->
        LudoPlusDialog(
            icon = Symbols.DeleteForever,
            title = stringResource(Res.string.setup_custom_delete_title, mode.name),
            message = stringResource(Res.string.setup_custom_delete_message),
            confirmLabel = stringResource(Res.string.setup_custom_delete),
            onConfirm = {
                deleting = null
                actions.deleteCustomMode(mode.id)
            },
            dismissLabel = stringResource(Res.string.common_cancel),
            onDismiss = { deleting = null },
            onDismissRequest = { deleting = null },
        )
    }
}

/** [houseRules]' names as a list ("Blockades, Must Capture, and Free Start"), in [HouseRule]'s order. */
@Composable
private fun houseRuleList(houseRules: Set<HouseRule>): String =
    spokenList(HouseRule.entries.filter { it in houseRules }.map { stringResource(it.title) })
