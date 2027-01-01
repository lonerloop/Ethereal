package com.music.etherealv2.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import coil3.compose.LocalPlatformContext
import com.music.etherealv2.ui.graphics.argbPixels
import com.music.etherealv2.ui.graphics.forPixelAccess
import com.music.etherealv2.ui.graphics.imageBitmapOf
import com.music.etherealv2.ui.graphics.toImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.music.etherealv2.ui.graphics.ColorUtils
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.size.Scale
import com.music.etherealv2.data.model.CARD_ART_PX
import com.music.etherealv2.data.model.QueueEntryIdentity
import com.music.etherealv2.data.model.ROW_ART_PX
import com.music.etherealv2.data.model.artworkAt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.random.Random

@Immutable
class ArtworkMesh internal constructor(internal val image: ImageBitmap)

@Composable
fun rememberFullArtworkBlurImage(
    imageUrl: String?,
    artPx: Int = CARD_ART_PX,
    prepare: Boolean = true,
): ImageBitmap? = rememberFullArtworkBlurImage(imageUrl, artPx, prepare, seed = null)

@Composable
internal fun rememberFullArtworkBlurImage(
    imageUrl: String?, artPx: Int, prepare: Boolean, seed: ImageBitmap?,
    currentSelectionOnly: Boolean = false,
): ImageBitmap? {
    val context = LocalPlatformContext.current
    var loaded by remember { mutableStateOf(imageUrl to (seed ?: cachedFullArtworkBlur(imageUrl))) }

    LaunchedEffect(imageUrl, artPx, prepare, seed) {
        val image = seed ?: cachedFullArtworkBlur(imageUrl) ?: if (prepare && imageUrl != null) {
            loadFullArtworkBlur(context, imageUrl, artPx)
        } else null
        loaded = imageUrl to image
    }
    return if (currentSelectionOnly && loaded.first != imageUrl) cachedFullArtworkBlur(imageUrl) else loaded.second
}

private suspend fun loadFullArtworkBlur(context: PlatformContext, imageUrl: String, artPx: Int): ImageBitmap? {
    val request = artworkPixelsRequest(context, imageUrl, artPx, FULL_BLUR_SOURCE_PX)
    val result = SingletonImageLoader.get(context).execute(request)
    val bitmap = (result as? SuccessResult)?.image?.toImageBitmap() ?: return null
    val ready = withContext(Dispatchers.Default) { bitmap.boxBlurred(FULL_BLUR_PASSES) }
    fullBlurCache[imageUrl] = ready
    return ready
}

private fun artworkPixelsRequest(
    context: PlatformContext,
    imageUrl: String,
    artPx: Int,
    decodePx: Int,
): ImageRequest = ImageRequest.Builder(context)
    .data(imageUrl.artworkAt(artPx))
    .size(decodePx)
    .forPixelAccess()
    .build()

suspend fun prefetchAutoMixArtwork(
    context: PlatformContext,
    imageUrl: String,
    generation: Long,
    prepareCover: (Long) -> Boolean,
    prepareMiniCover: (Long) -> Boolean,
    isStillArmed: (Long) -> Boolean,
) = coroutineScope {
    if (!isStillArmed(generation) || (!prepareCover(generation) && !prepareMiniCover(generation))) return@coroutineScope
    val loader = SingletonImageLoader.get(context)
    fun wantsCover() = isStillArmed(generation) && prepareCover(generation)
    fun wantsMiniCover() = isStillArmed(generation) && prepareMiniCover(generation)

    val miniJob = launch {
        if (!wantsMiniCover()) return@launch
        val mini = loader.execute(
            ImageRequest.Builder(context)
                .data(imageUrl.artworkAt(ROW_ART_PX))
                .size(ROW_ART_PX)
                .scale(Scale.FILL)
                .precision(Precision.INEXACT)
                .build(),
        )
        if (mini is SuccessResult && wantsMiniCover()) AutoMixPreparedCover.retainMini(generation, mini)
    }

    if (!wantsCover()) return@coroutineScope
    val ambient = PreparedAutoMixAmbient(generation, imageUrl)
    preparedAutoMixAmbient = ambient
    if (meshCache[imageUrl] == null) {
        val request = artworkPixelsRequest(context, imageUrl, ART_PX, MESH_PX)
        val result = loader.execute(request)
        (result as? SuccessResult)?.image?.toImageBitmap()?.let { cacheStillMesh(imageUrl, it) }
    }
    if (!wantsCover()) return@coroutineScope
    ambient.mesh = meshCache[imageUrl]
    if (fullBlurCache[imageUrl] == null) loadFullArtworkBlur(context, imageUrl, ART_PX)
    if (!wantsCover()) return@coroutineScope
    ambient.blur = fullBlurCache[imageUrl]
    val palette = prefetchArtworkPalette(context, imageUrl)
    if (wantsCover()) ambient.palette = palette

    miniJob.join()
    if (!wantsCover()) return@coroutineScope
    val cover = loader.execute(
        playerCoverRequest(context, imageUrl.artworkAt(ART_PX))
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            .build(),
    )
    if (cover is SuccessResult && wantsCover()) AutoMixPreparedCover.retain(generation, cover)
}

