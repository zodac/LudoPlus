package net.zodac.ludoplus.ui.style

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import net.zodac.ludoplus.ui.game.BoardLayout
import net.zodac.ludoplus.ui.game.BoardSquare
import net.zodac.ludoplus.ui.game.ClassicBoardLayout
import net.zodac.ludoplus.ui.game.inset
import net.zodac.ludoplus.ui.theme.BoardEmptySeat

/**
 * A board drawn in layers, each a family's own: the [ground] under it all, every square ([drawSquare]), the safe
 * squares' marks ([drawSafeMark]), the start squares' borders ([drawStartBorder]), the yards ([drawYard]), the home triangles ([drawHomeTriangle]), and a [drawFinish]
 * over the lot (grain, speckle). A seat's colour is drawn as [seatTone] of it, which may tint it towards the board's
 * material but never so far that the seats can't be told apart.
 */
abstract class LayeredBoardStyle(override val id: String, override val swatch: Color) : BoardStyle, Swatched {
    /** The colour of a plain track square. */
    protected abstract val plain: Color

    /** The inside of a yard, round its pawns' spots. */
    protected abstract val court: Color

    /** The lines between squares, and the ring of a home pawn's spot. */
    protected abstract val line: Color

    /** A seat's colour as the board shows it. */
    protected open fun seatTone(colour: Color): Color = colour

    /** Under everything, [extent] wide. */
    protected open fun DrawScope.ground(extent: Size) = drawRect(plain, size = extent)

    /** One square, [unit] across from [topLeft], in [fill]: a plain square's or a star square's ([safeFill]), or a seat's when [seat]. */
    protected abstract fun DrawScope.drawSquare(topLeft: Offset, unit: Float, fill: Color, seat: Boolean)

    /** A safe square's mark, on the square centred on [centre]. */
    protected abstract fun DrawScope.drawSafeMark(centre: Offset, unit: Float)

    /** A safe square's mark on a square claimed, the same size as [drawSafeMark]'s: by default, that mark. */
    protected open fun DrawScope.drawClaimedMark(centre: Offset, unit: Float) = drawSafeMark(centre, unit)

    /** A start square's border, inside the square [unit] across from [topLeft], which [drawSquare] has drawn: it's safe. */
    protected open fun DrawScope.drawStartBorder(topLeft: Offset, unit: Float) {
        val frame = squareRect(topLeft, unit).deflate(unit * 0.1f)
        drawRect(StartBorder, frame.topLeft, frame.size, style = Stroke(unit * START_BORDER_WIDTH))
    }

    /** [drawStartBorder] for a dark board, where a dark one would be lost: white on [edge], the square's own, and dark inside it, so that it shows on a light seat. */
    protected fun DrawScope.drawLightStartBorder(edge: Rect, unit: Float, round: CornerRadius = CornerRadius.Zero) {
        val inside = edge.deflate(unit * 0.07f)
        drawRoundRect(StartBorder, inside.topLeft, inside.size, round, style = Stroke(unit * 0.06f))
        drawRoundRect(Color.White, edge.topLeft, edge.size, round, style = Stroke(unit * START_BORDER_WIDTH))
    }

    /**
     * A seat's yard on the classic board in [colour], [unit] a square from [topLeft], round a court with a spot at each of
     * [spots].
     */
    protected open fun DrawScope.drawYard(topLeft: Offset, unit: Float, colour: Color, spots: List<Offset>) {
        drawRect(colour, topLeft, Size(ClassicBoardLayout.YARD_SIZE * unit, ClassicBoardLayout.YARD_SIZE * unit))
        drawRoundRectCourt(topLeft, unit)
        for (spot in spots) drawCircle(colour.copy(alpha = 0.45f), unit * 0.62f, spot)
    }

    /**
     * A seat's yard on any other board: [outline] in [colour], round its [court] with a spot of [spotRadius] at each of
     * [spots], all in pixels.
     */
    protected open fun DrawScope.drawYardShape(outline: List<Offset>, court: List<Offset>, spots: List<Offset>, spotRadius: Float, unit: Float, colour: Color) {
        val path = outline.toPath()
        drawPath(path, colour)
        drawPath(path, line, style = Stroke(1.dp.toPx()))
        drawPath(court.toPath(), this@LayeredBoardStyle.court)
        for (spot in spots) drawCircle(colour.copy(alpha = 0.45f), spotRadius, spot)
    }

    /** A star square's fill, so that it's told from a plain one with a pawn over its mark: darker, or on a darker board lighter. */
    protected open val safeFill: Color get() = if (plain.luminance() > SAFE_FILL_LIGHT) lerp(plain, Color.Black, 0.3f) else lerp(plain, Color.White, 0.36f)

    /** A yard's court: the inner four squares, rounded. */
    protected fun DrawScope.drawRoundRectCourt(topLeft: Offset, unit: Float, colour: Color = court) =
        drawRoundRect(colour, topLeft + Offset(unit, unit), Size(4 * unit, 4 * unit), CornerRadius(unit * 0.5f))

    /** A seat's part of the centre, its [points] (three on most boards), in [colour]. */
    protected open fun DrawScope.drawHomeTriangle(points: List<Offset>, unit: Float, colour: Color) {
        val triangle = points.toPath()
        drawPath(triangle, colour)
        drawPath(triangle, line, style = Stroke(1.dp.toPx()))
    }

    /** Over everything, [extent] wide. */
    protected open fun DrawScope.drawFinish(extent: Size, unit: Float) = Unit

    final override fun DrawScope.drawBoard(layout: BoardLayout, unit: Float, seatColours: List<Color?>, pawns: Int, parts: BoardParts) {
        val board = layout.geometry
        val extent = Size(unit * layout.size, unit * layout.size)
        fun seat(seat: Int) = seatTone(seatColours.getOrNull(seat) ?: BoardEmptySeat)
        val disc = if (layout.round) Path().apply { addOval(Rect(Offset.Zero, extent)) } else null
        if (disc != null) clipPath(disc) { ground(extent) } else ground(extent)
        for (square in 0..<board.trackLength) {
            val startOf = if (parts.starts && square % board.seatSpacing == 0) square / board.seatSpacing else null
            val unowned = if (parts.stars && square % board.seatSpacing == board.starOffset) safeFill else plain
            val owned = startOf?.let(::seat) ?: parts.claims[square]?.let(::seatTone)
            drawBoardSquare(layout.trackSquare(square), unit) { drawSquare(it, unit, owned ?: unowned, seat = owned != null) }
        }
        for (s in 0..<board.seats) {
            if (parts.homes) for (index in 0..<board.homeColumnLength) {
                drawBoardSquare(layout.homeColumnSquare(s, index), unit) { drawSquare(it, unit, seat(s), seat = true) }
            }
            val spots = (0..<pawns).map { layout.yardSpotOf(s, it, pawns) * unit }
            if (layout is ClassicBoardLayout) {
                drawYard(layout.yardOrigin(s).let { Offset(it.column * unit, it.row * unit) }, unit, seat(s), spots)
            } else {
                drawYardShape(layout.yard(s).map { it * unit }, layout.yardCourt(s).map { it * unit }, spots, layout.yardSpotRadiusOf(pawns) * unit, unit, seat(s))
            }
            if (parts.homes) drawHomeTriangle(layout.homeArea(s).map { it * unit }, unit, seat(s))
        }
        for (square in 0..<board.trackLength) {
            if (!parts.stars || square % board.seatSpacing != board.starOffset) continue
            val centre = layout.trackSquare(square).centre * unit
            if (square in parts.claims) drawClaimedMark(centre, unit) else drawSafeMark(centre, unit)
        }
        for (s in 0..<board.seats) {
            if (parts.startBorder(s, seatColours)) drawBoardSquare(layout.trackSquare(board.startSquare(s)), unit) { drawStartBorder(it, unit) }
        }
        if (disc != null) {
            clipPath(disc) { drawFinish(extent, unit) }
            drawPath(disc, line, style = Stroke(1.5.dp.toPx()))
        } else {
            drawFinish(extent, unit)
        }
    }
}

