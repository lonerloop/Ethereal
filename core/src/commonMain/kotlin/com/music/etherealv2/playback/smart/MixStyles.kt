package com.music.etherealv2.playback.smart

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin

enum class MixStyleId(val id: String) {
    SEAM("seam"),
    CROSSFADE("crossfade"),
    SOFT_LANDING("soft-landing"),
    FILTER_HANDOVER("filter-handover"),
    ECHO_OUT("echo-out"),
    BASS_SWAP("bass-swap"),
    FILTER_SWEEP("filter-sweep"),
    EARLY_HANDOVER("early-handover"),
    QUICK_SWAP("quick-swap"),
    BEAT_ECHO_OUT("beat-echo-out"),
    ;

    companion object {
        fun of(id: String): MixStyleId? = entries.firstOrNull { it.id == id }
    }
}

enum class MixLane { GAIN, LOW, MID, HIGH, HP, LP, ECHO }

enum class MixEase { LINEAR, IN, OUT, COS, SIN }

data class MixKey(val at: Double, val value: Double, val ease: MixEase = MixEase.LINEAR)

data class MixStyle(
    val id: MixStyleId,

    val name: String,

    val beatMatched: Boolean,

    val onGrid: Boolean,

    val bars: Int?,

    val minBars: Int,

    val seconds: Double?,

    val inStartsAt: Double,

    val bassSwapAt: Double?,
    val out: Map<MixLane, List<MixKey>>,
    val into: Map<MixLane, List<MixKey>>,
) {

    val usesFilters: Boolean
        get() = MixLane.HP in out || MixLane.LP in out || MixLane.HP in into || MixLane.LP in into

    val echoes: Boolean get() = MixLane.ECHO in out

    val echoEndsAt: Double? get() = out[MixLane.ECHO]?.lastOrNull()?.at
}

object MixStyles {
    const val KILL = -12.0
    const val SOFT_KILL = -9.0
    const val OPEN_LOW = 20.0
    const val OPEN_HIGH = 20000.0

    private fun k(at: Double, value: Double, ease: MixEase = MixEase.LINEAR) = MixKey(at, value, ease)

    private val equalOut = listOf(k(0.0, 1.0), k(1.0, 0.0, MixEase.COS))
    private val equalIn = listOf(k(0.0, 0.0), k(1.0, 1.0, MixEase.SIN))

    private fun bassSwapOut(at: Double, width: Double, depth: Double = KILL) =
        listOf(k(0.0, 0.0), k(at - width / 2, 0.0), k(at + width / 2, depth))

    private fun bassSwapIn(at: Double, width: Double, depth: Double = KILL) =
        listOf(k(0.0, depth), k(at - width / 2, depth), k(at + width / 2, 0.0))

