package net.zodac.ludoplus.ui.style

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.coroutines.CoroutineContext
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import net.zodac.ludoplus.data.settings.MotionGroup
import net.zodac.ludoplus.ui.common.LocalFramePaces
import net.zodac.ludoplus.ui.common.ambientMotion

// Pattern painters shared by more than one piece of table art. Each takes a fixed seed rather than
// real randomness, so a pattern is the same every time it's drawn instead of shimmering on every
// recomposition.

/**
 * Scattered pointed stars of varying size and brightness, about one per 44dp square. At [seconds]
 * into a twinkle each star's brightness swells and dims a little, each on its own beat - subtle
 * enough to read as the sky breathing rather than flashing. The default freezes them.
 */
internal fun DrawScope.drawStars(seed: Int, color: Color = Color.White, seconds: Float = 0f) {
    for (star in starField(seed)) {
        val twinkle = 1f - TWINKLE_DEPTH * (0.5f + 0.5f * sin(seconds * star.speed + star.phase))
        drawPath(star.path, color.copy(alpha = star.alpha * twinkle))
    }
}

/** One of [drawStars]' stars: its shape, kept so a twinkle only changes its alpha, and how it twinkles. */
private class Star(val path: Path, val alpha: Float, val phase: Float, val speed: Float)

private data class StarFieldKey(val seed: Int, val size: Size, val density: Float)

/** The stars for [seed] on a surface this size: built once, and kept for the frames after until [releaseCachedSurfaces]. */
private fun DrawScope.starField(seed: Int): List<Star> {
    val key = StarFieldKey(seed, size, density)
    val field = starFields.remove(key) ?: buildStarField(seed).also { starFieldsBuilt++ }
    // Re-added on every use, so the map runs least recently used first.
    starFields[key] = field
    if (starFields.size > STAR_FIELD_CACHE_SIZE) starFields.remove(starFields.keys.first())
    return field
}

private fun DrawScope.buildStarField(seed: Int): List<Star> {
    val random = Random(seed)
    // Its own stream, so the stars stay where they always were.
    val beat = Random(seed + 7919)
    val cell = 44.dp.toPx()
    val count = (size.width * size.height / (cell * cell)).toInt().coerceAtLeast(4)
    return List(count) {
        val centre = Offset(random.nextFloat() * size.width, random.nextFloat() * size.height)
        val radius = (1.3f + random.nextFloat() * 1.9f).dp.toPx()
        val alpha = 0.3f + random.nextFloat() * 0.6f
        val phase = beat.nextFloat() * 2f * PI.toFloat()
        val speed = 0.5f + beat.nextFloat() * 1.1f
        Star(Path().fourPointStar(centre, radius), alpha, phase, speed)
    }
}

// Only ever drawn (and released) on the main thread, so never shared between threads.
private val starFields = LinkedHashMap<StarFieldKey, List<Star>>()

// A board, upright and turned, and the Styles page's tiles of each.
private const val STAR_FIELD_CACHE_SIZE = 8

// How many star fields have been built, not reused from starFields, since the process started.
private var starFieldsBuilt = 0

/** For tests only: how many star fields [drawStars] has built so far, rather than reused. */
internal fun starFieldsBuiltForTest(): Int = starFieldsBuilt

// How far in a star's hollow sides pinch, as a fraction of its points' reach.
private const val STAR_WAIST = 0.3f

/**
 * Rebuilds this path as a star of four long points [reach] out from [centre], with hollow sides so even a small one
 * reads as a star and not a dot. Returns the path, so one can be reused star after star.
 */
