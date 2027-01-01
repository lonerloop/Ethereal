package com.music.etherealv2.playback

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.music.etherealv2.playback.audio.AudioBlock
import com.music.etherealv2.playback.audio.FloatAudioProcessor
import com.music.etherealv2.playback.audio.PcmBoundary
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

@UnstableApi
class TransitionFilterProcessor : BaseAudioProcessor() {

    @Volatile
    private var targetLowPassHz: Float = OPEN_HZ

    @Volatile
    private var targetHighPassHz: Float = OFF_HZ

    private var channelCount = 0
    private var sampleRate = 0

    private var currentLowPassHz = OPEN_HZ
    private var currentHighPassHz = OFF_HZ

    private var lowState = FloatArray(0)
    private var highState = FloatArray(0)

    private val lowA1 = FloatArray(STAGES)
    private val lowA2 = FloatArray(STAGES)
    private val lowA3 = FloatArray(STAGES)
    private val highA1 = FloatArray(STAGES)
    private val highA2 = FloatArray(STAGES)
    private val highA3 = FloatArray(STAGES)
    private val highK = FloatArray(STAGES)

    private var filterStateDirty = false

    @Volatile
    var leadUs: Long = 0L

    @Volatile private var targetLowDb = 0f
    @Volatile private var targetMidDb = 0f
    @Volatile private var targetHighDb = 0f
    private var currentLowDb = 0f
    private var currentMidDb = 0f
    private var currentHighDb = 0f

    private val eqCoefficients = FloatArray(EQ_BANDS * 5)
    private var eqState = FloatArray(0)
    private var eqStateDirty = false

    @Volatile private var echoEngaged = false
    @Volatile private var echoTargetSend = 0f
    @Volatile private var echoTargetDry = 1f
    @Volatile private var echoSeconds = 0f

    @Volatile private var echoGeneration = 0

    @Volatile private var pendingEchoRing: FloatArray? = null

    @Volatile private var echoFormatRate = 0
    @Volatile private var echoFormatChannels = 0

    private var echoRing = FloatArray(0)
    private var echoSeenGeneration = 0
    private var echoDelayFrames = 0
    private var echoPosition = 0
    private var echoSend = 0f
    private var echoDry = 1f
    private var echoLow = FloatArray(0)
    private var echoHigh = FloatArray(0)
    private var echoLowCoefficient = 0f
    private var echoHighCoefficient = 0f

    fun setCutoffs(lowPassHz: Float, highPassHz: Float) {
        targetLowPassHz = lowPassHz.coerceIn(MIN_HZ, OPEN_HZ)
        targetHighPassHz = highPassHz.coerceIn(OFF_HZ, MAX_HIGH_PASS_HZ)
    }

    fun open() {
        setCutoffs(OPEN_HZ, OFF_HZ)
        setEq(0f, 0f, 0f)
    }

    fun setEq(lowDb: Float, midDb: Float, highDb: Float) {
        targetLowDb = lowDb.coerceIn(MIN_EQ_DB, MAX_EQ_DB)
        targetMidDb = midDb.coerceIn(MIN_EQ_DB, MAX_EQ_DB)
        targetHighDb = highDb.coerceIn(MIN_EQ_DB, MAX_EQ_DB)
    }

    val isEchoing: Boolean get() = echoEngaged

    val isFiltering: Boolean
        get() = targetLowPassHz < OPEN_HZ || targetHighPassHz > OFF_HZ ||
            currentLowPassHz < OPEN_HZ - SETTLED_HZ || currentHighPassHz > OFF_HZ + SETTLED_HZ ||
            !eqFlat()

