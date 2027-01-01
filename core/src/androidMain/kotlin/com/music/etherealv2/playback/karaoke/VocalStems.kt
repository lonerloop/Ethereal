package com.music.etherealv2.playback.karaoke

import com.music.etherealv2.playback.karaoke.StemSeparator.Companion.BINS
import com.music.etherealv2.playback.karaoke.StemSeparator.Companion.CHANNELS
import com.music.etherealv2.playback.karaoke.StemSeparator.Companion.OTHER
import com.music.etherealv2.playback.karaoke.StemSeparator.Companion.VOCALS
import com.music.etherealv2.playback.smart.VocalTracker

fun vocalStems(mask: VocalTracker.VocalMask, frames: Int): StemSeparator.Stems {
    require(mask.bins == BINS) { "vocal mask has ${mask.bins} bins, the stems ${BINS}" }
    val values = ByteArray(StemSeparator.STEMS * CHANNELS * BINS * frames)
    val shared = minOf(frames, mask.frames)
    for (channel in 0 until CHANNELS) {
        for (bin in 0 until BINS) {
            val from = (channel * BINS + bin) * mask.frames
            val vocals = ((VOCALS * CHANNELS + channel) * BINS + bin) * frames
            val other = ((OTHER * CHANNELS + channel) * BINS + bin) * frames
            for (frame in 0 until frames) {
                val voice = if (frame < shared) mask.values[from + frame].toInt() and 0xFF else 0
                values[vocals + frame] = voice.toByte()
                values[other + frame] = (255 - voice).toByte()
            }
        }
    }
    return StemSeparator.Stems(values, frames)
}