@Composable
fun FullArtworkBlurBackdrop(
    image: ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    FullArtworkBlurBackdrop(image, modifier, mix = null, currentIsOutgoing = false)
}

@Composable
internal fun FullArtworkBlurBackdrop(
    image: ImageBitmap?, modifier: Modifier, mix: AutoMixAmbientMix?, currentIsOutgoing: Boolean,
    immediate: Boolean = false,
) {
    Box(modifier = modifier.fillMaxSize().background(FallbackBackdrop)) {
        val history = remember { BlurLayers() }
        val heldTarget = remember(mix) {
            if (mix == null) null else history.target ?: cachedFullArtworkBlur(mix.outgoingUrl)
                ?: image.takeIf { currentIsOutgoing }
        }
        FullBlurTrackFade(if (mix == null) image else heldTarget, history, draw = mix == null, immediate = immediate)
        if (mix != null) {
            val held = remember(mix) {
                history.layers?.map { (bitmap, alpha) -> bitmap to alpha.value }
                    ?: listOfNotNull((cachedFullArtworkBlur(mix.outgoingUrl)
                        ?: image.takeIf { currentIsOutgoing })?.let { it to 1f })
            }
            held.forEach { (bitmap, opacity) ->
                FullBlurImage(bitmap, Modifier.fillMaxSize().graphicsLayer { alpha = opacity })
            }
            mix.prepared?.blur?.let {
                FullBlurImage(it, Modifier.fillMaxSize().graphicsLayer { alpha = mix.ease() })
            }
        }

        Canvas(Modifier.fillMaxSize()) { drawRect(brush = FullArtworkScrim) }
    }
}

private class BlurLayers {
    var target: ImageBitmap? = null
    var layers: List<Pair<ImageBitmap, State<Float>>>? = null
}

@Composable
private fun FullBlurTrackFade(image: ImageBitmap?, history: BlurLayers, draw: Boolean, immediate: Boolean) {
    val fade = updateTransition(image, label = "preparedBackdropImage")
    val visible = remember { mutableStateListOf(fade.currentState) }
    if (immediate || (fade.currentState == fade.targetState && visible.size > 1)) {
        visible.removeAll { it != fade.targetState }
    }
    if (fade.targetState !in visible) visible.add(fade.targetState)
    val layers = visible.mapNotNull { bitmap ->
        key(bitmap) {
            val alpha = fade.animateFloat(transitionSpec = { if (immediate) snap() else tween(320, easing = FastOutSlowInEasing) }) {
                if (it == bitmap) 1f else 0f
            }
            bitmap?.let {
                if (draw) FullBlurImage(it, Modifier.fillMaxSize().graphicsLayer { this.alpha = if (immediate) 1f else alpha.value })
                it to alpha
            }
        }
    }
    SideEffect {
        if (draw) {
            history.target = image
            history.layers = layers
        }
    }
}

