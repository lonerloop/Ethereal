package com.music.etherealv2

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.zIndex
import com.music.etherealv2.ui.components.LocalPlayingBarsMotion
import com.music.etherealv2.ui.navigation.AppDestination

internal fun AnimatedContentTransitionScope<AppDestination>.pageTransitionSpec(
    reduceAnimation: Boolean,
): ContentTransform {
    val initial = initialState
    val target = targetState
    if (initial is AppDestination.Tab && target is AppDestination.Tab) {
        // Both tabs are rendered in RetainedTab; AnimatedContent only holds Unit here.
        return ContentTransform(
            targetContentEnter = EnterTransition.None,
            initialContentExit = ExitTransition.None,
            targetContentZIndex = 1f,
        )
    }
    val isPush = target.depth >= initial.depth
    if (reduceAnimation) {
        return if (isPush) {
            ContentTransform(
                targetContentEnter = slideInHorizontally(tween(160, easing = FastOutSlowInEasing)) { it },
                initialContentExit = slideOutHorizontally(tween(160, easing = FastOutSlowInEasing)) { -it / 4 },
                targetContentZIndex = 1f,
            )
        } else {
            ContentTransform(
                targetContentEnter = slideInHorizontally(tween(160, easing = FastOutSlowInEasing)) { -it / 4 },
                initialContentExit = slideOutHorizontally(tween(160, easing = FastOutSlowInEasing)) { it },
                targetContentZIndex = 0f,
            )
        }
    }
    return if (isPush) {
        ContentTransform(
            targetContentEnter = slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { it },
            initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
            targetContentZIndex = 1f,
        )
    } else {
        ContentTransform(
            targetContentEnter = EnterTransition.None,
            initialContentExit = slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it },
            targetContentZIndex = 0f,
        )
    }
}

private fun AppDestination.showsRetainedTab(tabIndex: Int, moodGenreOpen: Boolean): Boolean =
    this is AppDestination.Tab && index == tabIndex && !(tabIndex == TAB_EXPLORE && moodGenreOpen)

@Composable
internal fun RetainedTab(
    transition: Transition<AppDestination>,
    tabIndex: Int,
    moodGenreOpen: Boolean,
    motion: Boolean,
    content: @Composable () -> Unit,
) {
    val alphaState = transition.animateFloat(
        transitionSpec = {
            when {
                initialState is AppDestination.Tab && targetState is AppDestination.Tab ->
                    if (targetState.showsRetainedTab(tabIndex, moodGenreOpen)) {
                        tween(140, easing = FastOutSlowInEasing)
                    } else {
                        tween(110, easing = FastOutSlowInEasing)
                    }
                targetState !is AppDestination.Tab ->
                    snap(delayMillis = 220)
                else ->
                    snap()
            }
        },
        label = "tabAlpha$tabIndex",
    ) { dest ->
        if (dest.showsRetainedTab(tabIndex, moodGenreOpen)) 1f else 0f
    }
    val targetActive = transition.targetState.showsRetainedTab(tabIndex, moodGenreOpen)
    val currentActive = transition.currentState.showsRetainedTab(tabIndex, moodGenreOpen)
    val placed = targetActive || (currentActive && transition.currentState != transition.targetState)
    CompositionLocalProvider(LocalPlayingBarsMotion provides motion) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(if (targetActive) 1f else 0f)
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    if (placed) {
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    } else {
                        layout(0, 0) {}
                    }
                }
                .graphicsLayer { alpha = alphaState.value },
        ) {
            content()
        }
    }
}
