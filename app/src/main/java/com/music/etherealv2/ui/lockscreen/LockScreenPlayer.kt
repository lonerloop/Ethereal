package com.music.etherealv2.ui.lockscreen

import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import com.music.etherealv2.ui.player.lockScreenCoverRequest
import com.music.etherealv2.ui.player.lockScreenRendition
import androidx.compose.ui.geometry.Size
import kotlin.math.ceil
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.graphics.asComposePath
import android.graphics.Typeface
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.drawWithCache
import com.music.etherealv2.ui.player.lockScreenTrackSwipe
import com.music.etherealv2.ui.player.rememberLockScreenTrackSwipe
import com.music.etherealv2.ui.player.LockScreenTrackSwipe
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.painter.Painter
import kotlin.math.roundToInt
import com.music.etherealv2.ui.player.vibrantChrome
import com.music.etherealv2.ui.player.VibrantChromeInk
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.foundation.Canvas
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.music.etherealv2.ui.player.LockScreenLyrics
import com.music.etherealv2.playback.PlaybackPosition
import com.music.etherealv2.data.lyrics.LyricsRepository
import com.music.etherealv2.data.lyrics.LyricLine
import com.music.etherealv2.data.lyrics.EmbeddedLyrics
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.material3.MaterialTheme
import com.music.etherealv2.ui.player.additiveChrome
import com.music.etherealv2.ui.player.LockScreenNowPlaying
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import com.music.etherealv2.ui.theme.stableStatusBarInsets
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import coil3.compose.AsyncImage
import com.composables.sfsymbols.SfSymbols
import com.composables.sfsymbols.monochrome.SFFlashlightOffFill
import com.composables.sfsymbols.monochrome.SFFlashlightOnFill
import com.music.etherealv2.R
import com.music.etherealv2.auth.SignedIn
import com.music.etherealv2.data.LikeState
import com.music.etherealv2.data.OfflinePlaylists
import com.music.etherealv2.data.canvas.CanvasSource
import com.music.etherealv2.data.model.LikeStatus
import com.music.etherealv2.data.model.PLAYER_ART_PX
import com.music.etherealv2.data.model.Song
import com.music.etherealv2.data.model.artworkAt
import com.music.etherealv2.data.settings.AppSettings
import com.music.etherealv2.playback.ACTION_TOGGLE_FAVORITE
import com.music.etherealv2.playback.rememberMediaController
import com.music.etherealv2.playback.rememberPlayerState
import com.music.etherealv2.ui.components.optimizedHazeEffect
import com.music.etherealv2.ui.graphics.FADE_CURVE_STOPS
import com.music.etherealv2.ui.graphics.smootherStep
import com.music.etherealv2.ui.player.CanvasArtworkPlayer
import com.music.etherealv2.ui.player.CanvasContentMode
import com.music.etherealv2.ui.player.FullArtworkBlurBackdrop
import com.music.etherealv2.ui.player.PlayerPlatform
import com.music.etherealv2.ui.player.rememberCanvasArtwork
import com.music.etherealv2.ui.player.rememberFullArtworkBlurImage
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeEffectScope
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeSource
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val ART_FADE_FRACTION = 0.42f

private const val ART_TOP_FADE_FRACTION = 0.2f

private fun artTop(cardTop: Dp, screen: Dp, art: Dp): Dp {
    val centre = if (cardTop > 0.dp) cardTop / 2 else screen / 2
    return (centre - art / 2).coerceIn(0.dp, (screen - art).coerceAtLeast(0.dp))
}

private val LYRICS_SIDE_PADDING = 26.dp

private val LYRICS_FADE_TOP = 120.dp
private val LYRICS_FADE_BOTTOM = 80.dp

private const val LIVE_BACKDROP_REFRESH_MS = 100L

private const val LIVE_BACKDROP_CAPTURE_PX = 64

private val UNLOCK_DISTANCE = 110.dp

private const val UNLOCK_FLING_DP_S = 900f

private val CardShape = RoundedCornerShape(30.dp)

