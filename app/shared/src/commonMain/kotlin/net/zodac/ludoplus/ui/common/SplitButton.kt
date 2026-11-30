package net.zodac.ludoplus.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The split button's dividing line: the page showing through between its two halves, the same 2dp M3's connected
 * button groups leave between their buttons.
 */
private val SPLIT_GAP = 2.dp

// Each half keeps the pill's rounded ends on its outer side and meets the other along a straight edge.
private val START_HALF_SHAPE = RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)
private val END_HALF_SHAPE = RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50)

/**
 * A pill button cut down the middle into two actions, [start] and [end] (the menu's New Game | Continue, New Game's
 * Join | Start): the same width and outline as one button, each half its own stock filled `Button`, with its own
 * ripple, state layer, and touch target, clipped to its own shape. Its height is the taller half's, so a label that
 * wraps at a large font doesn't leave the other short. A half's [SplitHalf.spoken] is what TalkBack says for it in
 * place of its label.
 */
@Composable
fun SplitButton(start: SplitHalf, end: SplitHalf, minHeight: Dp, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(SPLIT_GAP),
    ) {
        for ((half, shape) in listOf(start to START_HALF_SHAPE, end to END_HALF_SHAPE)) {
            Button(
                onClick = half.onClick,
                enabled = half.enabled,
                modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = minHeight)
                    .then(half.spoken?.let { spoken -> Modifier.semantics { contentDescription = spoken } } ?: Modifier),
                shape = shape,
            ) {
                SplitHalfLabel(half.label)
            }
        }
    }
}

/** One half of a [SplitButton]: its [label], and, where it says less than the action does, the [spoken] name for it. */
class SplitHalf(val label: String, val onClick: () -> Unit, val enabled: Boolean = true, val spoken: String? = null)

/** A half's label. Half a button's width is what a large font can outgrow by a whole word. */
@Composable
private fun SplitHalfLabel(text: String) {
    if (LocalDensity.current.isLargeFont) {
        WholeWordsText(text = text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    } else {
        Text(text = text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}
