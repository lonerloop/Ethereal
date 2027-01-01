package com.music.etherealv2.playback

import com.music.etherealv2.data.model.QueueEntryIdentity

object AutoMixArtworkTuning {
    const val START_LAG_AFTER_SWAP = 0.6
    const val WINDOW_SECONDS = 2.6
    const val MIN_WINDOW_SECONDS = 0.8

    const val MIN_PREPARE_LEAD_SECONDS = 1.5
    private const val LINEAR_REVEAL_WEIGHT = 0.25f
    const val OUTGOING_END_SCALE = 1f
    const val INCOMING_START_SCALE = 1f
    const val BLUR_START_DP = 20f
    const val BLUR_END_PROGRESS = 0.85f
    const val BLUR_RADIUS_STEPS = 64
    const val NOISE_SCALE = 2.6f
    const val NOISE_SOFTNESS = 0.20f
    const val NOISE_LOW = 0.18f
    const val NOISE_HIGH = 0.82f
    const val NOISE_SEED_SPAN = 32f
    const val NOISE_REFERENCES = 3
    const val CANVAS_PREPARE_TIMEOUT_MS = 4_000L

    const val MAX_PROGRESS_EXTRAPOLATION_SECONDS = 0.12

    const val CANVAS_READY_MARGIN_SECONDS = 0.05

    fun windowAfter(swap: Double, end: Double, preparedForSeconds: Double): AutoMixArtworkWindow? {
        val remaining = end - swap
        if (remaining < MIN_WINDOW_SECONDS) return null
        val prepareLag = (MIN_PREPARE_LEAD_SECONDS - preparedForSeconds).coerceIn(0.0, remaining - MIN_WINDOW_SECONDS)
        val duration = minOf(WINDOW_SECONDS, remaining - prepareLag)
        val lag = maxOf(prepareLag, minOf(START_LAG_AFTER_SWAP, remaining - duration))
        val start = swap + lag
        return AutoMixArtworkWindow(start, minOf(end, start + duration))
    }

    fun ease(progress: Float): Float = progress * progress * (3f - 2f * progress)

    fun revealProgress(progress: Float): Float {

        val smooth = ease(progress)
        return smooth + (progress - smooth) * LINEAR_REVEAL_WEIGHT
    }
}

data class AutoMixVisualTrack(
    val identity: QueueEntryIdentity,
    val armedIndex: Int,
    val artworkUrl: String?,
)

enum class AutoMixVisualPhase { ARMED, MIXING, COMPLETED, CANCELLED }

data class AutoMixArtworkWindow(val startSeconds: Double, val endSeconds: Double)

data class AutoMixVisualState(
    val generation: Long,
    val outgoing: AutoMixVisualTrack,
    val incoming: AutoMixVisualTrack,
    val phase: AutoMixVisualPhase = AutoMixVisualPhase.ARMED,
    val overlapStartSeconds: Double? = null,
    val audioSeconds: Double = 0.0,
    val swapSeconds: Double? = null,
    val artworkWindow: AutoMixArtworkWindow? = null,
    val artworkProgress: Float = 0f,

    val sampledAtNanos: Long = 0L,
) {
    val mixActive: Boolean get() = phase == AutoMixVisualPhase.MIXING

    fun artworkProgressAt(frameNanos: Long): Float {
        val window = artworkWindow ?: return artworkProgress
        if (!mixActive || artworkProgress >= 1f || sampledAtNanos == 0L || frameNanos == 0L) return artworkProgress
        val span = window.endSeconds - window.startSeconds
        if (span <= 0.0) return artworkProgress
        val ahead = ((frameNanos - sampledAtNanos) / 1e9)
            .coerceIn(0.0, AutoMixArtworkTuning.MAX_PROGRESS_EXTRAPOLATION_SECONDS)
        val at = ((audioSeconds + ahead - window.startSeconds) / span).coerceIn(0.0, 1.0).toFloat()
        return maxOf(artworkProgress, at)
    }
}