@Composable
internal fun LockScreenPlayer(

    unlockCancels: Int,
    onUnlock: () -> Unit,

    quickActions: Boolean,
    torchAvailable: Boolean,
    torchOn: Boolean,
    onToggleTorch: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val largeClock by AppSettings.lockScreenLargeClock.collectAsStateWithLifecycle()
    val controller = rememberMediaController()
    val player = rememberPlayerState(controller)
    val song = player.song

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val lift = remember { Animatable(0f) }
    val unlockPx = with(density) { UNLOCK_DISTANCE.toPx() }
    var unlocking by remember { mutableStateOf(false) }

    var cardTop by remember { mutableStateOf(0.dp) }

    var lyricsOpen by remember { mutableStateOf(LockScreenController.lyricsOpen) }
    val toggleLyrics = {
        lyricsOpen = !lyricsOpen
        LockScreenController.lyricsOpen = lyricsOpen
    }

    LaunchedEffect(unlockCancels) {
        if (unlockCancels == 0) return@LaunchedEffect
        unlocking = false
        lift.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 380f))
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(unlockPx) {

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (unlocking) return@awaitEachGesture
                    val velocity = VelocityTracker()
                    velocity.addPosition(down.uptimeMillis, down.position)
                    var dx = 0f
                    var dy = 0f
                    var claimed = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if (!claimed && change.isConsumed) return@awaitEachGesture
                        val delta = change.positionChangeIgnoreConsumed()
                        dx += delta.x
                        dy += delta.y
                        velocity.addPosition(change.uptimeMillis, change.position)
                        if (!claimed && -dy > touchSlop && abs(dy) > abs(dx) * 1.2f) claimed = true
                        if (claimed) {
                            change.consume()
                            scope.launch { lift.snapTo(dy.coerceAtMost(0f)) }
                        }
                    }
                    if (!claimed) return@awaitEachGesture
                    val flingUp = -velocity.calculateVelocity().y / density.density > UNLOCK_FLING_DP_S
                    if (-lift.value >= unlockPx || flingUp) {
                        unlocking = true
                        scope.launch { lift.animateTo(-size.height * 0.22f, tween(220, easing = FastOutSlowInEasing)) }
                        onUnlock()
                    } else {
                        scope.launch { lift.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 420f)) }
                    }
                }
            },
    ) {
        val width = maxWidth
        val height = maxHeight
        val heightPx = constraints.maxHeight.toFloat()
        val liftShare = { (-lift.value / (heightPx * 0.35f)).coerceIn(0f, 1f) }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = lift.value
                    alpha = 1f - liftShare() * 0.75f
                },
        ) {
            if (song != null) {
                val swipe = rememberLockScreenTrackSwipe(song)
                val liveSong = rememberUpdatedState(song)
                Box(
                    Modifier
                        .fillMaxSize()
                        .lockScreenTrackSwipe(
                            swipe = swipe,
                            song = song,
                            queue = player.queue,
                            queueIndex = player.queueIndex,
                            hasPrevious = player.hasPrevious,
                            hasNext = player.hasNext,
                            currentSong = { liveSong.value },
                            onPrevious = { controller?.seekToPreviousMediaItem() },
                            onNext = { controller?.seekToNextMediaItem() },
                        ),
                ) {
                    LockScreenSleeve(
                        song = song,
                        isPlaying = player.isPlaying,
                        width = width,
                        height = height,
                        largeClock = largeClock,
                        lyricsOpen = lyricsOpen,
                        cardTop = cardTop,
                    ) { haze, spotify ->
                        LockScreenChrome(
                            song = song,
                            controller = controller,
                            isPlaying = player.isPlaying,
                            isLoading = player.isLoading,
                            position = player.position,
                            durationMs = player.durationMs,
                            hasNext = player.hasNext,
                            lyricsOpen = lyricsOpen,
                            onToggleLyrics = toggleLyrics,
                            haze = haze,
                            spotify = spotify,
                            largeClock = largeClock,
                            quickActions = quickActions,
                            torchAvailable = torchAvailable,
                            torchOn = torchOn,
                            onToggleTorch = onToggleTorch,
                            onOpenApp = onOpenApp,
                            onCardTop = { cardTop = it },
                            swipe = swipe,
                        )
                    }
                }
            } else {
                LockScreenClock(largeClock, haze = null, Modifier.align(Alignment.TopCenter).padding(top = clockTop()))
            }
        }

        HomeIndicator(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
                .graphicsLayer { translationY = lift.value * 0.4f },
        )
    }
}

