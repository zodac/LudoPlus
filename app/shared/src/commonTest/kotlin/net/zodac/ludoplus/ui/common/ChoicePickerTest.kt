package net.zodac.ludoplus.ui.common

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import kotlin.test.Test
import kotlin.test.assertEquals
import net.zodac.ludoplus.Showcase
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/** The closed field shows only the pick; tapping it opens the list, and choosing closes it again. */
class ChoicePickerTest : UiTest() {

    private val options = (1..12).map { "Option $it" }
    private var picked by mutableStateOf("Option 1")

    private val showcase = Showcase { compose }

    @Test
    fun theClosedFieldIsAButtonShowingOnlyThePickAndTheListOpensToChooseOrCancel() = uiTest {
        compose.setContent {
            LudoPlusTheme {
                ChoicePicker(title = "Thing", options = options, selected = picked, onSelect = { picked = it }, label = { it }, description = { "About $it" })
            }
        }
        compose.onNodeWithText("Option 1", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Option 2", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Option 1").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))

        // Cancel leaves the pick alone. It stands as tall as any page's main action.
        compose.onNodeWithText("Option 1").performClick()
        compose.onNodeWithText("Cancel").assertHeightIsEqualTo(MAIN_ACTION_HEIGHT).performClick()
        assertEquals("Option 1", picked)

        // Choosing an option closes the list and reports it.
        compose.onNodeWithText("Option 1").performClick()
        compose.onNodeWithText("Cancel").assertExists()
        compose.onNodeWithText("Option 3").performClick()
        assertEquals("Option 3", picked)
        compose.onNodeWithText("Cancel").assertDoesNotExist()
    }

    @Test
    fun aDescriptionsMarkupIsDrawnNotShownOrSpoken() = uiTest {
        compose.setContent {
            LudoPlusTheme {
                ChoicePicker(title = "Mode", options = options, selected = picked, onSelect = { picked = it }, label = { it }, description = { "Roll a `6` to start" })
            }
        }
        // The closed field: its line without the backticks, and spoken without them.
        compose.onNodeWithText("Roll a 6 to start", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("`", substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Mode").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Option 1. Roll a 6 to start"))

        // And each row of the open list.
        compose.onNodeWithText("Option 1").performClick()
        compose.onNodeWithText("`", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun theModifierPickerSummarisesTogglesStepsAndTakesATypedValueOnlyWithinItsRange() = uiTest {
        // It summarises, toggles, and shows the values only while on.
        var on by mutableStateOf(false)
        var value by mutableStateOf(1)
        showcase.show {
            LudoPlusTheme {
                ModifierPicker(title = "Mods", description = "Extras", modifiers = listOf(ModifierSetting("Timer", "A limit", on, { on = it }, listOf("30s", "60s"), value, { value = it })))
            }
        }
        compose.onNodeWithText("None").assertExists()
        compose.onNodeWithText("None").performClick()
        // The values are hidden while the modifier is off, and open out once it's on.
        compose.onNodeWithText("30s").assertDoesNotExist()
        compose.onNodeWithText("Timer").performClick()
        assertEquals(true, on)
        compose.onNodeWithText("30s").assertExists()
        compose.onNodeWithText("30s").performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(0, value)
        compose.onNodeWithText("1 enabled").assertExists()

        // A stepper steps within its range and speaks its value.
        var rolls by mutableStateOf(1)
        showcase.show {
            LudoPlusTheme {
                ModifierPicker(
                    title = "Mods",
                    description = "Extras",
                    modifiers = listOf(
                        ModifierSetting(
                            "Rolls", "How many", true, {},
                            steppers = listOf(ModifierStepper(rolls, 1..2, { rolls = it }, "Rolls per turn", "Decrease rolls per turn", "Increase rolls per turn", { if (it == 1) "1 roll" else "$it rolls" })),
                        ),
                    ),
                )
            }
        }
        compose.onNodeWithText("1 enabled").performClick()
        compose.onNodeWithContentDescription("Rolls per turn, 1 roll").assertExists()
        compose.onNodeWithContentDescription("Decrease rolls per turn").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Increase rolls per turn").performClick()
        assertEquals(2, rolls)
        compose.onNodeWithContentDescription("Rolls per turn, 2 rolls").assertExists()
        compose.onNodeWithContentDescription("Increase rolls per turn").assertIsNotEnabled()

        // It counts what is on, and notes the leaderboard only while any is.
        var counted by mutableStateOf(false)
        showcase.show {
            LudoPlusTheme {
                ModifierPicker(
                    title = "Mods",
                    description = "Extras",
                    activeNote = "Off the board",
                    modifiers = listOf(ModifierSetting("A", "a", counted, { counted = it }), ModifierSetting("B", "b", true, {}, lockedNote = "Set by the mode")),
                )
            }
        }
        compose.onNodeWithText("None").assertExists()
        compose.onNodeWithText("Off the board", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Extras").assertExists()
        counted = true
        compose.onNodeWithText("Extras").assertDoesNotExist()
        compose.onNodeWithText("1 enabled").assertExists()
        compose.onNodeWithText("Off the board", substring = true).assertExists()

        // A typed value under the least keeps it open until it's mended.
        var timer by mutableStateOf(1)
        var custom by mutableStateOf<Int?>(null)
        showcase.show {
            LudoPlusTheme {
                ModifierPicker(
                    title = "Mods",
                    description = "Extras",
                    modifiers = listOf(
                        ModifierSetting(
                            "Timer", "A limit", true, {}, listOf("30s", "60s"), timer, { timer = it },
                            customValue = ModifierCustomValue(
                                active = custom != null, text = "", label = "Custom time", unit = "s", maxDigits = 3,
                                onValueChange = { custom = it }, min = 5, belowMinMessage = "At least 5",
                            ),
                        ),
                    ),
                )
            }
        }
        compose.onNodeWithText("1 enabled").performClick()
        compose.onNodeWithContentDescription("Custom time").performTextInput("1")
        // Under the least: Done is off, and is not passed on as the value.
        compose.onNodeWithText("Done").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        assertEquals(null, custom)
        compose.onNodeWithContentDescription("Custom time").performTextInput("5")
        compose.onNodeWithText("Done").assertIsEnabled()
        compose.onNodeWithContentDescription("Back").assertExists()
        assertEquals(15, custom)
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Done").assertDoesNotExist()
    }

    @Test
    fun aCustomValueTakesOnlyDigitsAndChoosingALabelEmptiesItWithoutPassingAnythingOn() = uiTest {
        var timer by mutableStateOf(0)
        var custom by mutableStateOf<Int?>(null)
        val passed = mutableListOf<Int?>()
        compose.setContent {
            LudoPlusTheme {
                ModifierPicker(
                    title = "Mods",
                    description = "Extras",
                    modifiers = listOf(
                        ModifierSetting(
                            "Timer", "A limit", true, {}, listOf("30s", "60s"), timer, { timer = it; custom = null },
                            customValue = ModifierCustomValue(
                                active = custom != null, text = custom?.toString().orEmpty(), label = "Custom time", unit = "s", maxDigits = 3,
                                onValueChange = { passed += it; custom = it }, min = 5,
                            ),
                        ),
                    ),
                )
            }
        }
        compose.onNodeWithText("1 enabled").performClick()
        val field = compose.onNodeWithContentDescription("Custom time")
        // Only zeros, or no digits, leave it blank.
        field.performTextInput("0")
        field.performTextInput("x")
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        // Letters go, and no more than three digits are kept.
        field.performTextInput("1a2b34")
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("123")))
        assertEquals(123, custom)
        // A label chosen empties the field, and the field passes nothing on for it.
        val before = passed.toList()
        compose.onNodeWithText("60s").performClick()
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        assertEquals(before, passed)
        assertEquals(null, custom)
        assertEquals(1, timer)
    }

    @Test
    fun `a number field takes only digits of any script up to its most - and passes on what's typed - not what it starts with`() = uiTest {
        val passed = mutableListOf<Int?>()
        compose.setContent {
            LudoPlusTheme {
                ModifierPicker(
                    title = "Mods",
                    description = "Extras",
                    modifiers = listOf(
                        ModifierSetting(
                            "Seed", "A start", true, {},
                            numberField = ModifierNumberField(label = "Seed", hint = "Any number", initial = "7", maxDigits = 3, onValueChange = { passed += it }),
                        ),
                    ),
                )
            }
        }
        compose.onNodeWithText("1 enabled").performClick()
        val field = compose.onNode(hasSetTextAction() and hasText("Seed"))
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("7")))
        assertEquals(emptyList(), passed)
        // Letters go; Arabic-Indic digits are read as the number they are; no more than three are kept.
        field.performTextReplacement("1a٢b34")
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("1٢3")))
        assertEquals(123, passed.last())
        field.performTextReplacement("")
        compose.waitForIdle()
        assertEquals(null, passed.last())
    }
}