@Composable
private fun FullBlurImage(bitmap: ImageBitmap, modifier: Modifier) {
    val painter = remember(bitmap) { BitmapPainter(bitmap) }
    Image(painter = painter, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

@Composable
fun rememberArtworkMesh(
    imageUrl: String?,
    canvasFrame: ImageBitmap? = null,

    artPx: Int = CARD_ART_PX,
): ArtworkMesh? = rememberArtworkMesh(imageUrl, canvasFrame, artPx, seed = null)

@Composable
internal fun rememberArtworkMesh(
    imageUrl: String?, canvasFrame: ImageBitmap?, artPx: Int, seed: ArtworkMesh?,
    clipKey: Any? = imageUrl,
): ArtworkMesh? {
    val context = LocalPlatformContext.current

    var mesh by remember(imageUrl, clipKey) {
        mutableStateOf(seed ?: clipMeshFor(clipKey) ?: imageUrl?.let(meshCache::get))
    }

    LaunchedEffect(imageUrl, artPx, clipKey) {
        if (imageUrl == null || mesh != null) return@LaunchedEffect
        val request = artworkPixelsRequest(context, imageUrl, artPx, MESH_PX)

        repeat(MESH_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(MESH_RETRY_DELAY_MS)
            val result = SingletonImageLoader.get(context).execute(request)
            val bitmap = (result as? SuccessResult)?.image?.toImageBitmap()
            if (bitmap != null) {
                val found = cacheStillMesh(imageUrl, bitmap)
                if (found != null) mesh = found

                return@LaunchedEffect
            }
        }
    }

    LaunchedEffect(imageUrl, clipKey, canvasFrame) {
        val frame = canvasFrame ?: return@LaunchedEffect

        val found = withContext(Dispatchers.Default) {
            if (isLikelyBlackFrame(frame)) null else meshOf(frame, imageUrl?.hashCode() ?: 0)
        } ?: return@LaunchedEffect
        mesh = found
        if (clipKey != null) lastClipMesh = ClipMesh(clipKey, found)
    }
    return mesh
}

@Composable
fun ArtworkMeshBackdrop(
    mesh: ArtworkMesh?,
    modifier: Modifier = Modifier,

    seam: () -> Dp = { 0.dp },

    fallback: Color = FallbackBackdrop,
) {
    ArtworkMeshBackdrop(mesh, modifier, seam, fallback, mix = null)
}

@Composable
internal fun ArtworkMeshBackdrop(
    mesh: ArtworkMesh?, modifier: Modifier, seam: () -> Dp, fallback: Color = FallbackBackdrop,
    mix: AutoMixAmbientMix?, currentIsOutgoing: Boolean = false,
    directSelection: Pair<Long, QueueEntryIdentity>? = null, directStill: Boolean = false,
) {
    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()

    var shown by remember { mutableStateOf(mesh) }
    var incoming by remember { mutableStateOf<ArtworkMesh?>(null) }
    var fadingToFallback by remember { mutableStateOf(false) }
    val fade = remember { Animatable(0f) }
    var appliedDirect by remember { mutableStateOf<Pair<Long, QueueEntryIdentity>?>(null) }
    val immediate = directSelection != null && (appliedDirect != directSelection || directStill)

    LaunchedEffect(mesh, mix, reduceAnimation, directSelection, directStill) {
        if (mix != null) return@LaunchedEffect
        val next = mesh
        if (immediate) {
            shown = next
            incoming = null
            fadingToFallback = false
            appliedDirect = directSelection
            return@LaunchedEffect
        }

        incoming?.let { shown = it }
        incoming = null
        fadingToFallback = false
        val current = shown
        if (next === current) return@LaunchedEffect

        if (current == null || reduceAnimation) {
            shown = next
            return@LaunchedEffect
        }
        incoming = next
        fadingToFallback = next == null
        fade.snapTo(0f)
        fade.animateTo(1f, tween(MESH_FADE_MS, easing = FastOutSlowInEasing))
        shown = next
        incoming = null
        fadingToFallback = false
    }

    val drawn = remember { DrawnMesh() }
    val outgoing = remember(mix) {
        if (mix == null) null else drawn.copy().also {
            if (!it.wasDrawn) it.base = mix.outgoingUrl?.let { url -> clipMeshFor(url) ?: meshCache[url] }
                ?: mesh.takeIf { currentIsOutgoing }
        }
    }
    Canvas(
        modifier = modifier
            .fillMaxSize()

            .background(fallback),
    ) {
        val seamY = seam().toPx().coerceIn(0f, size.height)
        if (outgoing != null && mix != null) {
            outgoing.base?.let { drawMesh(it, seamY, alpha = outgoing.baseAlpha) }
            outgoing.overlay?.let { drawMesh(it, seamY, alpha = outgoing.alpha) }
            mix.prepared?.mesh?.let { drawMesh(it, seamY, alpha = mix.ease()) }
        } else {
            drawn.wasDrawn = true

            drawn.base = if (immediate) mesh else shown
            drawn.baseAlpha = if (!immediate && fadingToFallback) 1f - fade.value else 1f
            drawn.overlay = incoming.takeUnless { immediate }
            drawn.alpha = fade.value
            drawn.base?.let { drawMesh(it, seamY, alpha = drawn.baseAlpha) }
            drawn.overlay?.let { drawMesh(it, seamY, alpha = drawn.alpha) }
        }

        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.06f),
                    Color.Black.copy(alpha = 0.30f),
                ),
            ),
        )
    }
}

private data class DrawnMesh(
    var wasDrawn: Boolean = false,
    var base: ArtworkMesh? = null,
    var baseAlpha: Float = 1f,
    var overlay: ArtworkMesh? = null,
    var alpha: Float = 0f,
)