@Composable
private fun clockTop(): Dp =
    stableStatusBarInsets().asPaddingValues().calculateTopPadding() + 42.dp

@Composable
private fun LockScreenSleeve(
    song: Song,
    isPlaying: Boolean,
    width: Dp,
    height: Dp,
    largeClock: Boolean,

    lyricsOpen: Boolean,
    cardTop: Dp,
    chrome: @Composable (haze: HazeState, spotify: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haze = remember { HazeState() }
    val remoteArt = PlayerPlatform.host.rememberRemoteArtworkUrl(song)
    val artworkUrl = remoteArt.artworkAt(PLAYER_ART_PX)
    val blur = rememberFullArtworkBlurImage(remoteArt, PLAYER_ART_PX)
    val tallArtwork by AppSettings.lockScreenTallArtwork.collectAsStateWithLifecycle()
    val animatedArtwork by AppSettings.lockScreenAnimatedArtwork.collectAsStateWithLifecycle()
    val canvas = rememberCanvasArtwork(song).takeIf { animatedArtwork }

    val clip = remember(canvas, width) { canvas?.lockScreenRendition(width) }
    val spotify = clip?.source == CanvasSource.SPOTIFY
    var clipAspect by remember(clip?.url) { mutableFloatStateOf(0f) }
    var clipRendered by remember(clip?.url) { mutableStateOf(false) }
    val clipShowing = clip != null && clipRendered
    val stillAlpha by animateFloatAsState(if (clipShowing) 0f else 1f, tween(450), label = "lockStill")

    val stillHeight = if (tallArtwork) width * 4f / 3f else width
    val clipPortrait = clipAspect > 0f && clipAspect < 1f
    val clipHeight = when {
        spotify -> height
        clipPortrait -> minOf(width / clipAspect, height * 0.8f)
        else -> width
    }
    val stillTop = artTop(cardTop, height, stillHeight)
    val clipTop = artTop(cardTop, height, clipHeight)

    var liveFrame by remember(clip?.url) { mutableStateOf<ImageBitmap?>(null) }
    val followClip = clip != null && !spotify
    val backdropFrame = liveFrame.takeIf { followClip && clipShowing }
    val statusTop = stableStatusBarInsets().asPaddingValues().calculateTopPadding()

    val topBlurHeight = statusTop + if (largeClock) 168.dp else 96.dp

    val lyricsBlur by animateFloatAsState(
        targetValue = if (lyricsOpen) 1f else 0f,
        animationSpec = tween(if (lyricsOpen) 380 else 280, easing = FastOutSlowInEasing),
        label = "lockLyricsBlur",
    )
    val lyricsCollapse by animateFloatAsState(
        targetValue = if (lyricsOpen) 1f else 0f,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "lockLyricsCollapse",
    )
    val compactCoverSize = 56.dp
    val compactCoverTop = statusTop + 12.dp
    val compactCoverStart = 24.dp
    val animatedArtWidth = androidx.compose.ui.unit.lerp(width, compactCoverSize, lyricsCollapse)
    val animatedArtHeight = androidx.compose.ui.unit.lerp(stillHeight, compactCoverSize, lyricsCollapse)
    val animatedArtTop = androidx.compose.ui.unit.lerp(stillTop, compactCoverTop, lyricsCollapse)
    val animatedArtStart = androidx.compose.ui.unit.lerp(0.dp, compactCoverStart, lyricsCollapse)
    val animatedArtCorner = androidx.compose.ui.unit.lerp(0.dp, 10.dp, lyricsCollapse)
    val effectiveStillAlpha = maxOf(stillAlpha, lyricsCollapse)
    val clipLyricsFade = (1f - 2f * lyricsCollapse).coerceIn(0f, 1f)

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(haze)) {
            SleeveBackdrop(blur, backdropFrame, Modifier.fillMaxSize())
            if (clip != null && clipLyricsFade > 0f) {

                val clipBox = if (spotify) Modifier.fillMaxSize() else Modifier
                    .offset(y = clipTop)
                    .fillMaxWidth()
                    .height(clipHeight)
                CanvasArtworkPlayer(
                    canvas = clip,
                    isPlaying = isPlaying,
                    contentMode = CanvasContentMode.CROP,
                    onAspectRatioChanged = { clipAspect = it },
                    portraitRevealBounds = with(density) { IntSize(width.roundToPx(), height.roundToPx()) },
                    onRenderedChanged = { clipRendered = it },
                    frameCapturePx = if (followClip) LIVE_BACKDROP_CAPTURE_PX else 0,
                    refreshFrameEveryMs = LIVE_BACKDROP_REFRESH_MS.takeIf { followClip && isPlaying },
                    onFrameCaptured = { if (followClip) liveFrame = it },
                    bottomFade = if (spotify) 0f else ART_FADE_FRACTION * (width / clipHeight).coerceAtMost(1f),
                    modifier = clipBox.graphicsLayer { alpha = clipLyricsFade },
                )

                if (!spotify && clipShowing) {
                    val clipTopPx = with(density) { clipTop.toPx() }
                    val fadePx = with(density) { (clipHeight * ART_TOP_FADE_FRACTION).toPx() }
                    SleeveBackdrop(
                        blur,
                        backdropFrame,
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = clipLyricsFade
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colorStops = Array(FADE_CURVE_STOPS + 1) { i ->
                                            val t = i / FADE_CURVE_STOPS.toFloat()
                                            t to Color.Black.copy(alpha = 1f - smootherStep(t))
                                        },
                                        startY = clipTopPx,
                                        endY = clipTopPx + fadePx,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            },
                    )
                }
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .height(topBlurHeight)
                .lockGlass(haze, edgeBlurStyle) {
                    mask = Brush.verticalGradient(0f to Color.Black, 0.55f to Color.Black.copy(alpha = 0.6f), 1f to Color.Transparent)
                }
                .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.32f), 1f to Color.Transparent)),
        )

        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(height * 0.42f)
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.5f to Color.Black.copy(alpha = 0.24f), 1f to Color.Black.copy(alpha = 0.52f))),
        )

        if (spotify && clipShowing && clipLyricsFade > 0f) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(height * 0.42f)
                    .graphicsLayer { alpha = clipLyricsFade }
                    .lockGlass(haze, edgeBlurStyle) {
                        mask = Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black, 1f to Color.Black)
                    }
                    .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.38f))),
            )
        }

        if (lyricsBlur > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = lyricsBlur }
                    .lockGlass(haze, lyricsBlurStyle)
                    .background(Color.Black.copy(alpha = 0.22f)),
            )
        }

        if (effectiveStillAlpha > 0f && artworkUrl != null) {
            val coverModifier = Modifier
                .offset(x = animatedArtStart, y = animatedArtTop)
                .size(animatedArtWidth, animatedArtHeight)
                .clip(RoundedCornerShape(animatedArtCorner))
                .graphicsLayer {
                    alpha = effectiveStillAlpha
                    compositingStrategy = CompositingStrategy.Offscreen
                }
            AsyncImage(

                model = lockScreenCoverRequest(context, remoteArt).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = if (lyricsCollapse < 0.5f) {
                    coverModifier.edgeFade(
                        top = ART_TOP_FADE_FRACTION * (1f - lyricsCollapse),
                        bottom = ART_FADE_FRACTION * (1f - lyricsCollapse),
                    )
                } else {
                    coverModifier
                },
            )
        }

        chrome(haze, spotify && clipShowing)
    }
}