    val ALL: Map<MixStyleId, MixStyle> = listOf(

        MixStyle(
            id = MixStyleId.SEAM, name = "gapless", beatMatched = false, onGrid = false,
            bars = null, minBars = 0, seconds = 0.08, inStartsAt = 0.0, bassSwapAt = null,
            out = mapOf(MixLane.GAIN to listOf(k(0.0, 1.0), k(1.0, 0.0))),
            into = mapOf(MixLane.GAIN to listOf(k(0.0, 0.0), k(1.0, 1.0))),
        ),
        MixStyle(
            id = MixStyleId.CROSSFADE, name = "crossfade", beatMatched = false, onGrid = false,
            bars = null, minBars = 0, seconds = 8.0, inStartsAt = 0.0, bassSwapAt = null,
            out = mapOf(MixLane.GAIN to equalOut),
            into = mapOf(MixLane.GAIN to equalIn),
        ),

        MixStyle(
            id = MixStyleId.SOFT_LANDING, name = "soft landing", beatMatched = false, onGrid = false,
            bars = null, minBars = 0, seconds = 10.0, inStartsAt = 0.0, bassSwapAt = null,
            out = mapOf(MixLane.GAIN to listOf(k(0.0, 1.0), k(0.6, 0.75), k(1.0, 0.0, MixEase.COS))),
            into = mapOf(
                MixLane.GAIN to listOf(k(0.0, 0.0), k(1.0, 1.0, MixEase.IN)),
                MixLane.LOW to listOf(k(0.0, -6.0), k(0.7, -6.0), k(1.0, 0.0)),
            ),
        ),

        MixStyle(
            id = MixStyleId.FILTER_HANDOVER, name = "filter handover", beatMatched = false, onGrid = true,
            bars = 8, minBars = 2, seconds = null, inStartsAt = 0.0, bassSwapAt = 0.5,
            out = mapOf(
                MixLane.GAIN to equalOut,
                MixLane.HP to listOf(k(0.0, OPEN_LOW), k(1.0, 1800.0)),
                MixLane.LOW to bassSwapOut(0.5, 0.125),
            ),
            into = mapOf(
                MixLane.GAIN to equalIn,
                MixLane.LP to listOf(k(0.0, 350.0), k(1.0, OPEN_HIGH)),
                MixLane.LOW to bassSwapIn(0.5, 0.125),
            ),
        ),

        MixStyle(
            id = MixStyleId.ECHO_OUT, name = "echo out", beatMatched = false, onGrid = true,
            bars = 4, minBars = 2, seconds = null, inStartsAt = 0.4, bassSwapAt = null,
            out = mapOf(
                MixLane.ECHO to listOf(k(0.0, 0.0), k(0.25, 0.0), k(0.45, 0.8), k(0.65, 0.0)),
                MixLane.GAIN to listOf(k(0.0, 1.0), k(0.25, 1.0), k(0.45, 0.7), k(0.65, 0.0, MixEase.COS)),
                MixLane.HP to listOf(k(0.0, OPEN_LOW), k(0.25, OPEN_LOW), k(0.45, 400.0, MixEase.IN)),
            ),
            into = mapOf(
                MixLane.GAIN to listOf(k(0.0, 0.0), k(0.4, 0.0), k(0.7, 1.0, MixEase.SIN)),
                MixLane.LOW to listOf(k(0.0, KILL), k(0.6, KILL), k(0.8, 0.0)),
            ),
        ),

        MixStyle(
            id = MixStyleId.BASS_SWAP, name = "bass swap", beatMatched = true, onGrid = true,
            bars = 16, minBars = 8, seconds = null, inStartsAt = 0.0, bassSwapAt = 0.5,
            out = mapOf(
                MixLane.GAIN to equalOut,
                MixLane.LOW to bassSwapOut(0.5, 0.0625),
                MixLane.HIGH to listOf(k(0.0, 0.0), k(1.0, -8.0)),
            ),
            into = mapOf(
                MixLane.GAIN to equalIn,
                MixLane.LOW to bassSwapIn(0.5, 0.0625),
                MixLane.HIGH to listOf(k(0.0, -8.0), k(1.0, 0.0)),
            ),
        ),

        MixStyle(
            id = MixStyleId.FILTER_SWEEP, name = "filter sweep", beatMatched = true, onGrid = true,
            bars = 8, minBars = 8, seconds = null, inStartsAt = 0.0, bassSwapAt = 0.5,
            out = mapOf(
                MixLane.GAIN to listOf(k(0.0, 1.0), k(0.5, 0.9), k(1.0, 0.0, MixEase.COS)),
                MixLane.HP to listOf(k(0.0, OPEN_LOW), k(0.5, OPEN_LOW), k(1.0, 1800.0, MixEase.IN)),
                MixLane.LOW to bassSwapOut(0.5, 0.125),
            ),
            into = mapOf(
                MixLane.GAIN to listOf(k(0.0, 0.0), k(0.5, 0.85, MixEase.SIN), k(1.0, 1.0)),
                MixLane.LP to listOf(k(0.0, 400.0), k(0.6, OPEN_HIGH, MixEase.OUT)),
                MixLane.LOW to bassSwapIn(0.5, 0.125),
            ),
        ),

        MixStyle(
            id = MixStyleId.EARLY_HANDOVER, name = "early handover", beatMatched = true, onGrid = true,
            bars = 8, minBars = 8, seconds = null, inStartsAt = 0.0, bassSwapAt = 0.3,
            out = mapOf(
                MixLane.GAIN to listOf(k(0.0, 1.0), k(0.3, 0.8), k(1.0, 0.0, MixEase.COS)),
                MixLane.LOW to bassSwapOut(0.3, 0.125),
                MixLane.HIGH to listOf(k(0.0, 0.0), k(1.0, -10.0)),
            ),
            into = mapOf(
                MixLane.GAIN to listOf(k(0.0, 0.0), k(0.3, 1.0, MixEase.SIN)),
                MixLane.LOW to bassSwapIn(0.3, 0.125),
            ),
        ),

        MixStyle(
            id = MixStyleId.QUICK_SWAP, name = "quick swap", beatMatched = true, onGrid = true,
            bars = 4, minBars = 1, seconds = null, inStartsAt = 0.0, bassSwapAt = 0.5,
            out = mapOf(
                MixLane.GAIN to equalOut,
                MixLane.LOW to bassSwapOut(0.5, 0.2, SOFT_KILL),
                MixLane.MID to listOf(k(0.0, 0.0), k(1.0, -6.0)),
            ),
            into = mapOf(
                MixLane.GAIN to equalIn,
                MixLane.LOW to bassSwapIn(0.5, 0.2, SOFT_KILL),
            ),
        ),

        MixStyle(
            id = MixStyleId.BEAT_ECHO_OUT, name = "echo out on the beat", beatMatched = true, onGrid = true,
            bars = 4, minBars = 2, seconds = null, inStartsAt = 0.0, bassSwapAt = 0.5,
            out = mapOf(
                MixLane.ECHO to listOf(k(0.0, 0.0), k(0.3, 0.0), k(0.5, 0.75), k(0.6, 0.0)),
                MixLane.GAIN to listOf(k(0.0, 1.0), k(0.5, 1.0), k(0.6, 0.0, MixEase.IN)),
                MixLane.HP to listOf(k(0.0, OPEN_LOW), k(0.3, OPEN_LOW), k(0.55, 500.0, MixEase.IN)),
            ),
            into = mapOf(
                MixLane.GAIN to listOf(k(0.0, 0.0), k(0.4, 0.3), k(0.6, 1.0, MixEase.SIN)),
                MixLane.LOW to listOf(k(0.0, KILL), k(0.45, KILL), k(0.55, 0.0)),
            ),
        ),
    ).associateBy { it.id }

