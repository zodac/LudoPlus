package net.zodac.ludoplus.ui.setup

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import net.zodac.ludoplus.model.CustomMode
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.HouseRule
import net.zodac.ludoplus.model.sanitizePlayerName
import net.zodac.ludoplus.resources.Res
import net.zodac.ludoplus.resources.setup_custom_base
import net.zodac.ludoplus.resources.setup_custom_editor_edit_title
import net.zodac.ludoplus.resources.setup_custom_name
import net.zodac.ludoplus.resources.setup_custom_name_hint
import net.zodac.ludoplus.resources.setup_custom_name_taken
import net.zodac.ludoplus.resources.setup_custom_need_name
import net.zodac.ludoplus.resources.setup_custom_need_rule
import net.zodac.ludoplus.resources.setup_custom_save
import net.zodac.ludoplus.resources.setup_house_rules
import net.zodac.ludoplus.ui.common.ChoicePicker
import net.zodac.ludoplus.ui.common.MAIN_ACTION_HEIGHT
import net.zodac.ludoplus.ui.common.ScreenScaffold
import net.zodac.ludoplus.ui.common.ScrollingColumn
import net.zodac.ludoplus.ui.common.rewriteInput
import net.zodac.ludoplus.ui.common.fullScreenDialogProperties
import net.zodac.ludoplus.ui.common.stringResource
import net.zodac.ludoplus.ui.common.SwitchRow

/**
 * Changes the custom mode [editing]: a page over New Game with its name, the mode it's based on, and a switch for
 * each house rule. Save ([onSave], handed the mode, its id kept) is offered once it has a name of its own
 * and a house rule; until then the reason shows under the form, and on the name field for TalkBack. Back, or the back
 * arrow, leaves without saving ([onDismiss]).
 *
 * A name is taken if one of [existing] has it, or a built-in mode, whatever its case.
 */
@Composable
internal fun CustomModeEditor(editing: CustomMode, existing: List<CustomMode>, onSave: (CustomMode) -> Unit, onDismiss: () -> Unit) {
    val nameState = remember { TextFieldState(editing.name) }
    val name = nameState.text.toString()
    var base by remember { mutableStateOf(editing.base) }
    var pickedRules by remember { mutableStateOf(editing.houseRules) }
    // Only those that change anything in the mode it's based on.
    val houseRules = pickedRules.filter { it.appliesTo(base.rules) }.toSet()
    val builtInNames = GameMode.entries.map { stringResource(it.displayName) }
    val nameTaken = CustomMode.nameTaken(name, existing, except = editing.id) || builtInNames.any { it.equals(name.trim(), ignoreCase = true) }
    val problem = when {
        name.isBlank() -> stringResource(Res.string.setup_custom_need_name)
        nameTaken -> stringResource(Res.string.setup_custom_name_taken)
        houseRules.isEmpty() -> stringResource(Res.string.setup_custom_need_rule, stringResource(base.displayName))
        else -> null
    }
    val nameProblem = problem.takeIf { name.isBlank() || nameTaken }
    Dialog(onDismissRequest = onDismiss, properties = fullScreenDialogProperties()) {
        ScreenScaffold(title = stringResource(Res.string.setup_custom_editor_edit_title), onBack = onDismiss) {
            ScrollingColumn(modifier = Modifier.weight(1f, fill = false).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    state = nameState,
                    inputTransformation = ModeNameInput,
                    label = { Text(stringResource(Res.string.setup_custom_name)) },
                    placeholder = { Text(stringResource(Res.string.setup_custom_name_hint)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    isError = nameTaken,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth().semantics { if (nameProblem != null) error(nameProblem) },
                )
                EditorCard(stringResource(Res.string.setup_custom_base)) {
                    ChoicePicker(
                        title = stringResource(Res.string.setup_custom_base),
                        options = GameMode.entries,
                        selected = base,
                        onSelect = { base = it },
                        label = { stringResource(it.displayName) },
                        description = { stringResource(it.description) },
                    )
                }
                EditorCard(stringResource(Res.string.setup_house_rules)) {
                    houseRulesByTitle().forEach { rule ->
                        val applies = rule.appliesTo(base.rules)
                        val on = rule in houseRules
                        SwitchRow(
                            on,
                            { pickedRules = if (it) pickedRules + rule else pickedRules - rule },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            enabled = applies,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(rule.title), style = MaterialTheme.typography.bodyLarge)
                                Text(if (applies) stringResource(rule.description) else idleHouseRuleNote(base), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            if (problem != null) {
                Text(problem, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = { onSave(editing.copy(name = name.trim(), base = base, houseRules = houseRules)) },
                enabled = problem == null,
                modifier = Modifier.fillMaxWidth().heightIn(min = MAIN_ACTION_HEIGHT),
            ) {
                Text(stringResource(Res.string.setup_custom_save), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** What's typed for a mode's name, held to a name's characters and the most a name takes. */
private val ModeNameInput = rewriteInput { sanitizePlayerName(it).take(CustomMode.MAX_NAME_LENGTH) }

/** A titled group of the editor's choices, as New Game's cards are. */
@Composable
private fun EditorCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}