@Composable
private fun SleeveBackdrop(blur: ImageBitmap?, frame: ImageBitmap?, modifier: Modifier = Modifier) {
    Box(modifier) {
        FullArtworkBlurBackdrop(blur, Modifier.fillMaxSize())
        val frameAlpha by animateFloatAsState(if (frame != null) 1f else 0f, tween(450), label = "lockLiveBackdrop")
        var shown by remember { mutableStateOf<ImageBitmap?>(null) }
        if (frame != null) shown = frame
        val bitmap = shown
        if (bitmap != null && frameAlpha > 0f) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = frameAlpha
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val radius = LIVE_BACKDROP_BLUR.toPx()
                            renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
                        }
                        clip = true
                    },
            ) {

                val scale = maxOf(size.width / bitmap.width, size.height / bitmap.height)
                val w = bitmap.width * scale
                val h = bitmap.height * scale
                drawImage(
                    image = bitmap,
                    dstOffset = IntOffset(((size.width - w) / 2).roundToInt(), ((size.height - h) / 2).roundToInt()),
                    dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                    filterQuality = FilterQuality.Low,
                )
                drawRect(Color.Black.copy(alpha = 0.3f))
            }
        }
    }
}

private val LIVE_BACKDROP_BLUR = 48.dp

private val lyricsBlurStyle = HazeStyle(
    backgroundColor = Color.Transparent,
    tints = emptyList(),
    blurRadius = 56.dp,
    noiseFactor = 0f,
    fallbackTint = HazeTint(Color.Black.copy(alpha = 0.55f)),
)