/** What a start square's border is drawn in, on every board but the dark ones, and how wide it is, in squares. */
internal val StartBorder = Color.Black.copy(alpha = 0.7f)
internal const val START_BORDER_WIDTH = 0.09f

/** How light a board's plain squares are, at least, for its star squares to be darker than them rather than lighter. */
private const val SAFE_FILL_LIGHT = 0.5f

/**
 * Draws [square] with [draw], which draws a whole square [unit] across from the top-left it's given: turned to the
 * square's angle, or for a square that isn't a whole one, stretched over it and cut to its shape. A classic board's
 * squares draw as they are.
 */
internal fun DrawScope.drawBoardSquare(square: BoardSquare, unit: Float, draw: DrawScope.(topLeft: Offset) -> Unit) {
    val half = Offset(unit / 2, unit / 2)
    if (square.isUnit) {
        val centre = square.centre * unit
        // A square turned a quarter is the same square, so a classic board's (and an arm pointing straight) aren't turned.
        val turn = square.angle.mod(90f).let { if (it > 89.99f) 0f else it }
        if (turn < 0.01f) draw(centre - half) else rotate(turn, centre) { draw(centre - half) }
        return
    }
    val along = (square.corners[1] - square.corners[0]).let { it / it.getDistance() }
    val normal = Offset(-along.y, along.x)
    val from = square.centre
    val alongs = square.corners.map { (it - from).let { d -> d.x * along.x + d.y * along.y } }
    val acrosses = square.corners.map { (it - from).let { d -> d.x * normal.x + d.y * normal.y } }
    val boxCentre = from + along * ((alongs.min() + alongs.max()) / 2) + normal * ((acrosses.min() + acrosses.max()) / 2)
    clipPath(square.corners.map { it * unit }.toPath()) {
        withTransform({
            translate(boxCentre.x * unit, boxCentre.y * unit)
            rotate(square.angle, Offset.Zero)
            scale(alongs.max() - alongs.min(), acrosses.max() - acrosses.min(), Offset.Zero)
        }) { draw(-half) }
    }
}

/** The classic yard's spot radius, in squares: a family's spots are drawn to it, scaled by [spotScale] on another board. */
private const val CLASSIC_SPOT_RADIUS = 0.62f

/** How much bigger (or smaller) a yard's spots are than the classic yard's, [spotRadius] being theirs in pixels. */
internal fun spotScale(spotRadius: Float, unit: Float): Float = spotRadius / (CLASSIC_SPOT_RADIUS * unit)

/**
 * The convex [outline] (pixels) in [fill], its rim [depth] deep lit from the top left: [light] where a side faces up or
 * left, [dark] where it faces down or right, as Stone's square slabs are.
 */
private fun DrawScope.drawBevelledShape(outline: List<Offset>, depth: Float, fill: Color, light: Color, dark: Color) {
    drawPath(outline.toPath(), fill)
    val inner = inset(outline, depth)
    val centre = outline.reduce { a, b -> a + b } / outline.size.toFloat()
    fun lit(i: Int): Boolean {
        val j = (i + 1) % outline.size
        val side = outline[j] - outline[i]
        var normal = Offset(side.y, -side.x)
        val middle = (outline[i] + outline[j]) / 2f - centre
        if (middle.x * normal.x + middle.y * normal.y < 0) normal = -normal
        return normal.x + normal.y < 0
    }
    // Each run of sides lit alike is one shape, so no joins show along a round side.
    val runs = mutableListOf(mutableListOf(0))
    for (i in 1..outline.lastIndex) if (lit(i) == lit(i - 1)) runs.last() += i else runs += mutableListOf(i)
    for (run in runs) {
        val ends = run + (run.last() + 1)
        val rim = ends.map { outline[it % outline.size] } + ends.reversed().map { inner[it % inner.size] }
        drawPath(rim.toPath(), if (lit(run.first())) light else dark)
    }
}

/**
 * The sides of [outline], each the points it runs through: its two ends, or for a round side (one of many short ones,
 * each barely turned from the last) every point of it. [outline] starts at a corner.
 */
internal fun strokes(outline: List<Offset>): List<List<Offset>> {
    fun turns(i: Int): Boolean {
        val before = outline[i] - outline[i - 1]
        val after = outline[(i + 1) % outline.size] - outline[i]
        return abs(before.x * after.y - before.y * after.x) > CURVE_TURN * before.getDistance() * after.getDistance()
    }
    val corners = listOf(0) + outline.indices.drop(1).filter(::turns) + outline.size
    return corners.zipWithNext { from, to -> (from..to).map { outline[it % outline.size] } }
}

/** The sine of the most a round side turns from one of its short sides to the next. */
private const val CURVE_TURN = 0.1f

internal fun List<Offset>.toPath(): Path = Path().apply {
    moveTo(first().x, first().y)
    drop(1).forEach { lineTo(it.x, it.y) }
    close()
}

