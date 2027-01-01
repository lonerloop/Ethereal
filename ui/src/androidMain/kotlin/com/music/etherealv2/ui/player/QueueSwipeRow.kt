package com.music.etherealv2.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.etherealv2.sharedui.resources.*
import com.music.etherealv2.ui.AppUi
import com.music.etherealv2.ui.haptics.Haptic
import com.music.etherealv2.ui.haptics.rememberHaptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

internal enum class QueueSwipeAction { REMOVE, QUEUE }

@Composable
internal fun QueueSwipeRow(
    track: QueueTrack,
    enabled: Boolean,
    reduceAnimation: Boolean,
    canCommit: (QueueTrack, QueueSwipeAction) -> Boolean,
    onCommit: suspend (QueueTrack, QueueSwipeAction) -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (interactive: Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val motion = remember(track.key) { Animatable(0f) }
    val height = remember(track.key) { Animatable(1f) }
    val arrival = remember(track.key) { Animatable(1f) }
    var offset by remember(track.key) { mutableFloatStateOf(0f) }
    var width by remember(track.key) { mutableFloatStateOf(0f) }
    var dragging by remember(track.key) { mutableStateOf(false) }
    var committing by remember(track.key) { mutableStateOf(false) }
    var settling by remember(track.key) { mutableStateOf(false) }
    var releaseId by remember(track.key) { mutableIntStateOf(0) }
    var armed by remember(track.key) { mutableStateOf(false) }
    var gestureTrack by remember(track.key) { mutableStateOf(track) }
    var releaseJob by remember(track.key) { mutableStateOf<Job?>(null) }
    val currentTrack by rememberUpdatedState(track)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentReducedMotion by rememberUpdatedState(reduceAnimation)
    val currentCanCommit by rememberUpdatedState(canCommit)
    val currentCommit by rememberUpdatedState(onCommit)
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr

    val swipeToPlayNext by AppUi.host.swipeToPlayNext.collectAsStateWithLifecycle()
    val removeLabel = stringResource(Res.string.remove_from_queue)
    val queueLabel = stringResource(if (swipeToPlayNext) Res.string.play_next else Res.string.add_to_queue)
    fun accessibilityAction(label: String, action: QueueSwipeAction) = CustomAccessibilityAction(label) {
        val target = currentTrack
        if (!currentEnabled || !currentCanCommit(target, action)) return@CustomAccessibilityAction false
        scope.launch { currentCommit(target, action) }
        true
    }

    fun actionAt(displacement: Float): QueueSwipeAction =
        if ((displacement < 0f) == ltr) QueueSwipeAction.REMOVE else QueueSwipeAction.QUEUE

    fun release(cancelled: Boolean) {
        if (!dragging) return
        dragging = false
        armed = false
        val releasedTrack = gestureTrack
        val action = actionAt(offset)
        val commit = !cancelled && currentEnabled && width > 0f &&
            abs(offset) >= width * 0.45f && currentCanCommit(releasedTrack, action)
        val destination = if (offset < 0f) -width else width
        committing = commit
        settling = true
        val id = ++releaseId
        releaseJob?.cancel()
        releaseJob = scope.launch {
            try {
                motion.snapTo(offset)
                if (commit) {
                    height.snapTo(1f)
                    arrival.snapTo(1f)
                    motion.animateTo(destination, tween(if (currentReducedMotion) 0 else 180, easing = FastOutSlowInEasing)) {
                        offset = value
                    }
                    height.animateTo(0f, tween(if (currentReducedMotion) 0 else 180, easing = FastOutSlowInEasing))

                    arrival.snapTo(0f)
                    val accepted = if (currentEnabled && currentCanCommit(releasedTrack, action)) {
                        try {
                            currentCommit(releasedTrack, action)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            false
                        }
                    } else false
                    if (accepted && action == QueueSwipeAction.QUEUE) {

                        withFrameNanos { }
                        height.snapTo(1f)
                        motion.snapTo(0f)
                        offset = 0f
                        arrival.animateTo(1f, tween(if (currentReducedMotion) 0 else 160))
                        return@launch
                    }
                    if (accepted) {

                        delay(2_000)
                    }
                    arrival.snapTo(1f)
                    height.animateTo(1f, tween(if (currentReducedMotion) 0 else 180))
                }
                motion.animateTo(0f, tween(if (currentReducedMotion) 0 else 220, easing = FastOutSlowInEasing)) {
                    offset = value
                }
            } finally {

                if (releaseId == id) {

                    offset = 0f
                    committing = false
                    settling = false
                }
            }
        }
    }

    DisposableEffect(track.key) {
        onDispose { releaseJob?.cancel() }
    }
    LaunchedEffect(enabled) {
        if (!enabled) {
            ++releaseId
            releaseJob?.cancel()
            dragging = false
            committing = false
            settling = false
            armed = false
            offset = 0f
            motion.snapTo(0f)
            height.snapTo(1f)
            arrival.snapTo(1f)
        }
    }

    val action = actionAt(offset)
    val tint = if (action == QueueSwipeAction.REMOVE) Color(0xFFE35B67) else MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .fillMaxWidth()

            .clip(RoundedCornerShape(8.dp))
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)

                val visibleFraction = if (committing) height.value else 1f
                val collapsedHeight = (placeable.height * visibleFraction).roundToInt()
                layout(placeable.width, collapsedHeight.coerceAtLeast(if (committing) 1 else 0)) {
                    placeable.place(0, 0)
                }
            }
            .onSizeChanged { width = it.width.toFloat() }
            .semantics {
                customActions = buildList {
                    if (enabled) add(accessibilityAction(removeLabel, QueueSwipeAction.REMOVE))
                    if (enabled) add(accessibilityAction(queueLabel, QueueSwipeAction.QUEUE))
                }
            }
            .pointerInput(track.key, enabled, committing, ltr) {
                if (!enabled || committing) return@pointerInput

                detectHorizontalDragGestures(
                    onDragStart = {
                        ++releaseId
                        releaseJob?.cancel()
                        gestureTrack = currentTrack
                        dragging = true
                        settling = false
                        armed = false
                    },
                    onDragEnd = { release(cancelled = false) },
                    onDragCancel = { release(cancelled = true) },
                    onHorizontalDrag = { _, amount ->
                        offset = (offset + amount).coerceIn(-width, width)
                        val eligible = currentCanCommit(gestureTrack, actionAt(offset))
                        val pastThreshold = width > 0f && abs(offset) >= width * 0.45f && eligible
                        if (pastThreshold && !armed) {
                            haptics.play(Haptic.Tick)
                            armed = true
                        } else if (!eligible || abs(offset) < width * 0.36f) {
                            armed = false
                        }
                    },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawWithContent {
                    if (offset > 0f) {
                        clipRect(right = offset) { this@drawWithContent.drawContent() }
                    } else if (offset < 0f) {
                        clipRect(left = size.width + offset) { this@drawWithContent.drawContent() }
                    }
                }
                .background(tint.copy(alpha = 0.22f))
                .padding(horizontal = 20.dp),
            contentAlignment = if (action == QueueSwipeAction.REMOVE) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Icon(
                imageVector = if (action == QueueSwipeAction.REMOVE) Icons.Rounded.Delete else Icons.AutoMirrored.Rounded.PlaylistAdd,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(24.dp),
            )
        }
        Box(Modifier.graphicsLayer {
            translationX = offset
            alpha = if (committing) arrival.value else 1f
        }) {

            content(!dragging && !committing && !settling)
        }
    }
}