@OptIn(ExperimentalHazeApi::class)
private fun Modifier.lockGlass(
    haze: HazeState,
    style: HazeStyle,
    block: (HazeEffectScope.() -> Unit)? = null,
): Modifier = optimizedHazeEffect(haze, style) {
    canDrawArea = { true }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) blurEnabled = true
    block?.invoke(this)
}

private val edgeBlurStyle = HazeStyle(
    backgroundColor = Color.Transparent,
    tints = emptyList(),
    blurRadius = 36.dp,
    noiseFactor = 0f,
    fallbackTint = HazeTint(Color.Black.copy(alpha = 0.25f)),
)

private val cardGlassStyle = HazeStyle(
    backgroundColor = Color.Transparent,
    tints = listOf(HazeTint(Color.White.copy(alpha = 0.10f))),
    blurRadius = 30.dp,
    noiseFactor = 0f,
    fallbackTint = HazeTint(Color(0xFF3A3A3C).copy(alpha = 0.72f)),
)

private val buttonGlassStyle = HazeStyle(
    backgroundColor = Color.Transparent,
    tints = listOf(HazeTint(Color.Black.copy(alpha = 0.16f))),
    blurRadius = 24.dp,
    noiseFactor = 0f,
    fallbackTint = HazeTint(Color.Black.copy(alpha = 0.38f)),
)

private fun Modifier.edgeFade(top: Float, bottom: Float): Modifier = drawWithContent {
    drawContent()
    val stops = Array(FADE_CURVE_STOPS + 1) { i ->
        val t = i / FADE_CURVE_STOPS.toFloat()
        t to Color.Black.copy(alpha = 1f - smootherStep(t))
    }
    drawRect(
        brush = Brush.verticalGradient(colorStops = stops, startY = size.height * (1f - bottom), endY = size.height),
        blendMode = BlendMode.DstIn,
    )
    drawRect(
        brush = Brush.verticalGradient(colorStops = stops, startY = size.height * top, endY = 0f),
        blendMode = BlendMode.DstIn,
    )
}