    fun setEcho(delaySeconds: Float, send: Float, dry: Float) {
        if (delaySeconds != echoSeconds || !echoEngaged) {
            val frames = (delaySeconds.coerceIn(0f, MAX_ECHO_SECONDS) * echoFormatRate).toInt()
            val needed = frames * echoFormatChannels
            if (needed > echoRing.size) pendingEchoRing = FloatArray(needed)
            echoSeconds = delaySeconds
            echoGeneration++
        }
        echoTargetSend = send.coerceIn(0f, 1f)
        echoTargetDry = dry.coerceIn(0f, 1f)
        echoEngaged = true
    }

    fun parkEcho() {
        echoEngaged = false
        echoTargetSend = 0f
        echoTargetDry = 1f
    }

    fun configure(sampleRate: Int, channelCount: Int) {
        this.sampleRate = sampleRate
        this.channelCount = channelCount
        val requiredSize = channelCount * STAGES * 2
        if (lowState.size != requiredSize) {
            lowState = FloatArray(requiredSize)
            highState = FloatArray(requiredSize)
        }
        if (eqState.size != channelCount * EQ_BANDS * 2) eqState = FloatArray(channelCount * EQ_BANDS * 2)
        currentLowPassHz = targetLowPassHz
        currentHighPassHz = targetHighPassHz
        currentLowDb = targetLowDb
        currentMidDb = targetMidDb
        currentHighDb = targetHighDb
        updateEqCoefficients()
        if (echoLow.size != channelCount) {
            echoLow = FloatArray(channelCount)
            echoHigh = FloatArray(channelCount)
        }
        echoLowCoefficient = onePole(ECHO_LOW_PASS_HZ, sampleRate)
        echoHighCoefficient = onePole(ECHO_HIGH_PASS_HZ, sampleRate)

        echoFormatRate = sampleRate
        echoFormatChannels = channelCount
        echoSeenGeneration = echoGeneration - 1
    }

    fun process(block: AudioBlock) {
        val frameCount = block.frameCount
        if (frameCount == 0 || channelCount < 1 || sampleRate <= 0) return
        filter(block, frameCount)
        equalize(block, frameCount)
        if (echoEngaged) echo(block, frameCount)
    }

    private fun eqFlat(): Boolean =
        targetLowDb == 0f && targetMidDb == 0f && targetHighDb == 0f &&
            abs(currentLowDb) < SETTLED_DB && abs(currentMidDb) < SETTLED_DB && abs(currentHighDb) < SETTLED_DB

    private fun glideEq(): Boolean {
        val low = stepDb(currentLowDb, targetLowDb)
        val mid = stepDb(currentMidDb, targetMidDb)
        val high = stepDb(currentHighDb, targetHighDb)
        if (low == currentLowDb && mid == currentMidDb && high == currentHighDb) return false
        currentLowDb = low
        currentMidDb = mid
        currentHighDb = high
        updateEqCoefficients()
        return true
    }

    private fun stepDb(current: Float, target: Float): Float {
        val next = current + (target - current) * GLIDE_RATE
        return if (abs(target - next) < SETTLED_DB / 4) target else next
    }

    private fun equalize(block: AudioBlock, frameCount: Int) {
        if (eqFlat()) {
            if (eqStateDirty) {
                eqState.fill(0f)
                eqStateDirty = false
            }
            currentLowDb = 0f
            currentMidDb = 0f
            currentHighDb = 0f
            return
        }
        eqStateDirty = true
        var remaining = frameCount
        var frameOffset = 0
        while (remaining > 0) {
            val subBlock = min(remaining, GLIDE_FRAMES)
            glideEq()
            for (f in 0 until subBlock) {
                val baseIdx = (frameOffset + f) * channelCount
                for (channel in 0 until channelCount) {
                    block.samples[baseIdx + channel] = eqSample(channel, block.samples[baseIdx + channel])
                }
            }
            frameOffset += subBlock
            remaining -= subBlock
        }
    }

