package net.zodac.ludoplus.ui.common

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * An on/off choice whose whole row is the toggle: [content] (its label), then a [Switch] that takes no clicks of its own, so
 * there's one target, not two, and a screen reader hears one "Partners can capture each other, switch, off". [contentPadding]
 * is inside the toggle, so its ripple covers it too; with [ripple] false there's none (a filter switch's, which drew as a
 * pale rectangle over the label, the switch already showing the change).
 */
@Composable
fun SwitchRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    ripple: Boolean = true,
    spacing: Dp = 12.dp,
    contentPadding: PaddingValues = PaddingValues(),
    content: @Composable RowScope.() -> Unit,
) {
    val toggle = if (ripple) {
        Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
    } else {
        Modifier.toggleable(
            value = checked,
            enabled = enabled,
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        )
    }
    Row(
        modifier = modifier.then(toggle).padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing),
    ) {
        content()
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