@Composable
private fun LockScreenChrome(
    song: Song,
    controller: MediaController?,
    isPlaying: Boolean,
    isLoading: Boolean,
    position: PlaybackPosition,
    durationMs: Long,
    hasNext: Boolean,
    lyricsOpen: Boolean,
    onToggleLyrics: () -> Unit,
    haze: HazeState,
    spotify: Boolean,
    largeClock: Boolean,
    quickActions: Boolean,
    torchAvailable: Boolean,
    torchOn: Boolean,
    onToggleTorch: () -> Unit,
    onOpenApp: () -> Unit,
    onCardTop: (Dp) -> Unit,
    swipe: LockScreenTrackSwipe,
) {
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .padding(bottom = 27.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {

            val statusTop = stableStatusBarInsets().asPaddingValues().calculateTopPadding()
            val lyrics = rememberLockScreenLyrics(song, durationMs)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = !lyricsOpen,
                    enter = fadeIn(tween(260, delayMillis = 120)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    LockScreenClock(largeClock, haze, Modifier.padding(top = clockTop()))
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = lyricsOpen,
                    enter = fadeIn(tween(260, delayMillis = 120)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 94.dp, end = 24.dp, top = statusTop + 14.dp),
                ) {
                    com.music.etherealv2.ui.player.LockScreenCompactCredits(
                        song = song,
                        swipe = swipe,
                    )
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = lyricsOpen,
                    enter = fadeIn(tween(300, delayMillis = 140)) +
                        androidx.compose.animation.slideInVertically(tween(360, delayMillis = 80, easing = FastOutSlowInEasing)) { it / 14 },
                    exit = fadeOut(tween(180)) +
                        androidx.compose.animation.slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it / 18 },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LockScreenLyrics(
                        lines = lyrics.lines,
                        trackKey = song.videoId,
                        looking = !lyrics.checked,
                        position = position,
                        isPlaying = isPlaying,
                        onSeek = { controller?.seekTo(it) },

                        focusTop = 56.dp,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = statusTop + 76.dp)

                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()

                                val top = 48.dp.toPx().coerceAtMost(size.height / 2)
                                val bottom = LYRICS_FADE_BOTTOM.toPx().coerceAtMost(size.height / 2)
                                val stops = Array(FADE_CURVE_STOPS + 1) { i ->
                                    val t = i / FADE_CURVE_STOPS.toFloat()
                                    t to Color.Black.copy(alpha = smootherStep(t))
                                }
                                drawRect(
                                    Brush.verticalGradient(colorStops = stops, startY = 0f, endY = top),
                                    topLeft = Offset.Zero,
                                    size = Size(size.width, top),
                                    blendMode = BlendMode.DstIn,
                                )
                                drawRect(
                                    Brush.verticalGradient(colorStops = stops, startY = size.height, endY = size.height - bottom),
                                    topLeft = Offset(0f, size.height - bottom),
                                    size = Size(size.width, bottom),
                                    blendMode = BlendMode.DstIn,
                                )
                            }
                            .padding(horizontal = LYRICS_SIDE_PADDING),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            MediaCard(
                song = song,
                controller = controller,
                isPlaying = isPlaying,
                isLoading = isLoading,
                positionMs = { position.positionMs },
                durationMs = durationMs,
                hasNext = hasNext,
                lyricsOpen = lyricsOpen,
                onToggleLyrics = onToggleLyrics,
                swipe = swipe,
                modifier = Modifier
                    .padding(horizontal = 13.dp)
                    .onGloballyPositioned { onCardTop(with(density) { it.positionInParent().y.toDp() }) },
            )
            Spacer(Modifier.height(19.dp))

            if (!quickActions) Spacer(Modifier.height(QUICK_ACTION_SIZE)) else Row(
                Modifier.fillMaxWidth().padding(horizontal = 49.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (torchAvailable) {
                    QuickAction(
                        iconSize = DpSize(22.dp, 22.dp),
                        icon = rememberVectorPainter(if (torchOn) SfSymbols.Monochrome.SFFlashlightOnFill else SfSymbols.Monochrome.SFFlashlightOffFill),
                        contentDescription = stringResource(R.string.lock_screen_flashlight),
                        active = torchOn,
                        haze = haze,
                        onClick = onToggleTorch,
                    )
                } else {
                    Spacer(Modifier.size(QUICK_ACTION_SIZE))
                }
                QuickAction(
                    icon = painterResource(R.drawable.ic_logo),
                    iconSize = DpSize(28.dp, 18.dp),
                    contentDescription = stringResource(R.string.lock_screen_open_app),
                    active = false,
                    haze = haze,
                    onClick = onOpenApp,
                )
            }
        }
    }
}

@Composable
private fun LockScreenClock(large: Boolean, haze: HazeState?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()

            delay((60 - now.second) * 1000L - now.nano / 1_000_000L + 50L)
        }
    }
    val locale = Locale.getDefault()
    val timeFormat = remember(locale) {
        DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", locale)
    }
    val dateFormat = remember(locale, large) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale)
    }
    val family = MaterialTheme.typography.titleLarge.fontFamily
    if (large) {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = now.format(dateFormat),
                style = TextStyle(fontFamily = family, fontSize = 23.sp, fontWeight = FontWeight.W700, letterSpacing = 0.sp),
                color = Color.White.copy(alpha = 0.84f),
                modifier = Modifier.additiveChrome(true),
            )
            val timeStyle = TextStyle(
                fontFamily = family,
                fontSize = 104.sp,
                lineHeight = 104.sp,
                fontWeight = FontWeight.W800,
                letterSpacing = (-2).sp,
                fontFeatureSettings = CLOCK_FEATURES,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
            )
            if (haze != null) {
                GlassText(now.format(timeFormat), timeStyle, haze, Modifier.padding(top = LARGE_CLOCK_GAP))
            } else {
                Text(now.format(timeFormat), style = timeStyle, color = Color.White)
            }
        }
        return
    }
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(
            text = now.format(timeFormat),
            style = TextStyle(
                fontFamily = family,
                fontSize = 25.sp,
                fontWeight = FontWeight.W800,
                letterSpacing = (-0.2).sp,
                fontFeatureSettings = CLOCK_FEATURES,
            ),
            color = Color.White.copy(alpha = 0.86f),
            modifier = Modifier.additiveChrome(true),
        )
        Spacer(Modifier.width(22.dp))
        Text(
            text = now.format(dateFormat),
            style = TextStyle(fontFamily = family, fontSize = 25.sp, fontWeight = FontWeight.W700, letterSpacing = (-0.2).sp),
            color = VibrantChromeInk,
            modifier = Modifier.vibrantChrome(true),
        )
    }
}

