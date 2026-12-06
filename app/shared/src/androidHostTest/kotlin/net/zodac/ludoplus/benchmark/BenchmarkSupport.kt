package net.zodac.ludoplus.benchmark

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.test.TestResult
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The screen every benchmark is drawn on: a phone, 411x891dp at 3x. */
internal const val PHONE = "w411dp-h891dp-xxhdpi"

/**
 * A benchmark: run only by `./gradlew :app:shared:testAndroidHostTest -Pbenchmark` (app/shared's build leaves the package out
 * of every other test run), in one JVM. Each measures its items [runs] times after a warm-up pass, taking each item in turn
 * within a pass so the JVM's drift falls on every item alike, and reports each figure as its median over the runs in a
 * [Report]. The `benchmark` skill says what each measures and how to read it.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = PHONE)
abstract class Benchmark {
    lateinit var compose: ComposeUiTest
        private set

    /** How many measured passes each item gets, after the warm-up pass (`-Pbenchmark.runs`). */
    val runs: Int = System.getProperty("ludoplus.benchmark.runs")?.toIntOrNull()?.coerceAtLeast(1) ?: 3

    private val only = System.getProperty("ludoplus.benchmark.only")?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)?.ifEmpty { null }

    /** Whether any of [names] (a style's id, a mode's or a page's name) is one `-Pbenchmark.only` asks for, or none is asked for. */
    fun wanted(vararg names: String): Boolean = only == null || names.any { name -> only.any { it.equals(name, ignoreCase = true) } }

    /** Runs [block] on [PHONE], the clock moved only by the benchmark itself, with time enough for a whole catalogue. */
    fun benchmark(block: suspend ComposeUiTest.() -> Unit): TestResult = runComposeUiTest(ComposeUiTestConfig(testTimeout = 60.minutes)) {
        compose = this
        mainClock.autoAdvance = false
        block()
    }

    /** Each pass's index, the warm-up pass (0) first, then the [runs] that count. */
    val passes: IntRange get() = 0..runs
}

/** One frame's cost, in ms: composition and layout (a frame of the clock), then drawing it (a capture). */
internal data class Frame(val compose: Double, val draw: Double) {
    val total: Double get() = compose + draw
}

/** Moves the clock a frame and draws [node] (the whole window by default), timing each. */
internal fun ComposeUiTest.frame(node: ComposeUiTest.() -> SemanticsNodeInteraction = { onRoot() }): Frame {
    val start = System.nanoTime()
    mainClock.advanceTimeByFrame()
    val composed = System.nanoTime()
    node().captureToImage()
    val drawn = System.nanoTime()
    return Frame((composed - start) / 1e6, (drawn - composed) / 1e6)
}

/** [count] frames ([frame]). */
internal fun ComposeUiTest.frames(count: Int, node: ComposeUiTest.() -> SemanticsNodeInteraction = { onRoot() }): List<Frame> =
    List(count) { frame(node) }

/** Moves the clock [millis] on, a frame at a time, drawing nothing. */
internal fun ComposeUiTest.idle(millis: Long) {
    var moved = 0L
    while (moved < millis) {
        mainClock.advanceTimeByFrame()
        moved += FRAME_MILLIS
    }
}

/** Moves the clock a frame at a time until [done], failing after [millis]. */
internal fun ComposeUiTest.idleUntil(what: String, millis: Long = 30_000, done: () -> Boolean) {
    var moved = 0L
    while (!done()) {
        check(moved < millis) { "Not there after ${millis}ms: $what" }
        mainClock.advanceTimeByFrame()
        moved += FRAME_MILLIS
    }
}

/** Makes [change] to the state a composition reads, seen by the next frame. */
internal fun ComposeUiTest.change(change: () -> Unit) = runOnIdle {
    change()
    Snapshot.sendApplyNotifications()
}

private const val FRAME_MILLIS = 16L

/** The value [p] of the way up (0.5 the median, 0.95 the 95th percentile). */
internal fun List<Double>.percentile(p: Double): Double = sorted().let { it[((it.size - 1) * p).roundToInt()] }

internal fun List<Double>.median(): Double = percentile(0.5)

/** Each item's figures, a value a pass, reported as their median over the passes. */
internal class Figures {
    private val values = LinkedHashMap<String, LinkedHashMap<String, MutableList<Double>>>()

    fun add(item: String, figure: String, value: Double) {
        values.getOrPut(item) { LinkedHashMap() }.getOrPut(figure) { mutableListOf() } += value
    }

    /** One row an item, a column a figure in [columns] (blank where it has none), slowest first by [sortBy]. */
    fun table(report: Report, label: String, columns: List<String>, sortBy: String? = columns.firstOrNull()) {
        val medians = values.mapValues { (_, figures) -> figures.mapValues { it.value.median() } }
        val rows = if (sortBy == null) medians.entries.toList() else medians.entries.sortedByDescending { it.value[sortBy] ?: 0.0 }
        report.table(label, columns, rows.map { (item, figures) -> item to columns.map { figures[it] } })
    }
}

/**
 * A benchmark's results, written to app/shared/build/reports/benchmarks/[name].txt (with `-Pbenchmark.label`'s label after
 * the name, to keep a before and an after) and to the test's output.
 */
internal class Report(private val name: String, private val about: String) {
    private val text = StringBuilder()

    fun line(line: String = "") {
        text.appendLine(line)
    }

    /** A table of ms to one place: a [label] column, then [columns]; a missing value is shown as "-". */
    fun table(label: String, columns: List<String>, rows: List<Pair<String, List<Double?>>>) {
        val first = maxOf(label.length, rows.maxOfOrNull { it.first.length } ?: 0)
        val widths = columns.map { maxOf(it.length, 7) }
        line(label.padEnd(first) + columns.mapIndexed { i, c -> "  " + c.padStart(widths[i]) }.joinToString(""))
        for ((item, values) in rows) {
            line(item.padEnd(first) + values.mapIndexed { i, v -> "  " + (v?.let { "%.1f".format(it) } ?: "-").padStart(widths[i]) }.joinToString(""))
        }
        line()
    }

    fun write(runs: Int) {
        val label = System.getProperty("ludoplus.benchmark.label")?.takeIf(String::isNotBlank)
        val heading = "$name${label?.let { " ($it)" } ?: ""}: ${LocalDate.now()}, $PHONE, Robolectric, median of $runs runs after a warm-up, ms\n$about\n\n"
        val directory = File(System.getProperty("ludoplus.benchmark.reports") ?: "build/reports/benchmarks")
        directory.mkdirs()
        val file = File(directory, name + (label?.let { "-$it" } ?: "") + ".txt")
        file.writeText(heading + text)
        println(heading + text)
        println("Written to ${file.absolutePath}")
    }
}