internal fun Path.fourPointStar(centre: Offset, reach: Float): Path {
    rewind()
    for (i in 0 until 8) {
        val angle = i * PI.toFloat() / 4f - PI.toFloat() / 2f
        val distance = if (i % 2 == 0) reach else reach * STAR_WAIST
        val x = centre.x + cos(angle) * distance
        val y = centre.y + sin(angle) * distance
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
    return this
}

/**
 * A soft round spot of [colour] at [centre], [radius] out, fading to nothing at its edge. [colour] carries its own
 * strength, so `Color.White.copy(alpha = 0.3f)` is a faint glow. Fades to [Color.Transparent], which dims the colour
 * towards black as it goes; a glow that must stay its own colour all the way out fades to its own zero alpha instead.
 */
internal fun DrawScope.drawSoftSpot(colour: Color, centre: Offset, radius: Float) {
    drawCircle(Brush.radialGradient(listOf(colour, Color.Transparent), center = centre, radius = radius), radius, centre)
}

// How far a star dims at the bottom of its twinkle, as a fraction of its brightness.
private const val TWINKLE_DEPTH = 0.55f

/**
 * Calls [onTick] with the time in seconds on every frame, for as long as it's in the composition - an
 * infinite animation, so it follows the infinite-animation policy (as the backdrop's drift does):
 * where one's in force, as in UI tests, it stops rather than keeping Compose busy forever.
 */
@Composable
internal fun TwinkleClock(group: MotionGroup, onTick: (Float) -> Unit) {
    // No clock at all while [group]'s decoration is still: the art stays as it was drawn.
    if (!ambientMotion(group)) return
    val pace = LocalFramePaces.current.of(group)
    LaunchedEffect(pace) {
        pace.run {
            while (true) {
                // Wrapped so the float stays precise however long the app has been up.
                withInfiniteAnimationFrameNanos { onTick((it / 1_000_000L % 3_600_000L) / 1000f) }
            }
        }
    }
}

/**
 * Polished marble, like a kitchen countertop: soft cloudy mottling in [vein]'s colour, then a few long veins wandering
 * across the surface - each one gently irregular rather than smooth, mostly soft haze with a faint crisp line through
 * it, throwing off thinner branches as it goes. Widths scale with the surface's shorter side, so a die and a whole
 * background get veins in proportion.
 */
internal fun DrawScope.drawMarble(seed: Int, vein: Color) = drawCachedSurface(MarbleSurface(seed, vein)) { paintMarble(seed, vein) }

private data class MarbleSurface(val seed: Int, val vein: Color)

/**
 * A die's patterned surface, [paint]ed once for [key] at this size and then just stamped on every later draw. For a
 * pattern that's costly to paint but never changes - marble veins are dozens of soft, layered strokes along long random
 * walks; frost is hundreds of grains - which a roll would otherwise repaint every frame, slowing the tumble several
 * times over any other dice. [key] must say everything [paint] depends on besides the size.
 */
internal fun DrawScope.drawCachedSurface(key: Any, paint: DrawScope.() -> Unit) {
    cachedSurface(key, paint = paint)?.let { drawImage(it) }
}

/**
 * The image [drawCachedSurface] stamps - [paint]ed once for [key] at this size - for art that draws
 * it in pieces of its own (the Volcano's cone, its top trembling while its foot stays put). Null
 * for an empty size. An [ImageBitmapConfig.Alpha8] one keeps only how much [paint] covers each pixel, a mask:
 * drawn with a paint, it takes the paint's colour or shader.
 */
internal fun DrawScope.cachedSurface(key: Any, config: ImageBitmapConfig = ImageBitmapConfig.Argb8888, paint: DrawScope.() -> Unit): ImageBitmap? {
    val width = ceil(size.width).toInt()
    val height = ceil(size.height).toInt()
    if (width <= 0 || height <= 0) return null
    val sized = SizedSurface(key, width, height, config)
    return keptSurface(sized) ?: paintSurface(sized, this, layoutDirection, paint).also { keepSurface(sized, it) }
}

/**
 * [surface]'s image, [paint]ed on [painting] if it isn't kept already. Once begun it's painted to the end, and kept, even
 * if the caller is cancelled; callers wanting the same one while it's being painted share it.
 */
internal suspend fun paintedSurface(
    surface: SizedSurface,
    painting: CoroutineContext,
    density: Density,
    direction: LayoutDirection,
    paint: DrawScope.() -> Unit,
): ImageBitmap {
    keptSurface(surface)?.let { return it }
    val image = surfacesInHand.getOrPut(surface) { CoroutineScope(painting).async { paintSurface(surface, density, direction, paint) } }.await()
    return keptSurface(surface) ?: image
}

/** [surface] painted afresh: safe on any thread. */
private fun paintSurface(surface: SizedSurface, density: Density, direction: LayoutDirection, paint: DrawScope.() -> Unit): ImageBitmap {
    val image = ImageBitmap(surface.width, surface.height, surface.config)
    CanvasDrawScope().draw(density, direction, Canvas(image), Size(surface.width.toFloat(), surface.height.toFloat()), paint)
    return image
}

/** [surface]'s image, if it's been painted and is still kept. */
internal fun keptSurface(surface: SizedSurface): ImageBitmap? {
    keepSurfacesPainted()
    // Re-added on every use, so the map runs least recently used first.
    val image = surfaceImages.remove(surface) ?: return null
    surfaceImages[surface] = image
    return image
}

/** Keeps every surface [paintedSurface] has finished since this was last called. One that failed is its caller's error. */
@OptIn(ExperimentalCoroutinesApi::class)
private fun keepSurfacesPainted() {
    if (surfacesInHand.isEmpty()) return
    val finished = surfacesInHand.filterValues { it.isCompleted }
    for ((surface, painted) in finished) {
        surfacesInHand.remove(surface)
        if (painted.getCompletionExceptionOrNull() == null) keepSurface(surface, painted.getCompleted())
    }
}

private fun keepSurface(surface: SizedSurface, image: ImageBitmap) {
    surfacesPainted++
    surfaceBytes += surface.bytes
    surfaceImages[surface] = image
    while (surfaceImages.size > SURFACE_CACHE_SIZE || surfaceBytes > SURFACE_CACHE_BYTES) {
        val oldest = surfaceImages.keys.first()
        surfaceImages.remove(oldest)
        surfaceBytes -= oldest.bytes
    }
}

/**
 * Lets go of every surface [drawCachedSurface] has painted and every star field [drawStars] has built, for the platform to
 * call when it's short of memory with the app in the background. Each is made again on its next draw.
 */
fun releaseCachedSurfaces() {
    surfaceImages.clear()
    surfacesInHand.clear()
    surfaceBytes = 0
    starFields.clear()
}

// Only ever looked up, added to, and released on the main thread, so never shared between threads.
private val surfaceImages = LinkedHashMap<SizedSurface, ImageBitmap>()

// What paintedSurface is painting, off the main thread, or has painted and not kept yet. Main thread only, as above.
private val surfacesInHand = HashMap<SizedSurface, Deferred<ImageBitmap>>()

// The pixel memory of everything in surfaceImages.
private var surfaceBytes = 0L

internal data class SizedSurface(val key: Any, val width: Int, val height: Int, val config: ImageBitmapConfig = ImageBitmapConfig.Argb8888) {
    val bytes: Long get() = width.toLong() * height * if (config == ImageBitmapConfig.Alpha8) 1 else BYTES_PER_PIXEL
}

private const val BYTES_PER_PIXEL = 4

// How many surfaces have been painted, not stamped from surfaceImages, since the process started.
private var surfacesPainted = 0

/**
 * For tests only: how many surfaces [drawCachedSurface] and [paintedSurface] have painted so far, rather than stamped from
 * the cache. One painted off the main thread counts once it's finished, whether or not anything has looked it up since.
 * Main thread only.
 */
fun surfacesPaintedForTest(): Int {
    keepSurfacesPainted()
    return surfacesPainted
}

/** For tests only: how many surfaces [paintedSurface] is still painting off the main thread. Main thread only. */
internal fun surfacesInHandForTest(): Int {
    keepSurfacesPainted()
    return surfacesInHand.size
}

// Every face of a die in several patterned styles, with room for another size (the Styles previews) - about 90KB apiece
// at a phone's usual die size - and the Styles pages' board and pawn tiles, about 250KB apiece.
private const val SURFACE_CACHE_SIZE = 192

// And at most this much pixel memory: a whole background is many dice faces' worth (a phone-sized background ~8MB), and
// each size it's drawn at (portrait, landscape, a Styles preview) is kept as its own surface.
private const val SURFACE_CACHE_BYTES = 48L * 1024 * 1024

internal fun DrawScope.paintMarble(seed: Int, vein: Color) {
    val random = Random(seed)
    val w = size.width
    val h = size.height
    val scale = size.minDimension

    // Cloudy mottling: a few large, very faint blooms.
    repeat(5) {
        val centre = Offset(random.nextFloat() * w, random.nextFloat() * h)
        val radius = scale * (0.3f + random.nextFloat() * 0.5f)
        drawCircle(
            Brush.radialGradient(listOf(vein.copy(alpha = 0.07f), Color.Transparent), center = centre, radius = radius),
            radius = radius,
            center = centre,
        )
    }

    val thin = maxOf(scale * 0.006f, 0.6.dp.toPx())
    repeat(4) {
        // Each vein starts on a random edge and sets off in its own direction, so they meander and
        // cross rather than running in parallel stripes.
        val start = when (random.nextInt(4)) {
            0 -> Offset(0f, random.nextFloat() * h)
            1 -> Offset(w, random.nextFloat() * h)
            2 -> Offset(random.nextFloat() * w, 0f)
            else -> Offset(random.nextFloat() * w, h)
        }
        val towardsCentre = atan2(h / 2 - start.y, w / 2 - start.x)
        val heading = towardsCentre + (random.nextFloat() - 0.5f) * 1.2f
        val main = veinPath(random, start, heading, step = scale * 0.025f, bendiness = 0.25f)
        drawVein(main.first, vein, thin * (1f + random.nextFloat()), strong = true)
        // Branches off the main vein, thinner and shorter.
        for (fork in main.second.filterIndexed { i, _ -> i > 2 && random.nextFloat() < 0.12f }) {
            val branch = veinPath(random, fork, heading + (random.nextFloat() - 0.5f) * 1.4f, step = scale * 0.02f, bendiness = 0.3f, maxSteps = 12)
            drawVein(branch.first, vein, thin * 0.6f, strong = false)
        }
    }
}

/**
 * A vein: a random walk from [start] along [heading] (radians), turning up to [bendiness] either
 * way each [step], until it leaves the surface or runs out of [maxSteps]. Returns a smooth curve
 * through the walk and the points along it (for branches to fork from).
 */
private fun DrawScope.veinPath(
    random: Random,
    start: Offset,
    heading: Float,
    step: Float,
    bendiness: Float,
    maxSteps: Int = 200,
): Pair<Path, List<Offset>> {
    val points = mutableListOf(start)
    var angle = heading
    var at = start
    val margin = step * 2
    for (i in 0 until maxSteps) {
        angle += (random.nextFloat() - 0.5f) * 2f * bendiness
        // Pulled gently back towards the original heading, so it wanders but still crosses the surface.
        angle += (heading - angle) * 0.08f
        at += Offset(cos(angle) * step, sin(angle) * step)
        points += at
        if (at.x < -margin || at.y < -margin || at.x > size.width + margin || at.y > size.height + margin) break
    }
    // Curved through the midpoints between walk steps, with each step as the control point, so the
    // vein bends smoothly instead of showing its straight segments.
    val path = Path().apply {
        moveTo(points.first().x, points.first().y)
        for (i in 1 until points.size - 1) {
            val mid = (points[i] + points[i + 1]) / 2f
            quadraticTo(points[i].x, points[i].y, mid.x, mid.y)
        }
        lineTo(points.last().x, points.last().y)
    }
    return path to points
}

/**
 * A vein drawn as a soft haze - many faint strokes of growing width stacked up, which builds into a
 * smooth falloff rather than visible bands - with a faint crisp line through the middle. Real
 * veins read as a soft seam of colour, not a bright crack.
 */
private fun DrawScope.drawVein(path: Path, color: Color, width: Float, strong: Boolean) {
    val haze = if (strong) 0.022f else 0.016f
    for (layer in 1..6) {
        drawPath(path, color.copy(alpha = haze), style = Stroke(width = width * (1f + layer * 1.8f), join = StrokeJoin.Round, cap = StrokeCap.Round))
    }
    drawPath(path, color.copy(alpha = if (strong) 0.22f else 0.16f), style = Stroke(width = width, join = StrokeJoin.Round, cap = StrokeCap.Round))
}

/** A gingham check: see-through bands of [color] both ways, [band] wide, doubling up where they cross. */
internal fun DrawScope.drawGingham(color: Color, band: Float) {
    val period = band * 2
    val check = color.copy(alpha = 0.13f)
    var x = 0f
    while (x < size.width) {
        drawRect(check, topLeft = Offset(x, 0f), size = Size(band, size.height))
        x += period
    }
    var y = 0f
    while (y < size.height) {
        drawRect(check, topLeft = Offset(0f, y), size = Size(size.width, band))
        y += period
    }
}