    private fun eqSample(channel: Int, input: Float): Float {
        var x = input
        for (band in 0 until EQ_BANDS) {
            val c = band * 5
            val st = (channel * EQ_BANDS + band) * 2
            val y = eqCoefficients[c] * x + eqState[st]
            eqState[st] = eqCoefficients[c + 1] * x - eqCoefficients[c + 3] * y + eqState[st + 1]
            eqState[st + 1] = eqCoefficients[c + 2] * x - eqCoefficients[c + 4] * y
            x = y
        }
        return x
    }

    private fun updateEqCoefficients() {
        if (sampleRate <= 0) return
        biquad(0, EqShape.LOW_SHELF, EQ_LOW_HZ, currentLowDb, 0f)
        biquad(1, EqShape.PEAK, EQ_MID_HZ, currentMidDb, EQ_MID_Q)
        biquad(2, EqShape.HIGH_SHELF, EQ_HIGH_HZ, currentHighDb, 0f)
    }

    private enum class EqShape { LOW_SHELF, PEAK, HIGH_SHELF }

    private fun biquad(band: Int, shape: EqShape, hz: Float, db: Float, q: Float) {
        val a = 10.0.pow(db / 40.0)
        val w0 = 2.0 * Math.PI * usableCutoff(hz) / sampleRate
        val cosW = cos(w0)
        val sinW = sin(w0)
        val b0: Double
        val b1: Double
        val b2: Double
        val a0: Double
        val a1: Double
        val a2: Double
        when (shape) {
            EqShape.PEAK -> {
                val alpha = sinW / (2.0 * q)
                b0 = 1 + alpha * a
                b1 = -2 * cosW
                b2 = 1 - alpha * a
                a0 = 1 + alpha / a
                a1 = -2 * cosW
                a2 = 1 - alpha / a
            }
            EqShape.LOW_SHELF -> {

                val alpha = sinW / 2.0 * sqrt(2.0)
                val k = 2 * sqrt(a) * alpha
                b0 = a * ((a + 1) - (a - 1) * cosW + k)
                b1 = 2 * a * ((a - 1) - (a + 1) * cosW)
                b2 = a * ((a + 1) - (a - 1) * cosW - k)
                a0 = (a + 1) + (a - 1) * cosW + k
                a1 = -2 * ((a - 1) + (a + 1) * cosW)
                a2 = (a + 1) + (a - 1) * cosW - k
            }
            EqShape.HIGH_SHELF -> {
                val alpha = sinW / 2.0 * sqrt(2.0)
                val k = 2 * sqrt(a) * alpha
                b0 = a * ((a + 1) + (a - 1) * cosW + k)
                b1 = -2 * a * ((a - 1) + (a + 1) * cosW)
                b2 = a * ((a + 1) + (a - 1) * cosW - k)
                a0 = (a + 1) - (a - 1) * cosW + k
                a1 = 2 * ((a - 1) - (a + 1) * cosW)
                a2 = (a + 1) - (a - 1) * cosW - k
            }
        }
        val c = band * 5
        eqCoefficients[c] = (b0 / a0).toFloat()
        eqCoefficients[c + 1] = (b1 / a0).toFloat()
        eqCoefficients[c + 2] = (b2 / a0).toFloat()
        eqCoefficients[c + 3] = (a1 / a0).toFloat()
        eqCoefficients[c + 4] = (a2 / a0).toFloat()
    }