/** A star of [points] points, point up, its points [radius] from [centre] and its inner corners [inner] of that. */
internal fun starPath(centre: Offset, radius: Float, points: Int = 5, inner: Float = 0.45f): Path = Path().apply {
    for (i in 0..<points * 2) {
        val r = if (i % 2 == 0) radius else radius * inner
        val angle = -PI / 2 + i * PI / points
        val point = centre + Offset((r * cos(angle)).toFloat(), (r * sin(angle)).toFloat())
        if (i == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
    }
    close()
}

/** The square [unit] across from [topLeft]. */
internal fun squareRect(topLeft: Offset, unit: Float) = Rect(topLeft, Size(unit, unit))

// ---------------------------------------------------------------------------------------------
// Wood
// ---------------------------------------------------------------------------------------------

/**
 * A wooden board: squares of [plank] wood cut by dark grooves, the seats' colours inlaid as stained wood, and grain over
 * it all. The safe squares' stars are burnt in.
 */
class WoodBoardStyle(id: String, private val plank: Color, private val groove: Color, private val grain: Color) :
    LayeredBoardStyle(id, plank) {
    override val plain: Color = plank
    override val court: Color = lerp(plank, Color.White, 0.18f)
    override val line: Color = groove
    override fun seatTone(colour: Color): Color = lerp(colour, groove, 0.14f)

    override fun DrawScope.drawSquare(topLeft: Offset, unit: Float, fill: Color, seat: Boolean) {
        drawRect(fill, topLeft, Size(unit, unit))
        drawLine(Color.White.copy(alpha = 0.22f), topLeft + Offset(1.5f, 1.5f), topLeft + Offset(unit - 1.5f, 1.5f), 1.dp.toPx())
        drawRect(groove.copy(alpha = 0.7f), topLeft, Size(unit, unit), style = Stroke(1.25.dp.toPx()))
    }

    override fun DrawScope.drawSafeMark(centre: Offset, unit: Float) {
        drawPath(starPath(centre + Offset(0f, unit * 0.03f), unit * 0.36f), Color.White.copy(alpha = 0.3f))
        drawPath(starPath(centre, unit * 0.36f), groove.copy(alpha = 0.75f))
    }

    override fun DrawScope.drawYard(topLeft: Offset, unit: Float, colour: Color, spots: List<Offset>) {
        drawRect(colour, topLeft, Size(ClassicBoardLayout.YARD_SIZE * unit, ClassicBoardLayout.YARD_SIZE * unit))
        drawRect(groove.copy(alpha = 0.7f), topLeft, Size(ClassicBoardLayout.YARD_SIZE * unit, ClassicBoardLayout.YARD_SIZE * unit), style = Stroke(1.25.dp.toPx()))
        drawRoundRectCourt(topLeft, unit)
        for (spot in spots) {
            drawCircle(groove.copy(alpha = 0.35f), unit * 0.62f, spot)
            drawCircle(colour, unit * 0.56f, spot)
        }
    }

    override fun DrawScope.drawYardShape(outline: List<Offset>, court: List<Offset>, spots: List<Offset>, spotRadius: Float, unit: Float, colour: Color) {
        val shape = outline.toPath()
        drawPath(shape, colour)
        drawPath(shape, groove.copy(alpha = 0.7f), style = Stroke(1.25.dp.toPx()))
        drawPath(court.toPath(), this@WoodBoardStyle.court)
        val scale = spotScale(spotRadius, unit)
        for (spot in spots) {
            drawCircle(groove.copy(alpha = 0.35f), unit * 0.62f * scale, spot)
            drawCircle(colour, unit * 0.56f * scale, spot)
        }
    }

    /** The grain: long wavy lines running across the board, with a few knots. */
    override fun DrawScope.drawFinish(extent: Size, unit: Float) {
        val random = Random(id.hashCode())
        val width = maxOf(0.75.dp.toPx(), unit * 0.025f)
        var y = 0f
        while (y < extent.height) {
            val path = Path()
            val phase = random.nextFloat() * 6f
            val amplitude = unit * (0.04f + random.nextFloat() * 0.08f)
            val wavelength = unit * (2.5f + random.nextFloat() * 3f)
            var x = 0f
            path.moveTo(0f, y)
            while (x <= extent.width) {
                x += unit * 0.25f
                path.lineTo(x, y + amplitude * sin(phase + x / wavelength * 2 * PI.toFloat()))
            }
            drawPath(path, grain.copy(alpha = 0.10f + random.nextFloat() * 0.12f), style = Stroke(width))
            y += unit * (0.12f + random.nextFloat() * 0.16f)
        }
        repeat(5) {
            val knot = Offset(random.nextFloat() * extent.width, random.nextFloat() * extent.height)
            val size = Size(unit * (0.5f + random.nextFloat() * 0.5f), unit * (0.18f + random.nextFloat() * 0.12f))
            drawOval(grain.copy(alpha = 0.22f), knot, size)
            drawOval(grain.copy(alpha = 0.18f), knot - Offset(size.width * 0.35f, size.height * 0.6f), size * 1.7f, style = Stroke(width))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Stone
// ---------------------------------------------------------------------------------------------

/**
 * A stone board: each square a bevelled slab of [slab] set in [mortar], the seats' slabs stone in their colour, and a
 * speckle over the lot. The safe squares' stars are carved in.
 */
class StoneBoardStyle(id: String, private val slab: Color, private val mortar: Color, private val fleck: Color) :
    LayeredBoardStyle(id, slab) {
    override val plain: Color = slab
    override val court: Color = lerp(slab, Color.White, 0.12f)
    override val line: Color = mortar
    override fun seatTone(colour: Color): Color = lerp(colour, slab, 0.16f)

    override fun DrawScope.ground(extent: Size) = drawRect(mortar, size = extent)

    override fun DrawScope.drawSquare(topLeft: Offset, unit: Float, fill: Color, seat: Boolean) = drawSlab(squareRect(topLeft, unit), unit, fill)

    private fun DrawScope.drawSlab(rect: Rect, unit: Float, fill: Color) {
        val gap = unit * 0.04f
        val inner = rect.deflate(gap)
        drawRect(fill, inner.topLeft, inner.size)
        val bevel = unit * 0.07f
        val light = Path().apply {
            moveTo(inner.left, inner.bottom); lineTo(inner.left, inner.top); lineTo(inner.right, inner.top)
            lineTo(inner.right - bevel, inner.top + bevel); lineTo(inner.left + bevel, inner.top + bevel); lineTo(inner.left + bevel, inner.bottom - bevel)
            close()
        }
        val dark = Path().apply {
            moveTo(inner.left, inner.bottom); lineTo(inner.right, inner.bottom); lineTo(inner.right, inner.top)
            lineTo(inner.right - bevel, inner.top + bevel); lineTo(inner.right - bevel, inner.bottom - bevel); lineTo(inner.left + bevel, inner.bottom - bevel)
            close()
        }
        drawPath(light, Color.White.copy(alpha = 0.22f))
        drawPath(dark, Color.Black.copy(alpha = 0.22f))
    }

    override fun DrawScope.drawSafeMark(centre: Offset, unit: Float) {
        drawPath(starPath(centre + Offset(unit * 0.03f, unit * 0.03f), unit * 0.34f), Color.White.copy(alpha = 0.28f))
        drawPath(starPath(centre, unit * 0.34f), Color.Black.copy(alpha = 0.42f))
    }

    override fun DrawScope.drawYard(topLeft: Offset, unit: Float, colour: Color, spots: List<Offset>) {
        drawSlab(Rect(topLeft, Size(ClassicBoardLayout.YARD_SIZE * unit, ClassicBoardLayout.YARD_SIZE * unit)), unit, colour)
        drawRoundRectCourt(topLeft, unit)
        for (spot in spots) {
            drawCircle(Color.Black.copy(alpha = 0.22f), unit * 0.62f, spot + Offset(-unit * 0.03f, -unit * 0.03f))
            drawCircle(lerp(colour, court, 0.35f), unit * 0.58f, spot)
        }
    }

    override fun DrawScope.drawYardShape(outline: List<Offset>, court: List<Offset>, spots: List<Offset>, spotRadius: Float, unit: Float, colour: Color) {
        // A slab of the yard's shape, set in the mortar and bevelled as each square is.
        drawBevelledShape(inset(outline, unit * 0.04f), unit * 0.07f, colour, Color.White.copy(alpha = 0.22f), Color.Black.copy(alpha = 0.22f))
        drawPath(court.toPath(), this@StoneBoardStyle.court)
        val scale = spotScale(spotRadius, unit)
        for (spot in spots) {
            drawCircle(Color.Black.copy(alpha = 0.22f), unit * 0.62f * scale, spot + Offset(-unit * 0.03f, -unit * 0.03f))
            drawCircle(lerp(colour, this@StoneBoardStyle.court, 0.35f), unit * 0.58f * scale, spot)
        }
    }

    /** The speckle: fine flecks of [fleck] and of light over every stone. */
    override fun DrawScope.drawFinish(extent: Size, unit: Float) {
        val random = Random(id.hashCode())
        val dot = maxOf(0.6.dp.toPx(), unit * 0.022f)
        repeat(1200) {
            val at = Offset(random.nextFloat() * extent.width, random.nextFloat() * extent.height)
            val colour = if (random.nextBoolean()) fleck else Color.White
            drawCircle(colour.copy(alpha = 0.10f + random.nextFloat() * 0.14f), dot * (0.6f + random.nextFloat()), at)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Metal
// ---------------------------------------------------------------------------------------------

/**
 * A metal board: each square a bevelled, brushed plate of [plate] set in dark [seam]s, the seats' plates enamelled in
 * their colour, the yards riveted at their corners round a sunken court, and every plate brushed. The safe
 * squares' stars are engraved.
 */
class MetalBoardStyle(id: String, private val plate: Color, private val seam: Color) : LayeredBoardStyle(id, plate) {
    private val dark = plate.luminance() < DARK_PLATE
    override val plain: Color = plate
    override val court: Color = lerp(plate, seam, 0.22f)
    override val line: Color = seam
    override fun seatTone(colour: Color): Color = lerp(colour, plate, 0.1f)

    override fun DrawScope.ground(extent: Size) = drawRect(seam, size = extent)

    override fun DrawScope.drawSquare(topLeft: Offset, unit: Float, fill: Color, seat: Boolean) = drawPlate(squareRect(topLeft, unit), unit, fill)

    /** A plate of [fill] in [rect], inside its seam, with its sheen and its bevel lit from the top left. */
    private fun DrawScope.drawPlate(rect: Rect, unit: Float, fill: Color) {
        val inner = rect.deflate(unit * 0.035f)
        drawRect(fill, inner.topLeft, inner.size)
        drawSheen(inner)
        clipRect(inner.left, inner.top, inner.right, inner.bottom) { drawBrushing(inner, unit) }
        val bevel = unit * 0.06f
        val light = Path().apply {
            moveTo(inner.left, inner.bottom); lineTo(inner.left, inner.top); lineTo(inner.right, inner.top)
            lineTo(inner.right - bevel, inner.top + bevel); lineTo(inner.left + bevel, inner.top + bevel); lineTo(inner.left + bevel, inner.bottom - bevel)
            close()
        }
        val shade = Path().apply {
            moveTo(inner.left, inner.bottom); lineTo(inner.right, inner.bottom); lineTo(inner.right, inner.top)
            lineTo(inner.right - bevel, inner.top + bevel); lineTo(inner.right - bevel, inner.bottom - bevel); lineTo(inner.left + bevel, inner.bottom - bevel)
            close()
        }
        drawPath(light, Color.White.copy(alpha = 0.34f))
        drawPath(shade, Color.Black.copy(alpha = 0.26f))
    }

    /** The polish across [bounds]: light at its top left, shadowed at its bottom right. */
    private fun DrawScope.drawSheen(bounds: Rect) = drawRect(
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent, Color.Black.copy(alpha = 0.12f)), bounds.topLeft, bounds.bottomRight),
        bounds.topLeft,
        bounds.size,
    )

    /**
     * The brushing on one plate, [bounds] its extent, cut to it by the caller: fine streaks of light and shade, each set
     * one draw, so that none crosses a seam. Seeded by where the plate is.
     */
    private fun DrawScope.drawBrushing(bounds: Rect, unit: Float) {
        val random = Random(id.hashCode() * 31 + (bounds.left / unit * 37 + bounds.top / unit * 17).roundToInt())
        val streaks = List(4) { Path() }
        repeat(maxOf(1, (bounds.width * bounds.height / (unit * unit) * STREAKS_A_TILE).roundToInt())) {
            val at = Offset(bounds.left + random.nextFloat() * bounds.width, bounds.top + random.nextFloat() * bounds.height)
            val length = unit * (0.3f + random.nextFloat() * 1.2f)
            streaks[random.nextInt(streaks.size)].apply { moveTo(at.x - length / 2, at.y); lineTo(at.x + length / 2, at.y) }
        }
        val width = maxOf(0.5.dp.toPx(), unit * 0.012f)
        drawPath(streaks[0], Color.White.copy(alpha = 0.16f), style = Stroke(width))
        drawPath(streaks[1], Color.White.copy(alpha = 0.08f), style = Stroke(width))
        drawPath(streaks[2], Color.Black.copy(alpha = 0.1f), style = Stroke(width))
        drawPath(streaks[3], Color.Black.copy(alpha = 0.05f), style = Stroke(width))
    }

    /** A domed rivet of the board's metal at [at], with its shadow and a glint. */
    private fun DrawScope.drawRivet(at: Offset, unit: Float) {
        val radius = unit * 0.12f
        drawCircle(Color.Black.copy(alpha = 0.4f), radius, at + Offset(unit * 0.025f, unit * 0.025f))
        drawCircle(Brush.radialGradient(listOf(lerp(plate, Color.White, 0.55f), plate, lerp(plate, seam, 0.4f)), at - Offset(radius * 0.35f, radius * 0.35f), radius * 1.4f), radius, at)
    }

    /** A pawn's socket: a hole drilled in the court, its upper rim in shadow. */
    private fun DrawScope.drawSocket(at: Offset, radius: Float, unit: Float, colour: Color) {
        drawCircle(Color.Black.copy(alpha = 0.35f), radius * 1.06f, at + Offset(-unit * 0.03f, -unit * 0.03f))
        drawCircle(lerp(colour, court, 0.35f), radius, at)
    }

    override fun DrawScope.drawStartBorder(topLeft: Offset, unit: Float) {
        val edge = squareRect(topLeft, unit).deflate(unit * 0.1f)
        if (dark) drawLightStartBorder(edge, unit) else drawRect(StartBorder, edge.topLeft, edge.size, style = Stroke(unit * START_BORDER_WIDTH))
    }

    override fun DrawScope.drawSafeMark(centre: Offset, unit: Float) {
        drawPath(starPath(centre + Offset(unit * 0.025f, unit * 0.025f), unit * 0.34f), Color.White.copy(alpha = 0.4f))
        drawPath(starPath(centre, unit * 0.34f), Color.Black.copy(alpha = 0.45f))
    }

    override fun DrawScope.drawYard(topLeft: Offset, unit: Float, colour: Color, spots: List<Offset>) {
        val side = ClassicBoardLayout.YARD_SIZE * unit
        drawPlate(Rect(topLeft, Size(side, side)), unit, colour)
        drawRoundRectCourt(topLeft, unit)
        drawRoundRect(Color.Black.copy(alpha = 0.3f), topLeft + Offset(unit, unit), Size(4 * unit, 4 * unit), CornerRadius(unit * 0.5f), style = Stroke(unit * 0.06f))
        for (corner in listOf(Offset(0.5f, 0.5f), Offset(side / unit - 0.5f, 0.5f), Offset(0.5f, side / unit - 0.5f), Offset(side / unit - 0.5f, side / unit - 0.5f))) {
            drawRivet(topLeft + corner * unit, unit)
        }
        for (spot in spots) drawSocket(spot, unit * 0.58f, unit, colour)
    }

    override fun DrawScope.drawYardShape(outline: List<Offset>, court: List<Offset>, spots: List<Offset>, spotRadius: Float, unit: Float, colour: Color) {
        // A plate of the yard's shape, set in the seams and bevelled as each square is.
        val inner = inset(outline, unit * 0.035f)
        drawBevelledShape(inner, unit * 0.06f, colour, Color.White.copy(alpha = 0.34f), Color.Black.copy(alpha = 0.26f))
        val shape = inner.toPath()
        clipPath(shape) {
            drawSheen(shape.getBounds())
            drawBrushing(shape.getBounds(), unit)
        }
        val sunk = court.toPath()
        drawPath(sunk, this@MetalBoardStyle.court)
        drawPath(sunk, Color.Black.copy(alpha = 0.3f), style = Stroke(unit * 0.06f))
        for (stroke in strokes(inset(outline, unit * 0.5f))) drawRivet(stroke.first(), unit)
        val scale = spotScale(spotRadius, unit)
        for (spot in spots) drawSocket(spot, unit * 0.58f * scale, unit, colour)
    }

    override fun DrawScope.drawHomeTriangle(points: List<Offset>, unit: Float, colour: Color) {
        val triangle = points.toPath()
        drawPath(triangle, colour)
        clipPath(triangle) {
            drawSheen(triangle.getBounds())
            drawBrushing(triangle.getBounds(), unit)
        }
        drawPath(triangle, line, style = Stroke(1.dp.toPx()))
    }

    private companion object {
        /** How dark a plate is, at most, for its start borders to be drawn light. */
        const val DARK_PLATE = 0.3f

        /** How many brush streaks run over a plate, for each tile's worth of it. */
        const val STREAKS_A_TILE = 5f
    }
}

// ---------------------------------------------------------------------------------------------
// Neon
// ---------------------------------------------------------------------------------------------

/**
 * A dark board in glowing lines: the plain squares outlined in [tube], the seats' squares lit in their own colour, and
 * the safe squares' stars in [star].
 */
class NeonBoardStyle(id: String, private val dark: Color, private val tube: Color, private val star: Color) :
    LayeredBoardStyle(id, tube) {
    override val plain: Color = lerp(dark, Color.White, 0.05f)
    override val court: Color = dark
    override val line: Color = tube
    override fun DrawScope.ground(extent: Size) = drawRect(dark, size = extent)

    private fun DrawScope.glow(unit: Float, colour: Color, draw: DrawScope.(Stroke, Color) -> Unit) {
        draw(Stroke(unit * 0.16f), colour.copy(alpha = 0.18f))
        draw(Stroke(unit * 0.08f), colour.copy(alpha = 0.35f))
        draw(Stroke(maxOf(1.dp.toPx(), unit * 0.035f)), lerp(colour, Color.White, 0.35f))
    }

    override fun DrawScope.drawSquare(topLeft: Offset, unit: Float, fill: Color, seat: Boolean) {
        val inner = squareRect(topLeft, unit).deflate(unit * 0.1f)
        val tubeColour = if (seat) fill else tube
        drawRect(if (seat) fill.copy(alpha = 0.32f) else fill, inner.topLeft, inner.size)
        glow(unit, tubeColour) { stroke, colour -> drawRect(colour, inner.topLeft, inner.size, style = stroke) }
    }

    /** A white tube inside the square's own. */
    override fun DrawScope.drawStartBorder(topLeft: Offset, unit: Float) {
        val inner = squareRect(topLeft, unit).deflate(unit * 0.1f)
        glow(unit, Color.White) { stroke, colour -> drawRect(colour, inner.topLeft, inner.size, style = stroke) }
    }

    override fun DrawScope.drawSafeMark(centre: Offset, unit: Float) {
        val path = starPath(centre, unit * 0.3f)
        glow(unit * 0.7f, star) { stroke, colour -> drawPath(path, colour, style = stroke) }
    }

    override fun DrawScope.drawYard(topLeft: Offset, unit: Float, colour: Color, spots: List<Offset>) {
        val outer = Rect(topLeft, Size(ClassicBoardLayout.YARD_SIZE * unit, ClassicBoardLayout.YARD_SIZE * unit)).deflate(unit * 0.15f)
        drawRect(colour.copy(alpha = 0.16f), outer.topLeft, outer.size)
        glow(unit, colour) { stroke, c -> drawRect(c, outer.topLeft, outer.size, style = stroke) }
        drawRoundRectCourt(topLeft, unit)
        for (spot in spots) glow(unit * 0.8f, colour) { stroke, c -> drawCircle(c, unit * 0.55f, spot, style = stroke) }
    }

    override fun DrawScope.drawYardShape(outline: List<Offset>, court: List<Offset>, spots: List<Offset>, spotRadius: Float, unit: Float, colour: Color) {
        val tubeShape = inset(outline, unit * 0.15f).toPath()
        drawPath(tubeShape, colour.copy(alpha = 0.16f))
        glow(unit, colour) { stroke, c -> drawPath(tubeShape, c, style = stroke) }
        drawPath(court.toPath(), this@NeonBoardStyle.court)
        val scale = spotScale(spotRadius, unit)
        for (spot in spots) glow(unit * 0.8f, colour) { stroke, c -> drawCircle(c, unit * 0.55f * scale, spot, style = stroke) }
    }

    override fun DrawScope.drawHomeTriangle(points: List<Offset>, unit: Float, colour: Color) {
        val triangle = points.toPath()
        drawPath(triangle, colour.copy(alpha = 0.3f))
        clipPath(triangle) { glow(unit, colour) { stroke, c -> drawPath(triangle, c, style = stroke) } }
    }
}

// ---------------------------------------------------------------------------------------------
// Ocean
// ---------------------------------------------------------------------------------------------

/**
 * A seaside board: a track of [sand] squares edged in [shore], courts of rippling [water], and a [starfish] on each
 * safe square.
 */
class OceanBoardStyle(
    id: String,
    private val sand: Color,
    private val shore: Color,
    private val water: Color,
    private val starfish: Color,
) : LayeredBoardStyle(id, water) {
    override val plain: Color = sand
    override val court: Color = water
    override val line: Color = shore

    override fun DrawScope.drawSquare(topLeft: Offset, unit: Float, fill: Color, seat: Boolean) {
        drawRect(fill, topLeft, Size(unit, unit))
        if (!seat) {
            // A grain or two of the sand.
            val random = Random((topLeft.x * 31 + topLeft.y).toInt())
            repeat(3) {
                val at = topLeft + Offset(random.nextFloat() * unit, random.nextFloat() * unit)
                drawCircle(shore.copy(alpha = 0.18f), unit * 0.025f, at)
            }
        }
        drawRect(shore.copy(alpha = 0.55f), topLeft, Size(unit, unit), style = Stroke(1.dp.toPx()))
    }

    override fun DrawScope.drawSafeMark(centre: Offset, unit: Float) {
        val body = starPath(centre, unit * 0.38f, inner = 0.42f)
        drawPath(body, starfish)
        drawPath(body, lerp(starfish, Color.Black, 0.35f), style = Stroke(maxOf(0.75.dp.toPx(), unit * 0.03f)))
        drawCircle(lerp(starfish, Color.White, 0.5f), unit * 0.05f, centre)
    }

    override fun DrawScope.drawYard(topLeft: Offset, unit: Float, colour: Color, spots: List<Offset>) {
        drawRect(colour, topLeft, Size(ClassicBoardLayout.YARD_SIZE * unit, ClassicBoardLayout.YARD_SIZE * unit))
        drawRect(shore.copy(alpha = 0.55f), topLeft, Size(ClassicBoardLayout.YARD_SIZE * unit, ClassicBoardLayout.YARD_SIZE * unit), style = Stroke(1.dp.toPx()))
        drawRoundRectCourt(topLeft, unit)
        // Ripples across the water.
        val court = Rect(topLeft + Offset(unit, unit), Size(4 * unit, 4 * unit))
        val random = Random(topLeft.hashCode())
        clipRect(court.left, court.top, court.right, court.bottom) {
            for (row in 0..9) {
                val y = court.top + (row + 0.5f) * unit * 0.4f
                val shift = random.nextFloat() * unit * 0.6f
                var x = court.left - shift
                while (x < court.right) {
                    val path = Path().apply {
                        moveTo(x, y)
                        quadraticTo(x + unit * 0.15f, y - unit * 0.1f, x + unit * 0.3f, y)
                    }
                    drawPath(path, Color.White.copy(alpha = 0.35f), style = Stroke(maxOf(0.75.dp.toPx(), unit * 0.03f), cap = StrokeCap.Round))
                    x += unit * (0.7f + random.nextFloat() * 0.3f)
                }
            }
        }
        for (spot in spots) {
            drawCircle(sand, unit * 0.6f, spot)
            drawCircle(colour.copy(alpha = 0.5f), unit * 0.6f, spot, style = Stroke(unit * 0.06f))
        }
    }

    override fun DrawScope.drawYardShape(outline: List<Offset>, court: List<Offset>, spots: List<Offset>, spotRadius: Float, unit: Float, colour: Color) {
        val shape = outline.toPath()
        drawPath(shape, colour)
        drawPath(shape, shore.copy(alpha = 0.55f), style = Stroke(1.dp.toPx()))
        val water = court.toPath()
        drawPath(water, this@OceanBoardStyle.court)
        // Ripples across the water, as the classic yard's.
        val bounds = water.getBounds()
        val random = Random(outline.first().hashCode())
        clipPath(water) {
            var y = bounds.top + unit * 0.2f
            while (y < bounds.bottom) {
                val shift = random.nextFloat() * unit * 0.6f
                var x = bounds.left - shift
                while (x < bounds.right) {
                    val path = Path().apply {
                        moveTo(x, y)
                        quadraticTo(x + unit * 0.15f, y - unit * 0.1f, x + unit * 0.3f, y)
                    }
                    drawPath(path, Color.White.copy(alpha = 0.35f), style = Stroke(maxOf(0.75.dp.toPx(), unit * 0.03f), cap = StrokeCap.Round))
                    x += unit * (0.7f + random.nextFloat() * 0.3f)
                }
                y += unit * 0.4f
            }
        }
        val scale = spotScale(spotRadius, unit)
        for (spot in spots) {
            drawCircle(sand, unit * 0.6f * scale, spot)
            drawCircle(colour.copy(alpha = 0.5f), unit * 0.6f * scale, spot, style = Stroke(unit * 0.06f))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Starry
// ---------------------------------------------------------------------------------------------

/**
 * A night-sky board: [sky] squares ruled in [silver], courts of deeper [night] full of stars, and a gold star on each
 * safe square.
 */
class StarryBoardStyle(
    id: String,
    private val sky: Color,
    private val night: Color,
    private val silver: Color,
    private val gold: Color,
) : LayeredBoardStyle(id, sky) {
    override val plain: Color = sky
    override val court: Color = night
    override val line: Color = silver

    override fun DrawScope.drawSquare(topLeft: Offset, unit: Float, fill: Color, seat: Boolean) {
        drawRect(fill, topLeft, Size(unit, unit))
        drawRect(silver.copy(alpha = 0.45f), topLeft, Size(unit, unit), style = Stroke(1.dp.toPx()))
    }

    override fun DrawScope.drawSafeMark(centre: Offset, unit: Float) {
        drawCircle(gold.copy(alpha = 0.18f), unit * 0.45f, centre)
        drawPath(starPath(centre, unit * 0.36f), gold)
    }

    /** Edged in night, so that gold shows on yellow. */
    override fun DrawScope.drawClaimedMark(centre: Offset, unit: Float) {
        val star = starPath(centre, unit * 0.36f)
        drawPath(star, gold)
        drawPath(star, night, style = Stroke(maxOf(1.dp.toPx(), unit * 0.05f), join = StrokeJoin.Round))
    }

    override fun DrawScope.drawYard(topLeft: Offset, unit: Float, colour: Color, spots: List<Offset>) {
        drawRect(colour, topLeft, Size(ClassicBoardLayout.YARD_SIZE * unit, ClassicBoardLayout.YARD_SIZE * unit))
        drawRoundRectCourt(topLeft, unit)
        val court = Rect(topLeft + Offset(unit, unit), Size(4 * unit, 4 * unit))
        val random = Random(topLeft.hashCode())
        clipRect(court.left, court.top, court.right, court.bottom) {
            repeat(40) {
                val at = Offset(court.left + random.nextFloat() * court.width, court.top + random.nextFloat() * court.height)
                drawCircle(Color.White.copy(alpha = 0.3f + random.nextFloat() * 0.6f), unit * (0.015f + random.nextFloat() * 0.03f), at)
            }
            repeat(3) {
                val at = Offset(court.left + random.nextFloat() * court.width, court.top + random.nextFloat() * court.height)
                drawPath(starPath(at, unit * 0.14f, points = 4, inner = 0.25f), silver)
            }
        }
        for (spot in spots) drawCircle(silver.copy(alpha = 0.5f), unit * 0.58f, spot, style = Stroke(unit * 0.05f))
    }

    override fun DrawScope.drawYardShape(outline: List<Offset>, court: List<Offset>, spots: List<Offset>, spotRadius: Float, unit: Float, colour: Color) {
        drawPath(outline.toPath(), colour)
        val sky = court.toPath()
        drawPath(sky, this@StarryBoardStyle.court)
        // The classic yard's stars, as many to the same area.
        val bounds = sky.getBounds()
        val random = Random(outline.first().hashCode())
        clipPath(sky) {
            repeat((40 * bounds.width * bounds.height / (16 * unit * unit)).toInt()) {
                val at = Offset(bounds.left + random.nextFloat() * bounds.width, bounds.top + random.nextFloat() * bounds.height)
                drawCircle(Color.White.copy(alpha = 0.3f + random.nextFloat() * 0.6f), unit * (0.015f + random.nextFloat() * 0.03f), at)
            }
            repeat(3) {
                val at = Offset(bounds.left + random.nextFloat() * bounds.width, bounds.top + random.nextFloat() * bounds.height)
                drawPath(starPath(at, unit * 0.14f, points = 4, inner = 0.25f), silver)
            }
        }
        val scale = spotScale(spotRadius, unit)
        for (spot in spots) drawCircle(silver.copy(alpha = 0.5f), unit * 0.58f * scale, spot, style = Stroke(unit * 0.05f))
    }

    /** A sprinkle of faint stars over the plain squares. */
    override fun DrawScope.drawFinish(extent: Size, unit: Float) {
        val random = Random(id.hashCode())
        repeat(160) {
            val at = Offset(random.nextFloat() * extent.width, random.nextFloat() * extent.height)
            drawCircle(Color.White.copy(alpha = 0.12f + random.nextFloat() * 0.2f), unit * (0.01f + random.nextFloat() * 0.02f), at)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Paper
// ---------------------------------------------------------------------------------------------

/**
 * A board drawn by hand on squared [paper]: sketchy [pencil] lines, the seats coloured in with crayon hatching, and a
 * pencilled star on each safe square.
 */
class PaperBoardStyle(id: String, private val paper: Color, private val pencil: Color, private val ruling: Color) :
    LayeredBoardStyle(id, paper) {
    override val plain: Color = paper
    override val court: Color = paper
    override val line: Color = pencil

    /** The paper and its faint squared ruling, two lines to a classic board's square. */
    override fun DrawScope.ground(extent: Size) {
        drawRect(paper, size = extent)
        val lines = ClassicBoardLayout.SIZE * 2
        val step = extent.width / lines
        val width = maxOf(0.5.dp.toPx(), step * 0.03f)
        for (i in 1..<lines) {
            drawLine(ruling, Offset(i * step, 0f), Offset(i * step, extent.height), width)
            drawLine(ruling, Offset(0f, i * step), Offset(extent.width, i * step), width)
        }
    }

    /** Crayon: a pale wash of [colour] with hatching over it, inside [clip]. */
    private fun DrawScope.hatch(bounds: Rect, unit: Float, colour: Color, clip: Path? = null) {
        val draw: DrawScope.() -> Unit = {
            drawRect(lerp(colour, paper, 0.55f), bounds.topLeft, bounds.size)
            val step = unit * 0.16f
            var d = -bounds.height
            val random = Random((bounds.left * 7 + bounds.top * 13).toInt())
            while (d < bounds.width) {
                val wobble = (random.nextFloat() - 0.5f) * step * 0.4f
                drawLine(
                    colour.copy(alpha = 0.8f),
                    Offset(bounds.left + d + wobble, bounds.bottom),
                    Offset(bounds.left + d + bounds.height + wobble, bounds.top),
                    unit * 0.065f,
                    cap = StrokeCap.Round,
                )
                d += step
            }
        }
        if (clip != null) clipPath(clip, block = draw) else clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom, block = draw)
    }

    /** A pencil line from [from] to [to], run a little past each end and off true. */
    private fun DrawScope.pencilLine(from: Offset, to: Offset, unit: Float, random: Random) = pencilLine(listOf(from, to), unit, random)

    /** [pencilLine] through each of [points], a straight line or a curve. */
    private fun DrawScope.pencilLine(points: List<Offset>, unit: Float, random: Random) {
        fun jitter() = Offset((random.nextFloat() - 0.5f) * unit * 0.06f, (random.nextFloat() - 0.5f) * unit * 0.06f)
        fun along(from: Offset, to: Offset) = (to - from) / (to - from).getDistance()
        val colour = pencil.copy(alpha = 0.7f + random.nextFloat() * 0.2f)
        val start = points.first() - along(points[0], points[1]) * (unit * 0.05f * random.nextFloat()) + jitter()
        val end = points.last() + along(points[points.lastIndex - 1], points.last()) * (unit * 0.05f * random.nextFloat()) + jitter()
        val width = maxOf(1.dp.toPx(), unit * 0.028f)
        if (points.size == 2) {
            drawLine(colour, start, end, width, cap = StrokeCap.Round)
        } else {
            val curve = Path().apply {
                moveTo(start.x, start.y)
                points.subList(1, points.lastIndex).forEach { lineTo(it.x, it.y) }
                lineTo(end.x, end.y)
            }
            drawPath(curve, colour, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    /** Gone over in pencil, three times. */
    override fun DrawScope.drawStartBorder(topLeft: Offset, unit: Float) {
        for (i in 0..2) pencilRect(squareRect(topLeft, unit).deflate(unit * (0.08f + 0.03f * i)), unit)
    }

    private fun DrawScope.pencilRect(rect: Rect, unit: Float) {
        val random = Random((rect.left * 3 + rect.top * 5 + rect.width).toInt())
        pencilLine(rect.topLeft, rect.topRight, unit, random)
        pencilLine(rect.topRight, rect.bottomRight, unit, random)
        pencilLine(rect.bottomRight, rect.bottomLeft, unit, random)
        pencilLine(rect.bottomLeft, rect.topLeft, unit, random)
    }

    override fun DrawScope.drawSquare(topLeft: Offset, unit: Float, fill: Color, seat: Boolean) {
        val rect = squareRect(topLeft, unit)
        when {
            seat -> hatch(rect, unit, fill)
            // A star square, washed over: a plain one is bare paper.
            fill != plain -> drawRect(fill, rect.topLeft, rect.size)
        }
        pencilRect(rect, unit)
    }

    override fun DrawScope.drawSafeMark(centre: Offset, unit: Float) {
        drawPath(starPath(centre, unit * 0.34f), pencil.copy(alpha = 0.85f), style = Stroke(maxOf(1.dp.toPx(), unit * 0.035f)))
    }

    override fun DrawScope.drawYard(topLeft: Offset, unit: Float, colour: Color, spots: List<Offset>) {
        val outer = Rect(topLeft, Size(ClassicBoardLayout.YARD_SIZE * unit, ClassicBoardLayout.YARD_SIZE * unit))
        hatch(outer, unit, colour)
        val court = Rect(topLeft + Offset(unit, unit), Size(4 * unit, 4 * unit))
        drawRect(paper, court.topLeft, court.size)
        pencilRect(outer, unit)
        pencilRect(court, unit)
        for (spot in spots) drawCircle(pencil.copy(alpha = 0.7f), unit * 0.58f, spot, style = Stroke(maxOf(1.dp.toPx(), unit * 0.028f)))
    }

    override fun DrawScope.drawYardShape(outline: List<Offset>, court: List<Offset>, spots: List<Offset>, spotRadius: Float, unit: Float, colour: Color) {
        val shape = outline.toPath()
        hatch(shape.getBounds(), unit, colour, clip = shape)
        drawPath(court.toPath(), paper)
        pencilShape(outline, unit)
        pencilShape(court, unit)
        val scale = spotScale(spotRadius, unit)
        for (spot in spots) drawCircle(pencil.copy(alpha = 0.7f), unit * 0.58f * scale, spot, style = Stroke(maxOf(1.dp.toPx(), unit * 0.028f)))
    }

    /** A pencil line along each side of [outline], a round side being one. */
    private fun DrawScope.pencilShape(outline: List<Offset>, unit: Float) {
        val random = Random(outline.first().hashCode())
        strokes(outline).forEach { pencilLine(it, unit, random) }
    }

    override fun DrawScope.drawHomeTriangle(points: List<Offset>, unit: Float, colour: Color) {
        val triangle = points.toPath()
        hatch(triangle.getBounds(), unit, colour, clip = triangle)
        drawPath(triangle, pencil.copy(alpha = 0.8f), style = Stroke(maxOf(1.dp.toPx(), unit * 0.028f)))
    }
}

// ---------------------------------------------------------------------------------------------
// Retro
// ---------------------------------------------------------------------------------------------

/** The safe square's star on Retro's grid: 9 pixels square, a row a string. */
private val PixelStar = listOf(
    "....#....",
    "....#....",
    "...###...",
    "#########",
    ".#######.",
    "..#####..",
    ".###.###.",
    ".##...##.",
    "#.......#",
)

/** How many of Retro's pixels make one square. */
private const val RETRO_PIXELS = 10

/**
 * A pixel-art board on a grid of [RETRO_PIXELS] pixels a square: [block] squares bevelled like an old console's tiles,
 * set on [screen], with pixel stars, pixel spots, and stepped home triangles.
 */
class RetroBoardStyle(id: String, private val block: Color, private val screen: Color) : LayeredBoardStyle(id, screen) {
    override val plain: Color = block
    // Between the block and its star, so both show.
    override val safeFill: Color = lerp(block, screen, 0.27f)
    override val court: Color = screen
    override val line: Color = Color.Black

    override fun DrawScope.ground(extent: Size) = drawRect(screen, size = extent)

    /** A bevelled block filling [cells] squares across from [topLeft]. */
    private fun DrawScope.bevel(topLeft: Offset, unit: Float, fill: Color, cells: Int = 1) {
        val p = unit / RETRO_PIXELS
        val side = cells * unit
        drawRect(Color.Black, topLeft, Size(side, side))
        drawRect(fill, topLeft + Offset(p, p), Size(side - 2 * p, side - 2 * p))
        drawRect(lerp(fill, Color.White, 0.45f), topLeft + Offset(p, p), Size(side - 2 * p, p))
        drawRect(lerp(fill, Color.White, 0.45f), topLeft + Offset(p, p), Size(p, side - 2 * p))
        drawRect(lerp(fill, Color.Black, 0.35f), topLeft + Offset(p, side - 2 * p), Size(side - 2 * p, p))
        drawRect(lerp(fill, Color.Black, 0.35f), topLeft + Offset(side - 2 * p, p), Size(p, side - 2 * p))
    }

    override fun DrawScope.drawSquare(topLeft: Offset, unit: Float, fill: Color, seat: Boolean) = bevel(topLeft, unit, fill)

    /** A white pixel all round in place of the bevel, and a black one inside it. */
    override fun DrawScope.drawStartBorder(topLeft: Offset, unit: Float) {
        val p = unit / RETRO_PIXELS
        for ((inset, colour) in listOf(1 to Color.White, 2 to Color.Black)) {
            val ring = squareRect(topLeft, unit).deflate((inset + 0.5f) * p)
            drawRect(colour, ring.topLeft, ring.size, style = Stroke(p))
        }
    }

    override fun DrawScope.drawSafeMark(centre: Offset, unit: Float) {
        val p = unit / RETRO_PIXELS
        val origin = centre - Offset(p * PixelStar.size / 2f, p * PixelStar.size / 2f)
        PixelStar.forEachIndexed { row, pixels ->
            pixels.forEachIndexed { column, pixel ->
                if (pixel == '#') drawRect(screen, origin + Offset(column * p, row * p), Size(p, p))
            }
        }
    }

    /** A disc [radius] pixels across at [centre], snapped to the pixel grid. */
    private fun DrawScope.pixelDisc(centre: Offset, radius: Int, p: Float, colour: Color) {
        for (row in -radius..<radius) {
            for (column in -radius..<radius) {
                val dx = column + 0.5f
                val dy = row + 0.5f
                if (dx * dx + dy * dy <= radius * radius) {
                    val x = ((centre.x / p).toInt() + column) * p
                    val y = ((centre.y / p).toInt() + row) * p
                    drawRect(colour, Offset(x, y), Size(p, p))
                }
            }
        }
    }

    override fun DrawScope.drawYard(topLeft: Offset, unit: Float, colour: Color, spots: List<Offset>) {
        val p = unit / RETRO_PIXELS
        bevel(topLeft, unit, colour, cells = ClassicBoardLayout.YARD_SIZE)
        val court = topLeft + Offset(unit, unit)
        drawRect(Color.Black, court - Offset(p, p), Size(4 * unit + 2 * p, 4 * unit + 2 * p))
        drawRect(screen, court, Size(4 * unit, 4 * unit))
        for (spot in spots) {
            pixelDisc(spot, 6, p, Color.Black)
            pixelDisc(spot, 5, p, lerp(colour, screen, 0.35f))
        }
    }

    override fun DrawScope.drawYardShape(outline: List<Offset>, court: List<Offset>, spots: List<Offset>, spotRadius: Float, unit: Float, colour: Color) {
        val p = unit / RETRO_PIXELS
        // Stepped to the pixel grid, edged in black, as the homes are.
        steppedShape(outline, p, colour)
        steppedShape(court, p, screen)
        val radius = (6 * spotScale(spotRadius, unit)).roundToInt().coerceAtLeast(3)
        for (spot in spots) {
            pixelDisc(spot, radius, p, Color.Black)
            pixelDisc(spot, radius - 1, p, lerp(colour, screen, 0.35f))
        }
    }

    override fun DrawScope.drawHomeTriangle(points: List<Offset>, unit: Float, colour: Color) {
        steppedShape(points, unit / RETRO_PIXELS, colour)
    }

    /** Every [p]-pixel whose centre is inside the convex [points], in [colour], edged in black. */
    private fun DrawScope.steppedShape(points: List<Offset>, p: Float, colour: Color) {
        val bounds = points.toPath().getBounds()
        val columns = (bounds.width / p).toInt() + 1
        val rows = (bounds.height / p).toInt() + 1
        val inside = Array(rows) { row -> BooleanArray(columns) { column -> points.encloses(Offset(bounds.left + (column + 0.5f) * p, bounds.top + (row + 0.5f) * p)) } }
        for (row in 0..<rows) for (column in 0..<columns) {
            if (!inside[row][column]) continue
            val edge = row == 0 || column == 0 || row == rows - 1 || column == columns - 1 ||
                !inside[row - 1][column] || !inside[row + 1][column] || !inside[row][column - 1] || !inside[row][column + 1]
            drawRect(if (edge) Color.Black else colour, Offset(bounds.left + column * p, bounds.top + row * p), Size(p, p))
        }
    }
}

/** Whether [point] is inside the convex polygon of these points (on an edge counts). */
private fun List<Offset>.encloses(point: Offset): Boolean {
    fun side(a: Offset, b: Offset) = (b.x - a.x) * (point.y - a.y) - (b.y - a.y) * (point.x - a.x)
    var left = false
    var right = false
    for (i in indices) {
        val side = side(this[i], this[(i + 1) % size])
        if (side > 0f) left = true
        if (side < 0f) right = true
        if (left && right) return false
    }
    return true
}