private fun DrawScope.drawMesh(mesh: ArtworkMesh, seamY: Float, alpha: Float) {
    if (alpha <= 0.001f) return
    val image = mesh.image
    val width = size.width.roundToInt()

    if (seamY > 0.5f) {
        drawImage(
            image = image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(image.width, 1),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(width, seamY.roundToInt()),
            alpha = alpha,
            filterQuality = FilterQuality.Low,
        )
    }

    drawImage(
        image = image,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(image.width, image.height),
        dstOffset = IntOffset(0, seamY.roundToInt()),
        dstSize = IntSize(width, (size.height - seamY).roundToInt()),
        alpha = alpha,
        filterQuality = FilterQuality.Low,
    )
}

private val FullArtworkScrim = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.34f),
    0.55f to Color.Black.copy(alpha = 0.48f),
    1f to Color.Black.copy(alpha = 0.64f),
)

private val FallbackBackdrop = Color(0xFF121212)

private const val FULL_BLUR_SOURCE_PX = 128
private const val FULL_BLUR_PASSES = 3

internal fun cachedFullArtworkBlur(imageUrl: String?): ImageBitmap? = imageUrl?.let(fullBlurCache::get)

private val fullBlurCache = object : LinkedHashMap<String, ImageBitmap>(0, 0.75f, true) {
    override fun removeEldestEntry(eldest: Map.Entry<String, ImageBitmap>) = size > 8
}

private fun ImageBitmap.boxBlurred(passes: Int): ImageBitmap {
    val width = width
    val height = height
    if (width < 2 || height < 2) return this
    var source = argbPixels()
    var target = IntArray(source.size)
    val radius = (minOf(width, height) / 12).coerceAtLeast(2)

    repeat(passes) {
        boxBlurPass(source, target, width, height, radius, horizontal = true)
        boxBlurPass(target, source, width, height, radius, horizontal = false)
    }
    return imageBitmapOf(source, width, height)
}

private fun boxBlurPass(
    source: IntArray,
    target: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    horizontal: Boolean,
) {
    val major = if (horizontal) width else height
    val minor = if (horizontal) height else width
    val window = radius * 2 + 1
    repeat(minor) { fixed ->
        var red = 0
        var green = 0
        var blue = 0
        fun pixel(at: Int): Int {
            val position = at.coerceIn(0, major - 1)
            return if (horizontal) source[fixed * width + position]
            else source[position * width + fixed]
        }
        for (offset in -radius..radius) {
            val color = pixel(offset)
            red += color shr 16 and 0xFF
            green += color shr 8 and 0xFF
            blue += color and 0xFF
        }
        repeat(major) { moving ->
            val index = if (horizontal) fixed * width + moving else moving * width + fixed
            target[index] = argb(
                (red + window / 2) / window,
                (green + window / 2) / window,
                (blue + window / 2) / window,
            )
            val leaving = pixel(moving - radius)
            val entering = pixel(moving + radius + 1)
            red += (entering shr 16 and 0xFF) - (leaving shr 16 and 0xFF)
            green += (entering shr 8 and 0xFF) - (leaving shr 8 and 0xFF)
            blue += (entering and 0xFF) - (leaving and 0xFF)
        }
    }
}

private val meshCache = object : LinkedHashMap<String, ArtworkMesh>(0, 0.75f, true) {
    override fun removeEldestEntry(eldest: Map.Entry<String, ArtworkMesh>) = size > MESH_CACHE_ENTRIES
}

private suspend fun cacheStillMesh(imageUrl: String, bitmap: ImageBitmap): ArtworkMesh? {
    val found = withContext(Dispatchers.Default) { meshOf(bitmap, imageUrl.hashCode()) }
    if (found != null) meshCache[imageUrl] = found
    return found
}

private class ClipMesh(val key: Any, val mesh: ArtworkMesh)

private var lastClipMesh: ClipMesh? = null

private fun clipMeshFor(key: Any?): ArtworkMesh? =
    lastClipMesh?.takeIf { it.key == key }?.mesh

private const val MESH_CACHE_ENTRIES = 64

private const val MESH_PX = 120

private const val MESH_ATTEMPTS = 4

private const val MESH_RETRY_DELAY_MS = 1_500L

private const val MESH_GRID = 6

private const val MESH_TEX = 32

private const val MESH_BLUR_RADIUS = 1
private const val MESH_BLUR_PASSES = 3

private const val MESH_FADE_MS = 900

private const val MESH_SAMPLE = 128