private val LARGE_CLOCK_GAP = 10.dp

private const val CLOCK_FEATURES = "case"

@Composable
private fun GlassText(text: String, style: TextStyle, haze: HazeState, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val fonts = LocalFontFamilyResolver.current
    val typeface = remember(style.fontFamily, style.fontWeight, fonts) {
        fonts.resolve(style.fontFamily, style.fontWeight ?: FontWeight.Normal).value as? Typeface
    }

    val glyphs = remember(text, style, typeface, density) {
        val fontSizePx = with(density) { style.fontSize.toPx() }
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = fontSizePx
            if (style.letterSpacing.isSp && style.fontSize.isSp) letterSpacing = style.letterSpacing.value / style.fontSize.value
            fontFeatureSettings = style.fontFeatureSettings
        }
        val outline = android.graphics.Path()
        paint.getTextPath(text, 0, text.length, 0f, 0f, outline)
        val ink = RectF()
        outline.computeBounds(ink, true)
        outline.offset(-ink.left, -ink.top)
        GlassGlyphs(
            outline.asComposePath(),
            IntSize(ceil(ink.width()).toInt().coerceAtLeast(1), ceil(ink.height()).toInt().coerceAtLeast(1)),
        )
    }
    val shape = remember(glyphs) { GenericShape { _, _ -> addPath(glyphs.path) } }
    val size = with(density) { DpSize(glyphs.size.width.toDp(), glyphs.size.height.toDp()) }
    Box(modifier.size(size)) {

        Canvas(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    translationY = 2.dp.toPx()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val radius = 10.dp.toPx()
                        renderEffect = BlurEffect(radius, radius, TileMode.Decal)
                    }
                },
        ) { drawPath(glyphs.path, Color.Black.copy(alpha = 0.18f)) }

        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .lockGlass(haze, clockGlassStyle),
        )

        Box(
            Modifier
                .matchParentSize()
                .additiveChrome(true)
                .clip(shape),
        ) {
            Canvas(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val radius = 3.dp.toPx()
                            renderEffect = BlurEffect(radius, radius, TileMode.Decal)
                        }
                    },
            ) {
                drawPath(
                    glyphs.path,
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.45f),
                        0.5f to Color.White.copy(alpha = 0.1f),
                        1f to Color.White.copy(alpha = 0.26f),
                    ),
                    style = Stroke(width = 3.dp.toPx()),
                )
            }
        }
    }
}

private class GlassGlyphs(val path: Path, val size: IntSize)

private val clockGlassStyle = HazeStyle(
    backgroundColor = Color.Transparent,
    tints = listOf(HazeTint(Color.White.copy(alpha = 0.38f))),
    blurRadius = 14.dp,
    noiseFactor = 0f,
    fallbackTint = HazeTint(Color.White.copy(alpha = 0.6f)),
)

