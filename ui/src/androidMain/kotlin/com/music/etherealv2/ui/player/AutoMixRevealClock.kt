package com.music.etherealv2.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameNanos
import com.music.etherealv2.playback.AutoMixVisualPhase
import com.music.etherealv2.playback.AutoMixVisualState
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal object AutoMixRevealClock {
    private val frame = mutableLongStateOf(0L)
    private var shownGeneration = Long.MIN_VALUE
    private var shown = 0f

    fun progress(state: AutoMixVisualState?, sampled: Float): Float {
        val now = frame.longValue

        if (now == 0L || state == null || !state.mixActive || state.artworkWindow == null) return sampled
        val at = maxOf(sampled, state.artworkProgressAt(now))
        if (state.generation != shownGeneration) {
            shownGeneration = state.generation
            shown = 0f
        }

        shown = maxOf(shown, at)
        return shown
    }

    fun revealing(state: AutoMixVisualState?): Boolean =
        state != null && state.phase == AutoMixVisualPhase.MIXING && state.artworkWindow != null &&
            state.artworkProgress < 1f

    suspend fun tick() {
        while (true) withFrameNanos { frame.longValue = it }
    }
}

@Composable
internal fun AutoMixRevealClockEffect() {
    val feed = PlayerPlatform.host.autoMixVisualState ?: return
    LaunchedEffect(feed) {
        feed.map { AutoMixRevealClock.revealing(it) }.distinctUntilChanged().collectLatest { running ->
            if (running) AutoMixRevealClock.tick()
        }
    }
}
