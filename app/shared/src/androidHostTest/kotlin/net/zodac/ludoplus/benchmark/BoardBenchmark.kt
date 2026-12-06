package net.zodac.ludoplus.benchmark

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.model.BoardGeometry
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.ui.game.BoardLayout
import net.zodac.ludoplus.ui.game.LudoBoard
import net.zodac.ludoplus.ui.style.BoardStyles
import net.zodac.ludoplus.ui.style.GameVisualTheme
import net.zodac.ludoplus.ui.style.LocalGameVisualTheme
import net.zodac.ludoplus.ui.style.PawnStyle
import net.zodac.ludoplus.ui.style.PawnStyles
import net.zodac.ludoplus.ui.theme.LudoPlusTheme
import net.zodac.ludoplus.ui.theme.color

private const val SHOWN = "board"

/** The board's image, as a phone's 411dp-wide board at 3x paints it. */
private const val IMAGE = 1080

/** How many paints are timed, after how many untimed. */
private const val PAINTS = 15
private const val UNTIMED_PAINTS = 4

/** How many frames a board is drawn at rest, and through a move (long enough for a ghost's drift after it). */
private const val REST_FRAMES = 30
private const val MOVE_FRAMES = 120

/**
 * The board: each style's one paint into its image (off the main thread in the app, behind the page cover), sixteen of each
 * pawn painted, and the 411dp [LudoBoard] in each game mode and with each pawn style: its first frame, at rest, and through
 * a move.
 */
class BoardBenchmark : Benchmark() {

    /** Paints [paint] into an image of [IMAGE] pixels, in ms. */
    private fun paint(paint: DrawScope.() -> Unit): Double {
        val image = ImageBitmap(IMAGE, IMAGE)
        val start = System.nanoTime()
        CanvasDrawScope().draw(Density(3f), LayoutDirection.Ltr, Canvas(image), Size(IMAGE.toFloat(), IMAGE.toFloat()), paint)
        return (System.nanoTime() - start) / 1e6
    }

    /** The median of [PAINTS] paints, after [UNTIMED_PAINTS]. */
    private fun painted(paint: DrawScope.() -> Unit): Double {
        repeat(UNTIMED_PAINTS) { paint(paint) }
        return List(PAINTS) { paint(paint) }.median()
    }

    @Test
    fun `painting the board and the pawns`() = benchmark {
        val layouts = listOf(4, 8).associateWith { BoardLayout.of(BoardGeometry.forPlayers(it)) }
        val boards = BoardStyles.all.filter { wanted(it.id) }
        val pawns = PawnStyles.all.filter { wanted(it.id) }
        val figures = Figures()
        val pawnFigures = Figures()
        for (pass in passes) {
            for (board in boards) for ((seats, layout) in layouts) {
                val colours = List(seats) { PlayerColour.defaultFor(it).color }
                val millis = painted { with(board) { drawBoard(layout, IMAGE.toFloat() / layout.size, colours) } }
                if (pass > 0) figures.add(board.id, "$seats seats", millis)
            }
            for (pawn in pawns) {
                val unit = IMAGE / 15f
                val millis = painted {
                    repeat(16) { with(pawn) { drawPawn(Offset(unit * (1 + it % 4 * 3), unit * (1 + it / 4 * 3)), unit * 0.4f, PlayerColour.defaultFor(it % 4).color, ringed = it % 3 == 0) } }
                }
                if (pass > 0) pawnFigures.add(pawn.id, "16 pawns", millis)
            }
        }
        val report = Report("BoardPaintBenchmark", "Each board's one paint into its ${IMAGE}px image (4 and 8 seats), and 16 pawns of each style, median of $PAINTS paints.")
        figures.table(report, "board", listOf("4 seats", "8 seats"), sortBy = "8 seats")
        pawnFigures.table(report, "pawns", listOf("16 pawns"))
        report.write(runs)
    }

    /** A game of [mode] for four: as it starts, then its first player's pawn out on a 6 with a 3 rolled, then moved on; all three the start where that isn't a move. */
    private fun game(mode: GameMode): Triple<GameState, GameState, GameState> {
        val fresh = GameState.new(mode, 4)
        val moved = runCatching {
            val rolled = LudoEngine.applyRoll(LudoEngine.move(LudoEngine.applyRoll(fresh, 6), 0), 3)
            rolled to LudoEngine.move(rolled, 0)
        }.getOrNull()
        return Triple(fresh, moved?.first ?: fresh, moved?.second ?: fresh)
    }

    @Test
    fun `the board in each mode and with each pawn style`() = benchmark {
        var state by mutableStateOf(GameState.new(GameMode.CLASSIC, 4))
        var pawns by mutableStateOf(PawnStyles.default)
        var shown by mutableIntStateOf(0)
        setContent {
            LudoPlusTheme {
                CompositionLocalProvider(LocalGameVisualTheme provides GameVisualTheme(pawns = pawns)) {
                    key(shown) { LudoBoard(state, List(4) { PlayerColour.defaultFor(it) }, emptyList(), {}, Modifier.size(411.dp).testTag(SHOWN)) }
                }
            }
        }
        frames(30) { onNodeWithTag(SHOWN) }
        val modes = GameMode.entries.filter { wanted(it.name) }
        val modeFigures = Figures()
        val pawnFigures = Figures()

        /** The board shown afresh at [fresh]'s start, then through [before] to [after]'s move, into [figures] as [item]. */
        fun measure(pass: Int, figures: Figures, item: String, fresh: GameState, before: GameState, after: GameState) {
            change { state = fresh; shown++ }
            val first = frame { onNodeWithTag(SHOWN) }
            frames(5) { onNodeWithTag(SHOWN) }
            val rest = frames(REST_FRAMES) { onNodeWithTag(SHOWN) }.map(Frame::total)
            change { state = before }
            frames(10) { onNodeWithTag(SHOWN) }
            change { state = after }
            val move = frames(MOVE_FRAMES) { onNodeWithTag(SHOWN) }.map(Frame::total)
            if (pass == 0) return
            figures.add(item, "first", first.total)
            figures.add(item, "rest p50", rest.median())
            figures.add(item, "rest p95", rest.percentile(0.95))
            if (after !== fresh) {
                figures.add(item, "move p50", move.median())
                figures.add(item, "move p95", move.percentile(0.95))
                figures.add(item, "move max", move.max())
            }
        }

        val classic = game(GameMode.CLASSIC)
        val pawnStyles: List<PawnStyle> = PawnStyles.all.filter { wanted(it.id) }
        for (pass in passes) {
            change { pawns = PawnStyles.default }
            for (mode in modes) {
                val (fresh, before, after) = game(mode)
                measure(pass, modeFigures, mode.name, fresh, before, after)
            }
            for (style in pawnStyles) {
                change { pawns = style }
                measure(pass, pawnFigures, style.id, classic.first, classic.second, classic.third)
            }
        }
        val report = Report(
            "BoardFrameBenchmark",
            "The 411dp board's capture: its first frame, $REST_FRAMES frames at rest, and $MOVE_FRAMES through a pawn coming out and moving 3 " +
                "(with any ghost drifting after). Modes with the default art; pawn styles in Classic. A mode where that isn't a move has no move figures. The first frame paints the board on the main thread (the app paints it off it).",
        )
        val columns = listOf("first", "rest p50", "rest p95", "move p50", "move p95", "move max")
        modeFigures.table(report, "mode", columns, sortBy = "move p95")
        pawnFigures.table(report, "pawns", columns, sortBy = "move p95")
        report.write(runs)
    }
}