    operator fun get(id: MixStyleId): MixStyle = ALL.getValue(id)

    fun rest(lane: MixLane): Double = when (lane) {
        MixLane.GAIN -> 1.0
        MixLane.LOW, MixLane.MID, MixLane.HIGH -> 0.0
        MixLane.HP -> OPEN_LOW
        MixLane.LP -> OPEN_HIGH
        MixLane.ECHO -> 0.0
    }

    private fun shape(ease: MixEase, u: Double): Double = when (ease) {
        MixEase.IN -> u * u
        MixEase.OUT -> 1 - (1 - u) * (1 - u)
        MixEase.SIN -> sin(u * PI / 2)
        MixEase.COS -> 1 - cos(u * PI / 2)
        MixEase.LINEAR -> u
    }

    fun laneValue(lane: MixLane, keys: List<MixKey>?, x: Double): Double {
        if (keys.isNullOrEmpty()) return rest(lane)
        if (x <= keys[0].at) return keys[0].value
        for (i in 1 until keys.size) {
            val a = keys[i - 1]
            val b = keys[i]
            if (x > b.at) continue
            val span = b.at - a.at
            val u = if (span > 0) shape(b.ease, (x - a.at) / span) else 1.0
            if (lane == MixLane.HP || lane == MixLane.LP) return exp(ln(a.value) + (ln(b.value) - ln(a.value)) * u)
            return a.value + (b.value - a.value) * u
        }
        return keys.last().value
    }

    fun value(style: MixStyle, outgoing: Boolean, lane: MixLane, x: Double): Double =
        laneValue(lane, (if (outgoing) style.out else style.into)[lane], x)
}
