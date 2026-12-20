package com.music.etherealv2.ui.screens

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.etherealv2.data.model.TopPick
import com.music.etherealv2.data.model.TopPickKind
import com.music.etherealv2.ui.components.PAGE_GUTTER
import com.music.etherealv2.ui.player.PlayerSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

private val EdgeBlurEase = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
private val CylinderTextEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

private const val EDGE_BLUR_RATIO = 0.78f
private const val EDGE_BLUR_AUTOPLAY_MS = 2_800L
private const val EDGE_BLUR_DURATION_MS = 1_050
private const val EDGE_BLUR_DRAG_SETTLE_MS = 560

private const val CYLINDER_AUTOPLAY_MS = 4_000L
private const val CYLINDER_TILT_DEG = -6f
private const val CYLINDER_SPRING_K = 110f
private val CYLINDER_SPRING_C = 2f * sqrt(CYLINDER_SPRING_K)

private fun mod(n: Int, m: Int): Int = ((n % m) + m) % m
private fun wrapDegrees(d: Float): Float = ((((d + 180f) % 360f) + 360f) % 360f) - 180f
private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Cycloto-inspired Edge Blur Carousel recreated with a live AGSL RuntimeShader
 * on Android 13+ (API 33+) so real animated TopPickCards stay live and sharp
 * in the center while the left/right edges flare taller, smear outward, blur,
 * ripple gently, and split into subtle rainbow streaks.
 */
private const val EDGE_BLUR_AGSL = """
uniform shader content;
uniform float2 uRes;
uniform float2 uCard;
uniform float uBlur;
uniform float uStretch;
uniform float uSmear;
uniform float uRainbow;
uniform float uFade;
uniform float uFadeY;
uniform float uTime;
uniform float uWobble;
uniform float uEdge;
uniform float uStart;

float2 warpCoord(float2 d, float k, float e) {
    float e2 = e * e;
    float ny = min(abs(d.y) / max(1.0, uCard.y * 0.5), 1.6);
    float sy = d.y / (1.0 + uStretch * e2 * k * (0.45 + 0.55 * ny));
    float sx = d.x * (1.0 - uSmear * e2 * k * 0.45);
    sx += uWobble * e * uCard.x * 0.05 * sin(d.y * 6.0 / max(1.0, uCard.y) + uTime * 1.3);
    sy += uWobble * e * uCard.y * 0.03 * sin(d.x * 4.0 / max(1.0, uCard.x) - uTime * 1.1);
    return uRes * 0.5 + float2(sx, sy);
}

half4 sampleSafe(float2 q) {
    if (q.x < 0.0 || q.y < 0.0 || q.x > uRes.x || q.y > uRes.y) {
        return half4(0.0);
    }
    return content.eval(q);
}

half4 main(float2 p) {
    float2 d = p - uRes * 0.5;
    float e = smoothstep(uStart, 1.1, abs(d.x) / max(1.0, uEdge));
    half4 col;
    if (e < 0.003) {
        col = content.eval(p);
    } else {
        float3 acc = float3(0.0);
        float3 ws = float3(0.0);
        float aSum = 0.0;
        float dir = d.x < 0.0 ? -1.0 : 1.0;
        for (int i = 0; i < 12; i++) {
            float t = float(i) / 11.0;
            float k = 1.0 + (t - 0.5) * uRainbow * 0.9;
            float2 j = float2(
                (t - 0.5) * uBlur * e * 2.0 * dir,
                (fract(t * 7.13) - 0.5) * uBlur * e * 0.7
            );
            half4 sm = sampleSafe(warpCoord(d + j, k, e));
            float3 w = float3(
                1.0 - smoothstep(0.0, 0.55, t),
                1.0 - abs(t - 0.5) * 1.8,
                smoothstep(0.45, 1.0, t)
            );
            w = mix(float3(1.0), max(w, float3(0.0)), clamp(uRainbow, 0.0, 1.0));
            acc += float3(sm.rgb) * w;
            ws += w;
            aSum += float(sm.a);
        }
        col = half4(half3(acc / max(ws, float3(0.0001))), half(aSum / 12.0));
    }
    float fx = p.x / max(1.0, uRes.x);
    float fd = max(uFade, 0.0001);
    float fy = p.y / max(1.0, uRes.y);
    float fdy = max(uFadeY, 0.0001);
    float mask = smoothstep(0.0, fdy, fy) * smoothstep(0.0, fdy, 1.0 - fy)
               * smoothstep(0.0, fd, fx) * smoothstep(0.0, fd, 1.0 - fx);
    return col * half(mask);
}
"""