    private fun filter(block: AudioBlock, frameCount: Int) {
        val targetLow = targetLowPassHz
        val targetHigh = targetHighPassHz
        val parked = targetLow >= OPEN_HZ && targetHigh <= OFF_HZ &&
            currentLowPassHz >= OPEN_HZ - SETTLED_HZ && currentHighPassHz <= OFF_HZ + SETTLED_HZ
        if (parked) {
            clearStateIfNeeded()
            return
        }
        filterStateDirty = true

        var remaining = frameCount
        var frameOffset = 0
        while (remaining > 0) {
            val subBlock = min(remaining, GLIDE_FRAMES)
            currentLowPassHz = glide(currentLowPassHz, targetLow)
            currentHighPassHz = glide(currentHighPassHz, targetHigh)
            val lowOn = currentLowPassHz < OPEN_HZ - SETTLED_HZ
            val highOn = currentHighPassHz > OFF_HZ + SETTLED_HZ
            if (lowOn) updateLowCoefficients()
            if (highOn) updateHighCoefficients()

            for (f in 0 until subBlock) {
                val baseIdx = (frameOffset + f) * channelCount
                for (channel in 0 until channelCount) {
                    var sample = block.samples[baseIdx + channel]
                    if (lowOn) sample = lowPass(channel, sample)
                    if (highOn) sample = highPass(channel, sample)

                    block.samples[baseIdx + channel] = sample
                }
            }
            frameOffset += subBlock
            remaining -= subBlock
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount < 1) {
            Log.w(
                TAG,
                "Transition filtering inactive: encoding=${inputAudioFormat.encoding} " +
                    "channels=${inputAudioFormat.channelCount} is not 16-bit PCM",
            )
            return AudioProcessor.AudioFormat.NOT_SET
        }
        configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun onFlush() {
        lowState.fill(0f)
        highState.fill(0f)
        eqState.fill(0f)
        currentLowPassHz = targetLowPassHz
        currentHighPassHz = targetHighPassHz

        echoSeenGeneration = echoGeneration - 1
    }

    override fun onReset() {
        parkEcho()
        echoSeenGeneration = echoGeneration - 1
        targetLowPassHz = OPEN_HZ
        targetHighPassHz = OFF_HZ
        targetLowDb = 0f
        targetMidDb = 0f
        targetHighDb = 0f
        currentLowDb = 0f
        currentMidDb = 0f
        currentHighDb = 0f
        lowState = FloatArray(0)
        highState = FloatArray(0)
        channelCount = 0
        sampleRate = 0
    }

    override fun queueInput(inputBuffer: java.nio.ByteBuffer) {
        val bytesPerFrame = BYTES_PER_SAMPLE * channelCount
        if (bytesPerFrame == 0) return
        val frameCount = inputBuffer.remaining() / bytesPerFrame
        if (frameCount == 0) return
        val outputBuffer = replaceOutputBuffer(frameCount * bytesPerFrame)

        val targetLow = targetLowPassHz
        val targetHigh = targetHighPassHz
        val flat = eqFlat()
        val parked = targetLow >= OPEN_HZ && targetHigh <= OFF_HZ &&
            currentLowPassHz >= OPEN_HZ - SETTLED_HZ && currentHighPassHz <= OFF_HZ + SETTLED_HZ && flat
        if (parked) {
            clearStateIfNeeded()
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }
        filterStateDirty = true
        if (!flat) eqStateDirty = true

        inputBuffer.order(ByteOrder.nativeOrder())
        outputBuffer.order(ByteOrder.nativeOrder())

        val invScale = 1.0f / 32768.0f
        var remaining = frameCount
        while (remaining > 0) {
            val subBlock = min(remaining, GLIDE_FRAMES)
            currentLowPassHz = glide(currentLowPassHz, targetLow)
            currentHighPassHz = glide(currentHighPassHz, targetHigh)
            val lowOn = currentLowPassHz < OPEN_HZ - SETTLED_HZ
            val highOn = currentHighPassHz > OFF_HZ + SETTLED_HZ
            if (lowOn) updateLowCoefficients()
            if (highOn) updateHighCoefficients()
            if (!flat) glideEq()

            repeat(subBlock) {
                for (channel in 0 until channelCount) {
                    var sample = inputBuffer.short.toFloat() * invScale
                    if (lowOn) sample = lowPass(channel, sample)
                    if (highOn) sample = highPass(channel, sample)
                    if (!flat) sample = eqSample(channel, sample)
                    outputBuffer.putShort(PcmBoundary.clamp16FromFloat(sample))
                }
            }
            remaining -= subBlock
        }
        outputBuffer.flip()
    }

    private fun clearStateIfNeeded() {
        if (eqStateDirty) {
            eqState.fill(0f)
            eqStateDirty = false
        }
        if (!filterStateDirty) return
        lowState.fill(0f)
        highState.fill(0f)
        filterStateDirty = false
    }

    private fun echo(block: AudioBlock, frameCount: Int) {
        if (echoSeenGeneration != echoGeneration) startEcho()
        val channels = channelCount
        val delay = echoDelayFrames
        val ring = echoRing
        val samples = block.samples
        val targetSend = echoTargetSend
        val targetDry = echoTargetDry
        val sendStep = (targetSend - echoSend) / frameCount
        val dryStep = (targetDry - echoDry) / frameCount
        var send = echoSend
        var dry = echoDry
        if (delay <= 0) {

            for (f in 0 until frameCount) {
                dry += dryStep
                val base = f * channels
                for (c in 0 until channels) samples[base + c] *= dry
            }
            echoSend = targetSend
            echoDry = targetDry
            return
        }
        val lowCoefficient = echoLowCoefficient
        val highCoefficient = echoHighCoefficient
        val low = echoLow
        val high = echoHigh
        var position = echoPosition
        for (f in 0 until frameCount) {
            send += sendStep
            dry += dryStep
            val base = f * channels
            val ringBase = position * channels
            for (c in 0 until channels) {
                val input = samples[base + c]
                val delayed = ring[ringBase + c]
                val darker = low[c] + lowCoefficient * (delayed - low[c])
                low[c] = darker
                val rumble = high[c] + highCoefficient * (darker - high[c])
                high[c] = rumble
                ring[ringBase + c] = input * send + (darker - rumble) * ECHO_FEEDBACK
                samples[base + c] = input * dry + delayed * ECHO_WET
            }
            if (++position == delay) position = 0
        }
        echoPosition = position
        echoSend = targetSend
        echoDry = targetDry
    }

    private fun startEcho() {
        echoSeenGeneration = echoGeneration
        pendingEchoRing?.let {
            echoRing = it
            pendingEchoRing = null
        }
        val channels = channelCount.coerceAtLeast(1)
        echoDelayFrames = (echoSeconds * sampleRate).toInt().coerceIn(0, echoRing.size / channels)
        echoRing.fill(0f, 0, echoDelayFrames * channels)
        echoLow.fill(0f)
        echoHigh.fill(0f)
        echoPosition = 0
        echoSend = 0f
        echoDry = 1f
    }

    private fun glide(current: Float, target: Float): Float {
        val from = ln(current.coerceAtLeast(MIN_HZ))
        val to = ln(target.coerceAtLeast(MIN_HZ))
        return exp(from + (to - from) * GLIDE_RATE)
    }

    private fun usableCutoff(hz: Float): Float =
        hz.coerceIn(MIN_HZ, sampleRate * MAX_CUTOFF_FRACTION)

    private fun updateLowCoefficients() {
        if (sampleRate <= 0) return
        val g = tan(Math.PI * usableCutoff(currentLowPassHz) / sampleRate).toFloat()
        for (stage in 0 until STAGES) {
            val k = 1f / BUTTERWORTH_Q[stage]
            val a1 = 1f / (1f + g * (g + k))
            lowA1[stage] = a1
            lowA2[stage] = g * a1
            lowA3[stage] = g * (g * a1)
        }
    }

    private fun updateHighCoefficients() {
        if (sampleRate <= 0) return
        val g = tan(Math.PI * usableCutoff(currentHighPassHz) / sampleRate).toFloat()
        for (stage in 0 until STAGES) {
            val k = 1f / BUTTERWORTH_Q[stage]
            val a1 = 1f / (1f + g * (g + k))
            highA1[stage] = a1
            highA2[stage] = g * a1
            highA3[stage] = g * (g * a1)
            highK[stage] = k
        }
    }

    private fun lowPass(channel: Int, input: Float): Float {
        var value = input
        for (stage in 0 until STAGES) {
            val i = (channel * STAGES + stage) * 2
            val ic1 = lowState[i]
            val ic2 = lowState[i + 1]
            val v3 = value - ic2
            val v1 = lowA1[stage] * ic1 + lowA2[stage] * v3
            val v2 = ic2 + lowA2[stage] * ic1 + lowA3[stage] * v3
            lowState[i] = 2f * v1 - ic1
            lowState[i + 1] = 2f * v2 - ic2
            value = v2
        }
        return value
    }

    private fun highPass(channel: Int, input: Float): Float {
        var value = input
        for (stage in 0 until STAGES) {
            val i = (channel * STAGES + stage) * 2
            val ic1 = highState[i]
            val ic2 = highState[i + 1]
            val v3 = value - ic2
            val v1 = highA1[stage] * ic1 + highA2[stage] * v3
            val v2 = ic2 + highA2[stage] * ic1 + highA3[stage] * v3
            highState[i] = 2f * v1 - ic1
            highState[i + 1] = 2f * v2 - ic2
            value -= highK[stage] * v1 + v2
        }
        return value
    }

    companion object {
        private const val TAG = "BitChordTransitionFilter"

        const val OPEN_HZ = 20_000f

        const val OFF_HZ = 20f

        const val MAX_HIGH_PASS_HZ = 2_000f

        private const val MIN_HZ = 10f
        private const val BYTES_PER_SAMPLE = 2

        private const val STAGES = 2

        private val BUTTERWORTH_Q = floatArrayOf(0.54120f, 1.30656f)

        private const val GLIDE_FRAMES = 64

        private const val GLIDE_RATE = 0.05f

        private const val SETTLED_HZ = 1f

        private const val EQ_BANDS = 3
        private const val EQ_LOW_HZ = 250f
        private const val EQ_MID_HZ = 1_000f
        private const val EQ_MID_Q = 0.6f
        private const val EQ_HIGH_HZ = 4_000f

        const val MIN_EQ_DB = -24f
        const val MAX_EQ_DB = 6f

        private const val SETTLED_DB = 0.05f

        private const val MAX_CUTOFF_FRACTION = 0.45f

        private const val ECHO_FEEDBACK = 0.4f

        private const val ECHO_WET = 0.5f

        private const val ECHO_LOW_PASS_HZ = 3_500f
        private const val ECHO_HIGH_PASS_HZ = 250f

        private const val MAX_ECHO_SECONDS = 1f

        private fun onePole(hz: Float, sampleRate: Int): Float =
            if (sampleRate <= 0) 0f else (1.0 - exp(-2.0 * Math.PI * hz / sampleRate)).toFloat()
    }
}

interface TransitionFilters {

    fun incoming(lowPassHz: Float, highPassHz: Float)

    fun outgoing(lowPassHz: Float, highPassHz: Float)

    fun incomingLeadMs(): Long = 0L
    fun outgoingLeadMs(): Long = 0L

    fun incomingEq(lowDb: Float, midDb: Float, highDb: Float) = Unit
    fun outgoingEq(lowDb: Float, midDb: Float, highDb: Float) = Unit

    fun incomingEcho(delaySeconds: Float, send: Float, dry: Float) = Unit
    fun outgoingEcho(delaySeconds: Float, send: Float, dry: Float) = Unit

    fun parkEchoes() = Unit

    fun open() {
        incoming(TransitionFilterProcessor.OPEN_HZ, TransitionFilterProcessor.OFF_HZ)
        outgoing(TransitionFilterProcessor.OPEN_HZ, TransitionFilterProcessor.OFF_HZ)
        incomingEq(0f, 0f, 0f)
        outgoingEq(0f, 0f, 0f)
    }

    object None : TransitionFilters {
        override fun incoming(lowPassHz: Float, highPassHz: Float) = Unit
        override fun outgoing(lowPassHz: Float, highPassHz: Float) = Unit
    }
}