private fun meshOf(source: ImageBitmap, seed: Int): ArtworkMesh? {
    val width = source.width
    val height = source.height
    if (width < 1 || height < 1) return null

    val cols = MESH_GRID.coerceAtMost(width)
    val rows = MESH_GRID.coerceAtMost(height)
    val rowStep = (height / MESH_SAMPLE).coerceAtLeast(1)
    val colStep = (width / MESH_SAMPLE).coerceAtLeast(1)

    val cells = rows * cols
    val red = LongArray(cells)
    val green = LongArray(cells)
    val blue = LongArray(cells)
    val count = IntArray(cells)

    val line = IntArray(width)
    var y = 0
    while (y < height) {
        source.readPixels(line, startX = 0, startY = y, width = width, height = 1)

        val rowBase = ((height - 1 - y) * rows / height) * cols
        var x = 0
        while (x < width) {
            val cell = rowBase + x * cols / width
            val pixel = line[x]
            red[cell] += (pixel shr 16) and 0xFF
            green[cell] += (pixel shr 8) and 0xFF
            blue[cell] += pixel and 0xFF
            count[cell]++
            x += colStep
        }
        y += rowStep
    }

    val grid = IntArray(cells) { cell ->
        val n = count[cell].coerceAtLeast(1)
        argb((red[cell] / n).toInt(), (green[cell] / n).toInt(), (blue[cell] / n).toInt()).lifted()
    }
    val texels = grid.rotatedBelowSeam(cols, rows, seed).resampled(cols, rows, MESH_TEX)
    val scratch = IntArray(texels.size)
    repeat(MESH_BLUR_PASSES) {
        boxBlurPass(texels, scratch, MESH_TEX, MESH_TEX, MESH_BLUR_RADIUS, horizontal = true)
        boxBlurPass(scratch, texels, MESH_TEX, MESH_TEX, MESH_BLUR_RADIUS, horizontal = false)
    }
    return ArtworkMesh(imageBitmapOf(texels, MESH_TEX, MESH_TEX))
}

private fun IntArray.rotatedBelowSeam(cols: Int, rows: Int, seed: Int): IntArray {
    if (rows <= 1) return this
    val random = Random(seed)
    val mirror = random.nextBoolean()
    val shift = random.nextInt(cols)
    val out = copyOf()
    for (row in 1 until rows) {
        val base = row * cols
        for (x in 0 until cols) {
            val src = if (mirror) cols - 1 - x else x
            out[base + x] = this[base + (src + shift) % cols]
        }
    }
    return out
}

private fun IntArray.resampled(cols: Int, rows: Int, size: Int): IntArray {
    val out = IntArray(size * size)
    for (ty in 0 until size) {
        val fy = (ty + 0.5f) / size * rows - 0.5f
        val y0 = floor(fy).toInt().coerceIn(0, rows - 1)
        val y1 = (y0 + 1).coerceAtMost(rows - 1)
        val wy = smoothstep(fy - y0)
        for (tx in 0 until size) {
            val fx = (tx + 0.5f) / size * cols - 0.5f
            val x0 = floor(fx).toInt().coerceIn(0, cols - 1)
            val x1 = (x0 + 1).coerceAtMost(cols - 1)
            val wx = smoothstep(fx - x0)
            val top = lerpArgb(this[y0 * cols + x0], this[y0 * cols + x1], wx)
            val bottom = lerpArgb(this[y1 * cols + x0], this[y1 * cols + x1], wx)
            out[ty * size + tx] = lerpArgb(top, bottom, wy)
        }
    }
    return out
}

private fun smoothstep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private fun lerpArgb(from: Int, to: Int, t: Float): Int {
    if (t <= 0f) return from
    if (t >= 1f) return to
    fun channel(shift: Int): Int {
        val a = (from shr shift) and 0xFF
        val b = (to shr shift) and 0xFF
        return (a + ((b - a) * t)).roundToInt().coerceIn(0, 255)
    }
    return argb(channel(16), channel(8), channel(0))
}

private fun argb(red: Int, green: Int, blue: Int): Int =
    (0xFF shl 24) or (red shl 16) or (green shl 8) or blue

private fun Int.lifted(): Int {
    val hsl = FloatArray(3).also { ColorUtils.colorToHSL(this, it) }
    hsl[1] = (hsl[1] * MESH_VIBRANCE).coerceAtMost(1f)
    hsl[2] = hsl[2].coerceAtLeast(MESH_FLOOR)
    return ColorUtils.HSLToColor(hsl)
}

private const val MESH_VIBRANCE = 1.12f
private const val MESH_FLOOR = 0.045f
