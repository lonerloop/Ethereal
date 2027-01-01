package com.music.etherealv2.playback.karaoke

import com.music.etherealv2.playback.karaoke.StemSeparator.Companion.BINS
import com.music.etherealv2.playback.karaoke.StemSeparator.Companion.STEMS
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

class StemCut(private val channels: Int = 2) {

    val levels = FloatArray(STEMS) { 1f }

    val applied = FloatArray(STEMS) { 1f }

    private var position = 0L
    private var filled = 0
    private var cutFrames = 0
    private val history = Array(channels) { FloatArray(FFT) }
    private val sum = Array(channels) { FloatArray(FFT) }
    private val ready = Array(channels) { FloatArray(HOP) }
    private val re = FloatArray(FFT)
    private val im = FloatArray(FFT)
    private val shares = FloatArray(STEMS * BINS)

    fun reset(startSample: Long = 0) {
        position = startSample
        filled = 0
        cutFrames = 0
        levels.copyInto(applied)
        for (c in 0 until channels) {
            history[c].fill(0f)
            sum[c].fill(0f)
            ready[c].fill(0f)
        }
    }

    fun process(
        input: FloatArray,
        frames: Int,
        output: FloatArray,
        sharesAt: (centreSample: Long, channel: Int, into: FloatArray) -> Boolean,
    ) {
        for (i in 0 until frames) {
            for (c in 0 until channels) {
                history[c][FFT - HOP + filled] = input[i * channels + c]
                output[i * channels + c] = ready[c][filled]
            }
            if (++filled == HOP) {
                filled = 0
                position += HOP
                frame(sharesAt)
            }
        }
    }

    private fun frame(sharesAt: (Long, Int, FloatArray) -> Boolean) {
        var untouched = true
        for (s in 0 until STEMS) {
            val step = levels[s] - applied[s]
            applied[s] = if (abs(step) < SETTLED) levels[s] else applied[s] + step * GLIDE
            if (applied[s] != 1f) untouched = false
        }
        val centre = position - FFT / 2
        var cut = false
        for (c in 0 until channels) {
            val x = history[c]
            val acc = sum[c]
            if (!untouched && sharesAt(centre, c, shares)) {
                cut = true
                for (t in 0 until FFT) {
                    re[t] = x[t] * WINDOW[t]
                    im[t] = 0f
                }
                KaraokeFft.transform(re, im, inverse = false)
                for (k in 0 until BINS) {
                    var kept = 0f
                    var total = 0f
                    for (s in 0 until STEMS) {
                        val share = shares[s * BINS + k]
                        kept += applied[s] * share
                        total += share
                    }
                    val keep = if (total > 0f) kept / total else 1f
                    re[k] *= keep
                    im[k] *= keep
                }
                for (k in 1 until FFT / 2) {
                    re[FFT - k] = re[k]
                    im[FFT - k] = -im[k]
                }
                KaraokeFft.transform(re, im, inverse = true)
                for (t in 0 until FFT) acc[t] += re[t] * WINDOW[t] / OVERLAP
            } else {
                for (t in 0 until FFT) acc[t] += x[t] * WINDOW[t] * WINDOW[t] / OVERLAP
            }
        }
        if (cut) cutFrames = FFT / HOP
        for (c in 0 until channels) {

            (if (cutFrames > 0) sum[c] else history[c]).copyInto(ready[c], 0, 0, HOP)
            sum[c].copyInto(sum[c], 0, HOP, FFT)
            sum[c].fill(0f, FFT - HOP, FFT)
            history[c].copyInto(history[c], 0, HOP, FFT)
        }
        if (cutFrames > 0) cutFrames--
    }

    companion object {
        const val FFT = StemSeparator.FFT
        const val HOP = StemSeparator.HOP

        const val LATENCY = FFT

        private const val OVERLAP = 1.5f
        private const val GLIDE = 0.5f
        private const val SETTLED = 0.01f

        private val WINDOW = FloatArray(FFT) { (0.5 - 0.5 * cos(2 * PI * it / FFT)).toFloat() }
    }
}