@Composable
internal fun EdgeBlurTopPicksCarousel(
    picks: List<TopPick>,
    listenerName: String?,
    onClick: (TopPick, String) -> Unit,
    onLongPress: ((TopPick) -> Unit)?,
) {
    val count = picks.size
    if (count == 0) return

    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val scope = rememberCoroutineScope()

    val pos = remember(picks) { Animatable(0f) }
    var target by remember(picks) { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    val hasClip = remember(picks) { mutableStateMapOf<Int, Boolean>() }

    val useAgsl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(EDGE_BLUR_AGSL) }.getOrNull()
        } else {
            null
        }
    }
    var shaderTime by remember { mutableFloatStateOf(0f) }
    val wobbleEnabled = !reduceAnimation && useAgsl && shader != null
    LaunchedEffect(wobbleEnabled) {
        if (!wobbleEnabled) return@LaunchedEffect
        val startNanos = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                shaderTime = (now - startNanos) / 1_000_000_000f
            }
        }
    }

    fun goTo(next: Float, fast: Boolean = false) {
        target = next
        tick++
        scope.launch {
            if (reduceAnimation) {
                pos.snapTo(next)
            } else {
                val ms = if (fast) EDGE_BLUR_DRAG_SETTLE_MS else EDGE_BLUR_DURATION_MS
                pos.animateTo(next, tween(ms, easing = EdgeBlurEase))
            }
        }
    }

    // Autoplay pauses while dragging or under reduced motion.
    LaunchedEffect(count, tick, dragging, reduceAnimation) {
        if (count < 2 || dragging || reduceAnimation) return@LaunchedEffect
        delay(EDGE_BLUR_AUTOPLAY_MS + EDGE_BLUR_DURATION_MS)
        goTo(target.roundToInt() + 1f, fast = false)
    }

    val activeIndex = mod(pos.value.roundToInt(), count)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 600.dp
        val shown = if (wide) 2.5f else 1.56f
        val gapDp = if (wide) 32.dp else 22.dp
        val cardW = minOf(maxWidth / shown - gapDp, 268.dp).coerceAtLeast(150.dp)
        val cardH = cardW / EDGE_BLUR_RATIO
        val stageH = cardH * 1.24f
        val stepPx = with(density) { (cardW + gapDp).toPx() }
        val cardWPx = with(density) { cardW.toPx() }
        val cardHPx = with(density) { cardH.toPx() }
        val stageWPx = with(density) { maxWidth.toPx() }
        val stageHPx = with(density) { stageH.toPx() }
        val blurPx = with(density) { 15.dp.toPx() }
        val halfPx = (stageWPx * 0.5f).coerceAtLeast(1f)
        val startFrac = ((cardWPx * 0.5f) / halfPx + 0.02f).coerceAtMost(0.85f)

        val renderModifier = if (useAgsl && shader != null) {
            Modifier.graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                val t = shaderTime
                shader.setFloatUniform("uRes", stageWPx, stageHPx)
                shader.setFloatUniform("uCard", cardWPx, cardHPx)
                shader.setFloatUniform("uBlur", blurPx)
                shader.setFloatUniform("uStretch", 0.56f)
                shader.setFloatUniform("uSmear", 0.55f)
                shader.setFloatUniform("uRainbow", 0.68f)
                shader.setFloatUniform("uFade", 0.07f)
                shader.setFloatUniform("uFadeY", 0.11f)
                shader.setFloatUniform("uTime", t)
                shader.setFloatUniform("uWobble", if (reduceAnimation) 0f else 0.22f)
                shader.setFloatUniform("uEdge", halfPx)
                shader.setFloatUniform("uStart", startFrac)
                renderEffect = AndroidRenderEffect
                    .createRuntimeShaderEffect(shader, "content")
                    .asComposeRenderEffect()
            }
        } else {
            Modifier
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(stageH)
                    .clipToBounds()
                    .pointerInput(picks, stepPx) {
                        if (count < 2) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var totalX = 0f
                            var totalY = 0f
                            var horizontal = false
                            var startPos = pos.value
                            var lastX = down.position.x
                            var lastTime = down.uptimeMillis
                            var velocity = 0f
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (horizontal) {
                                            dragging = false
                                            val held = (change.uptimeMillis - lastTime) > 90L
                                            val fling = if (held) 0f else (-velocity * 260f / stepPx).coerceIn(-2f, 2f)
                                            goTo((pos.value + fling).roundToInt().toFloat(), fast = true)
                                        }
                                        break
                                    }
                                    val delta = change.positionChange()
                                    totalX += delta.x
                                    totalY += delta.y
                                    if (!horizontal) {
                                        if (abs(totalY) > touchSlop && abs(totalY) > abs(totalX)) break
                                        if (abs(totalX) > touchSlop && abs(totalX) > abs(totalY)) {
                                            horizontal = true
                                            dragging = true
                                            startPos = pos.value
                                            scope.launch { pos.stop() }
                                            change.consume()
                                        }
                                    } else {
                                        val dt = (change.uptimeMillis - lastTime).coerceAtLeast(1L)
                                        val instV = (change.position.x - lastX) / dt
                                        velocity = velocity * 0.55f + instV * 0.45f
                                        lastX = change.position.x
                                        lastTime = change.uptimeMillis
                                        val draggedPos = startPos - totalX / stepPx
                                        scope.launch { pos.snapTo(draggedPos) }
                                        change.consume()
                                    }
                                }
                            } finally {
                                if (dragging) dragging = false
                            }
                        }
                    }
                    .then(renderModifier),
                contentAlignment = Alignment.Center,
            ) {
                val cur = pos.value
                val range = 2
                val firstSlot = floor(cur).toInt() - range
                val lastSlot = ceil(cur).toInt() + range
                for (slot in firstSlot..lastSlot) {
                    val idx = mod(slot, count)
                    val pick = picks[idx]
                    val dx = (slot - cur) * stepPx
                    val normEdge = (abs(dx) / halfPx).coerceIn(0f, 1.3f)
                    val isCenter = slot == cur.roundToInt() && abs(slot - cur) < 0.35f
                    val useFallbackBlur = !(useAgsl && shader != null)
                    val fallbackBlurPx = if (useFallbackBlur) {
                        blurPx * smoothstep(startFrac, 1.15f, normEdge)
                    } else {
                        0f
                    }
                    val fallbackScaleY = if (useFallbackBlur) {
                        1f + 0.32f * normEdge * normEdge
                    } else {
                        1f
                    }
                    val fallbackAlpha = if (useFallbackBlur) {
                        (1f - smoothstep(0.65f, 1.25f, normEdge) * 0.65f).coerceIn(0.15f, 1f)
                    } else {
                        1f
                    }

                    key(slot) {
                        CompositionLocalProvider(
                            LocalClipSlot provides ClipSlot(
                                mayPlay = !dragging && isCenter && (hasClip[idx] != false),
                                onClipFound = { found -> hasClip[idx] = found },
                            ),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(cardW)
                                    .aspectRatio(EDGE_BLUR_RATIO)
                                    .zIndex(1f - normEdge * 0.25f)
                                    .graphicsLayer {
                                        translationX = dx
                                        scaleY = fallbackScaleY
                                        alpha = fallbackAlpha
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && fallbackBlurPx > 0.5f) {
                                            renderEffect = AndroidRenderEffect
                                                .createBlurEffect(fallbackBlurPx, fallbackBlurPx, Shader.TileMode.CLAMP)
                                                .asComposeRenderEffect()
                                        }
                                    },
                            ) {
                                TopPickCard(
                                    pick = pick,
                                    listenerName = listenerName,
                                    onClick = { tapped, title ->
                                        if (isCenter) onClick(tapped, title) else goTo(slot.toFloat(), fast = true)
                                    },
                                    onLongPress = onLongPress?.takeIf { pick.kind == TopPickKind.LATEST_RELEASE },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }

            if (count > 1) {
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val onBg = MaterialTheme.colorScheme.onBackground
                    for (i in 0 until count) {
                        val selected = i == activeIndex
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(if (selected) 20.dp else 6.dp)
                                .clip(CircleShape)
                                .background(onBg.copy(alpha = if (selected) 0.88f else 0.26f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    var diff = i - activeIndex
                                    if (diff > count / 2) diff -= count
                                    if (diff < -count / 2) diff += count
                                    goTo(target.roundToInt() + diff.toFloat(), fast = true)
                                },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 3D Cylinder Carousel recreated natively in Jetpack Compose using exact
 * analytical drum projection, z-sorting, backface culling, forward lift,
 * side-card darkening shade, critically damped spring settling, momentum
 * throw, and an editorial front-card caption + tabular counter underneath.
 */
@Composable
internal fun CylinderTopPicksCarousel(
    picks: List<TopPick>,
    listenerName: String?,
    onClick: (TopPick, String) -> Unit,
    onLongPress: ((TopPick) -> Unit)?,
) {
    val count = picks.size
    if (count == 0) return

    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop

    val stepDeg = 360f / count
    var angle by remember(picks) { mutableFloatStateOf(0f) }
    var target by remember(picks) { mutableFloatStateOf(0f) }
    var velocity by remember(picks) { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var autoplayTick by remember { mutableIntStateOf(0) }
    val hasClip = remember(picks) { mutableStateMapOf<Int, Boolean>() }

    fun goTo(next: Float) {
        target = next
        autoplayTick++
        if (reduceAnimation) {
            angle = next
            velocity = 0f
            moving = false
        } else {
            moving = true
        }
    }

    // Critically damped spring loop — stops cleanly as soon as it settles.
    LaunchedEffect(moving, dragging, reduceAnimation) {
        if (!moving || dragging) return@LaunchedEffect
        if (reduceAnimation) {
            angle = target
            velocity = 0f
            moving = false
            return@LaunchedEffect
        }
        var lastNanos = withFrameNanos { it }
        while (moving && !dragging) {
            withFrameNanos { now ->
                val dt = ((now - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                lastNanos = now
                val accel = CYLINDER_SPRING_K * (target - angle) - CYLINDER_SPRING_C * velocity
                velocity += accel * dt
                angle += velocity * dt
                if (abs(target - angle) < 0.02f && abs(velocity) < 0.05f) {
                    angle = target
                    velocity = 0f
                    moving = false
                }
            }
        }
    }

    // Autoplay turns one card forward while idle.
    LaunchedEffect(count, autoplayTick, dragging, moving, reduceAnimation) {
        if (count < 2 || dragging || moving || reduceAnimation) return@LaunchedEffect
        delay(CYLINDER_AUTOPLAY_MS)
        goTo((target / stepDeg).roundToInt() * stepDeg - stepDeg)
    }

    val activeIndex = mod((-angle / stepDeg).roundToInt(), count)
    val activePick = picks[activeIndex]
    val activeText = cardText(activePick, listenerName)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val share = when {
            maxWidth < 600.dp -> 0.58f
            maxWidth < 960.dp -> 0.40f
            else -> 0.28f
        }
        val cardW = (maxWidth * share).coerceIn(156.dp, 250.dp)
        val cardH = cardW / TOP_PICK_RATIO
        val stageH = cardH * 1.18f
        val gapPx = with(density) { 22.dp.toPx() }
        val cardWPx = with(density) { cardW.toPx() }
        val effectiveN = count.coerceAtLeast(3)
        val radiusPx = maxOf(
            cardWPx * 0.85f,
            (cardWPx + gapPx) / (2f * tan(PI / effectiveN).toFloat()),
        )
        val cameraPx = maxOf(radiusPx * 2.3f, cardWPx * 3.2f)
        val liftPx = cardWPx * 0.20f
        val tiltRad = CYLINDER_TILT_DEG * (PI.toFloat() / 180f)
        val sinTilt = sin(tiltRad)
        val degPerPx = 180f / (PI.toFloat() * radiusPx)
        val camDistDp = (cameraPx / (density.density * 24f)).coerceIn(12f, 42f)

        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(stageH)
                    .clipToBounds()
                    .pointerInput(picks, degPerPx) {
                        if (count < 2) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var totalX = 0f
                            var totalY = 0f
                            var horizontal = false
                            var startAngle = angle
                            var lastX = down.position.x
                            var lastTime = down.uptimeMillis
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (horizontal) {
                                            dragging = false
                                            val held = (change.uptimeMillis - lastTime) > 90L
                                            val clampedV = if (held) 0f else velocity.coerceIn(-720f, 720f)
                                            velocity = clampedV
                                            val projected = angle + clampedV * 0.32f
                                            goTo((projected / stepDeg).roundToInt() * stepDeg)
                                        }
                                        break
                                    }
                                    val delta = change.positionChange()
                                    totalX += delta.x
                                    totalY += delta.y
                                    if (!horizontal) {
                                        if (abs(totalY) > touchSlop && abs(totalY) > abs(totalX)) break
                                        if (abs(totalX) > touchSlop && abs(totalX) > abs(totalY)) {
                                            horizontal = true
                                            dragging = true
                                            moving = false
                                            startAngle = angle
                                            velocity = 0f
                                            change.consume()
                                        }
                                    } else {
                                        val dt = ((change.uptimeMillis - lastTime) / 1000f).coerceAtLeast(0.008f)
                                        val instV = ((change.position.x - lastX) * degPerPx) / dt
                                        velocity = velocity * 0.6f + instV * 0.4f
                                        lastX = change.position.x
                                        lastTime = change.uptimeMillis
                                        angle = startAngle + totalX * degPerPx
                                        target = angle
                                        change.consume()
                                    }
                                }
                            } finally {
                                if (dragging) dragging = false
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                for (i in 0 until count) {
                    val pick = picks[i]
                    val d = wrapDegrees(i * stepDeg + angle)
                    val rad = d * (PI.toFloat() / 180f)
                    val facing = cos(rad)
                    val visible = facing > -0.05f
                    val front = (1f - abs(d) / stepDeg).coerceIn(0f, 1f)
                    val ease = front * front * (3f - 2f * front)
                    val r = radiusPx + liftPx * ease
                    val x3 = r * sin(rad)
                    val z3 = r * cos(rad) - radiusPx
                    val y3 = -z3 * sinTilt
                    val persp = (cameraPx / (cameraPx - z3).coerceAtLeast(1f)).coerceIn(0.45f, 1.35f)
                    val scale = persp * (1f + 0.08f * ease)
                    val shadeAlpha = ((1f - facing) * 0.60f + (1f - ease) * 0.16f).coerceIn(0f, 0.70f)
                    val isFront = i == activeIndex && abs(d) < stepDeg * 0.45f

                    key(i) {
                        CompositionLocalProvider(
                            LocalClipSlot provides ClipSlot(
                                mayPlay = !dragging && !moving && isFront && (hasClip[i] != false),
                                onClipFound = { found -> hasClip[i] = found },
                            ),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(cardW)
                                    .aspectRatio(TOP_PICK_RATIO)
                                    .zIndex(facing + ease * 0.5f)
                                    .graphicsLayer {
                                        translationX = x3 * persp
                                        translationY = y3 * persp
                                        scaleX = scale
                                        scaleY = scale
                                        rotationY = d
                                        cameraDistance = camDistDp
                                        alpha = if (visible) 1f else 0f
                                    },
                            ) {
                                TopPickCard(
                                    pick = pick,
                                    listenerName = listenerName,
                                    onClick = { tapped, title ->
                                        if (!visible) return@TopPickCard
                                        if (isFront) {
                                            onClick(tapped, title)
                                        } else {
                                            goTo(angle - d)
                                        }
                                    },
                                    onLongPress = onLongPress?.takeIf { isFront && pick.kind == TopPickKind.LATEST_RELEASE },
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .drawWithContent {
                                            drawContent()
                                            if (shadeAlpha > 0.01f) {
                                                drawRect(Color.Black.copy(alpha = shadeAlpha))
                                            }
                                        },
                                )
                            }
                        }
                    }
                }
            }

            // Editorial front-card caption + tabular counter, mirroring CylinderCarousel.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PAGE_GUTTER)
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AnimatedContent(
                    targetState = activeIndex to activeText,
                    transitionSpec = {
                        if (reduceAnimation) {
                            fadeIn(tween(120)) togetherWith fadeOut(tween(80))
                        } else {
                            (fadeIn(tween(380, easing = CylinderTextEase)) +
                                slideInVertically(tween(380, easing = CylinderTextEase)) { it / 2 }) togetherWith
                                fadeOut(tween(140))
                        }
                    },
                    label = "cylinderCaption",
                    modifier = Modifier.weight(1f),
                ) { (_, text) ->
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = text.title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                lineHeight = 22.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        val note = text.subtitle.ifBlank { text.eyebrow }
                        if (note.isNotBlank()) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.sp,
                                ),
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.58f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    text = "${(activeIndex + 1).toString().padStart(2, '0')} / ${count.toString().padStart(2, '0')}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.58f),
                )
            }
        }
    }
}