@Composable
private fun MediaCard(
    song: Song,
    controller: MediaController?,
    isPlaying: Boolean,
    isLoading: Boolean,
    positionMs: () -> Long,
    durationMs: Long,
    hasNext: Boolean,
    lyricsOpen: Boolean,
    onToggleLyrics: () -> Unit,
    swipe: LockScreenTrackSwipe,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val signedIn by remember(context) { SignedIn.state(context) }.collectAsStateWithLifecycle()
    val likeOverrides by LikeState.overrides.collectAsStateWithLifecycle()
    val offlineLiked by OfflinePlaylists.liked.collectAsStateWithLifecycle()
    val deviceLikes = song.localUri != null && (!signedIn || song.videoId.startsWith("local:"))
    val liked = if (deviceLikes) song.localUri?.let { it in offlineLiked } == true
        else likeOverrides[song.videoId] == LikeStatus.LIKE

    LockScreenNowPlaying(
        song = song,
        isPlaying = isPlaying,
        isLoading = isLoading,
        positionMs = positionMs,
        durationMs = durationMs,
        liked = liked,
        canLike = signedIn || deviceLikes,
        hasNext = hasNext,
        onToggleLike = {
            controller?.sendCustomCommand(SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY), Bundle.EMPTY)
        },

        onPrevious = { controller?.seekToPrevious() },
        onPlayPause = {
            controller?.let {
                if (it.isPlaying) {
                    it.pause()
                } else {
                    if (it.playbackState == Player.STATE_ENDED) it.seekTo(0L)
                    if (it.playbackState == Player.STATE_IDLE) it.prepare()
                    it.play()
                }
            }
        },
        onNext = { controller?.seekToNextMediaItem() },
        onSeek = { controller?.seekTo(it) },
        lyricsOpen = lyricsOpen,
        onToggleLyrics = onToggleLyrics,
        swipe = swipe,
        modifier = modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 6.dp),
    )
}

private val QUICK_ACTION_SIZE = 52.dp

@Composable
private fun QuickAction(
    icon: Painter,
    iconSize: DpSize,
    contentDescription: String,
    active: Boolean,
    haze: HazeState,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(QUICK_ACTION_SIZE)
            .clip(CircleShape)
            .then(
                if (active) Modifier.background(Color.White)
                else Modifier.lockGlass(haze, buttonGlassStyle),
            )
            .border(0.8.dp, Color.White.copy(alpha = if (active) 0f else 0.18f), CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = if (active) Color.Black else Color.White),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {

        Icon(
            painter = icon,
            contentDescription = contentDescription,
            tint = if (active) Color.Black else VibrantChromeInk,
            modifier = Modifier.size(iconSize).vibrantChrome(!active),
        )
    }
}

@Composable
private fun HomeIndicator(modifier: Modifier = Modifier) {
    Box(
        modifier
            .width(140.dp)
            .height(5.dp)
            .clip(CircleShape)
            .background(Color.White),
    )
}

private class LockLyrics(val lines: List<LyricLine>?, val checked: Boolean)

@Composable
private fun rememberLockScreenLyrics(song: Song, durationMs: Long): LockLyrics {
    val context = LocalContext.current
    var result by remember(song.videoId) { mutableStateOf(LockLyrics(null, false)) }
    LaunchedEffect(song.videoId, durationMs > 0L) {
        if (!AppSettings.syncedLyrics.value || AppSettings.lyricsSources.value.isEmpty()) {
            result = LockLyrics(null, true)
            return@LaunchedEffect
        }
        val embedded = withContext(Dispatchers.IO) {
            song.localUri?.let { EmbeddedLyrics.forUri(context, it) }
        }
        if (embedded != null && EmbeddedLyrics.isSynced(embedded)) {
            result = LockLyrics(embedded, true)
            return@LaunchedEffect
        }
        if (embedded != null) result = LockLyrics(embedded, false)

        if (durationMs <= 0L) return@LaunchedEffect
        val found = withContext(Dispatchers.IO) {
            runCatching {
                LyricsRepository.lyrics(
                    videoId = song.videoId,
                    title = song.title,
                    artist = song.artist,
                    durationMs = durationMs,
                    album = song.albumName,
                    sources = AppSettings.lyricsSources.value,
                    order = AppSettings.lyricsSourceOrder.value,
                    prioritizeSyllableSync = AppSettings.prioritizeSyllableSync.value,
                )
            }.getOrNull()
        }
        val lines = found?.lines?.takeIf { embedded == null || EmbeddedLyrics.isSynced(it) } ?: embedded ?: found?.lines
        result = LockLyrics(lines, true)
    }
    return result
}
