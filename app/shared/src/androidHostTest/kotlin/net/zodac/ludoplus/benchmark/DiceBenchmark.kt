package net.zodac.ludoplus.benchmark

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import net.zodac.ludoplus.ui.game.DIE_TUMBLE_MILLIS
import net.zodac.ludoplus.ui.game.GameDie
import net.zodac.ludoplus.ui.style.DiceStyle
import net.zodac.ludoplus.ui.style.DiceStyles
import net.zodac.ludoplus.ui.style.GameVisualTheme
import net.zodac.ludoplus.ui.style.LocalDieIndex
import net.zodac.ludoplus.ui.style.LocalGameVisualTheme
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

private const val SHOWN = "dice"

/** How many frames a die is drawn at rest, and how many past its tumble's end a roll is drawn. */
private const val REST_FRAMES = 40
private const val AFTER_TUMBLE_FRAMES = 6

/** A die that draws nothing: what the harness costs alone. */
private object BlankDice : DiceStyle {
    override val id: String = "_blank"

    @Composable
    override fun Die(value: Int, modifier: Modifier) = Box(modifier)
}

/**
 * Every die: seven 54dp dice at rest in a row, drawn alone (the row's own capture, not the window's), and one 72dp game die
 * rolling, from the roll to past its tumble's end. Against [BlankDice], the harness alone.
 */
class DiceBenchmark : Benchmark() {

    @Test
    fun dice() = benchmark {
        val styles = listOf(BlankDice) + DiceStyles.all.filter { wanted(it.id) }
        var style by mutableStateOf<DiceStyle>(BlankDice)
        var rolling by mutableStateOf(false)
        var roll by mutableIntStateOf(0)
        setContent {
            LudoPlusTheme {
                CompositionLocalProvider(LocalGameVisualTheme provides GameVisualTheme(diceStyle = style)) {
                    key(style, rolling) {
                        if (rolling) {
                            GameDie(value = roll % 6 + 1, roll = roll, canRoll = false, onRoll = {}, modifier = Modifier.size(72.dp).testTag(SHOWN))
                        } else {
                            Row(modifier = Modifier.testTag(SHOWN)) {
                                for (index in 0..6) {
                                    CompositionLocalProvider(LocalDieIndex provides index) { style.Die(index % 6 + 1, Modifier.size(54.dp)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        val figures = Figures()
        val tumbleFrames = DIE_TUMBLE_MILLIS / 16 + AFTER_TUMBLE_FRAMES
        for (pass in passes) for (shown in styles) {
            change { style = shown; rolling = false }
            frames(5) { onNodeWithTag(SHOWN) }
            val rest = frames(REST_FRAMES) { onNodeWithTag(SHOWN) }.map(Frame::total)
            change { rolling = true }
            frames(3) { onNodeWithTag(SHOWN) }
            change { roll++ }
            val tumble = frames(tumbleFrames) { onNodeWithTag(SHOWN) }.map(Frame::total)
            if (pass == 0) continue
            figures.add(shown.id, "rest p50", rest.median())
            figures.add(shown.id, "rest p95", rest.percentile(0.95))
            figures.add(shown.id, "roll p50", tumble.median())
            figures.add(shown.id, "roll p95", tumble.percentile(0.95))
        }
        val report = Report(
            "DiceBenchmark",
            "Seven 54dp dice at rest (the row's capture, frame total), and a 72dp game die from its roll to ${AFTER_TUMBLE_FRAMES} frames past its tumble.",
        )
        figures.table(report, "style", listOf("rest p50", "rest p95", "roll p50", "roll p95"), sortBy = "rest p95")
        report.write(runs)
    }
}
