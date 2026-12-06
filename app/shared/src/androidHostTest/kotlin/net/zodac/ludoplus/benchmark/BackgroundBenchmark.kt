package net.zodac.ludoplus.benchmark

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import net.zodac.ludoplus.ui.common.BoundedArt
import net.zodac.ludoplus.ui.style.TableBackground
import net.zodac.ludoplus.ui.style.TableBackgrounds
import net.zodac.ludoplus.ui.theme.LudoPlusTheme

private const val SHOWN = "background"
private const val FRAMES = 60

/** A background of one colour and nothing over it: what the harness costs alone. */
private object BlankBackground : TableBackground {
    override val id: String = "_blank"
    override val scoreAreaBrush: Brush = SolidColor(Color.Black)
}

/**
 * Every game background, 411x560dp (the room round the board), drawn as the game screen draws it: its brush, and its
 * decoration in a node of its own, running. Its first frame (painting what it caches, the first time it's shown since the
 * app started) and its frames after.
 */
class BackgroundBenchmark : Benchmark() {

    @Test
    fun backgrounds() = benchmark {
        val backgrounds = listOf(BlankBackground) + TableBackgrounds.all.filter { wanted(it.id) }
        var background by mutableStateOf<TableBackground>(BlankBackground)
        setContent {
            LudoPlusTheme {
                key(background) {
                    Box(modifier = Modifier.size(411.dp, 560.dp).testTag(SHOWN)) {
                        Box(modifier = Modifier.matchParentSize().background(background.scoreAreaBrush))
                        background.Animate()
                        BoundedArt(modifier = Modifier.matchParentSize()) { with(background) { drawScoreAreaDecoration() } }
                    }
                }
            }
        }
        // The harness's own first frames, warmed before any background's first frame is taken.
        frames(30) { onNodeWithTag(SHOWN) }
        val figures = Figures()
        for (pass in passes) for (shown in backgrounds) {
            change { background = shown }
            val first = frame { onNodeWithTag(SHOWN) }
            frames(5) { onNodeWithTag(SHOWN) }
            val after = frames(FRAMES) { onNodeWithTag(SHOWN) }.map(Frame::total)
            // Only its first showing paints what it caches.
            if (pass == 0) figures.add(shown.id, "first", first.total)
            if (pass == 0) continue
            figures.add(shown.id, "p50", after.median())
            figures.add(shown.id, "p95", after.percentile(0.95))
        }
        val report = Report(
            "BackgroundBenchmark",
            "Each background 411x560dp, its decoration running: its first frame ever (one sample, the warm-up pass), then $FRAMES frames after.",
        )
        figures.table(report, "background", listOf("first", "p50", "p95"), sortBy = "p95")
        report.write(runs)
    }
}
