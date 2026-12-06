package net.zodac.ludoplus.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import kotlin.test.Test
import kotlin.test.assertEquals
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

/** A [SwitchRow] and a [FilterSwitch]: the label and switch one toggle, said as a switch, with the label's words. */
class SwitchRowTest : UiTest() {

    private val isSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    @Test
    fun `a switch row is one switch named by its label, flipped by a tap on the label, and still while disabled`() = uiTest {
        var sound by mutableStateOf(false)
        var locked by mutableStateOf(true)
        compose.setContent {
            LudoPlusTheme {
                Column {
                    SwitchRow(sound, { sound = it }) { Text("Sound effects") }
                    SwitchRow(locked, { locked = it }, enabled = false) { Text("Locked rule") }
                }
            }
        }

        // One toggle a row: the switch takes no touch of its own.
        compose.onAllNodes(isToggleable()).assertCountEquals(2)
        val row = compose.onNode(hasText("Sound effects") and isToggleable() and isSwitch)
        row.assertIsOff()
        compose.onNode(hasText("Sound effects")).performClick()
        row.assertIsOn()
        assertEquals(true, sound)

        val disabled = compose.onNode(hasText("Locked rule") and isToggleable() and isSwitch)
        disabled.assertIsNotEnabled().assertIsOn()
        disabled.performClick()
        assertEquals(true, locked)
    }

    @Test
    fun `a filter switch says only the label for its state, and flips`() = uiTest {
        var lockedOnly by mutableStateOf(false)
        compose.setContent {
            LudoPlusTheme {
                FilterSwitch(lockedOnly, enabled = true, off = "All", on = "Unearned") { lockedOnly = it }
            }
        }

        val filter = compose.onNode(isToggleable() and isSwitch)
        filter.assertIsOff()
        assertEquals(listOf("All"), filter.fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text })
        filter.performClick()
        filter.assertIsOn()
        assertEquals(listOf("Unearned"), filter.fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text })
    }
}
