package com.music.etherealv2.playback

import androidx.media3.common.C
import com.music.etherealv2.playback.audio.AudioBlock
import com.music.etherealv2.playback.karaoke.StemCut
import com.music.etherealv2.playback.karaoke.StemSeparator

fun interface KaraokeMaskSource {

    fun sharesAt(trackSample: Long, sampleRate: Int, channel: Int, into: FloatArray): Boolean
}

class KaraokeProcessor {
    @Volatile var enabled = false

    @Volatile var levels: FloatArray = FloatArray(StemSeparator.STEMS) { 1f }

    var blockTrackUs = C.TIME_UNSET

    @Volatile private var current: KaraokeMaskSource? = null
    @Volatile private var upcoming: KaraokeMaskSource? = null
    @Volatile private var pastBoundary = false

    private var sampleRate = 0
    private var channels = 0
    private var cut: StemCut? = null
    private var fed = 0L
    private var trackOffset = 0L
    private var scratch = FloatArray(0)

    @Volatile var running = false
        private set

    val latencyUs: Long
        get() = if (cut != null && sampleRate > 0) StemCut.LATENCY * 1_000_000L / sampleRate else 0L

    fun setSources(current: KaraokeMaskSource?, upcoming: KaraokeMaskSource?) {
        this.current = current
        this.upcoming = upcoming
        pastBoundary = false
    }

    fun configure(sampleRate: Int, channelCount: Int) {
        this.sampleRate = sampleRate
        channels = channelCount
        cut = null
    }

    fun process(block: AudioBlock) {
        val frames = block.frameCount
        if (!enabled || channels != 2 || sampleRate <= 0 || frames == 0) {
            cut = null
            running = false
            return
        }
        running = true
        val active = cut ?: StemCut().also {
            cut = it
            fed = 0
        }
        levels.copyInto(active.levels)

        if (blockTrackUs != C.TIME_UNSET) trackOffset = (blockTrackUs * sampleRate + 500_000L) / 1_000_000L - fed
        if (scratch.size < frames * 2) scratch = FloatArray(frames * 2)
        block.samples.copyInto(scratch, 0, 0, frames * 2)
        val source = if (pastBoundary) upcoming else current
        val offset = trackOffset
        active.process(scratch, frames, block.samples) { centre, channel, into ->
            val sample = centre + offset
            source != null && sample >= 0 && source.sharesAt(sample, sampleRate, channel, into)
        }
        fed += frames
    }

    fun onStreamBoundary() {
        pastBoundary = true
    }

    fun flush() {
        cut?.reset()
        fed = 0
        pastBoundary = false
    }

    fun reset() {
        cut = null
        running = false
        sampleRate = 0
        channels = 0
    }
}
