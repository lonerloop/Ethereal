package com.music.etherealv2.playback.smart

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

data class MixGrid(
    val beatSec: Double,
    val downbeatSec: Double,
    val bpm: Double,

    val confidence: Double,
) {
    val barSec: Double get() = beatSec * BEATS_PER_BAR
    val phraseSec: Double get() = beatSec * BEATS_PER_PHRASE

    fun phraseAtOrBefore(t: Double) = downbeatSec + floor((t - downbeatSec) / phraseSec) * phraseSec
    fun phraseAtOrAfter(t: Double) = downbeatSec + ceil((t - downbeatSec) / phraseSec) * phraseSec
    fun downbeatAtOrAfter(t: Double) = downbeatSec + ceil((t - downbeatSec) / barSec) * barSec

    companion object {
        const val BEATS_PER_BAR = 4
        const val BEATS_PER_PHRASE = 32
    }
}

data class MixPlanInput(

    val out: TrackAnalysis,

    val into: TrackAnalysis,
    val outId: String,
    val inId: String,

    val outDurationSec: Double,
    val inDurationSec: Double,

    val earliestOutSec: Double,

    val maxBars: Int = 16,

    val seamReason: String? = null,
)

data class MixPlan(
    val style: MixStyle,
    val decision: MixDecision,
    val facts: PairFacts,

    val mixOutSec: Double,

    val mixInSec: Double,

    val inStartDelaySec: Double,

    val durationSec: Double,

    val rate: Double,

    val bars: Int?,

    val beatSec: Double?,
    val bassSwapAt: Double?,
    val outBpm: Double,
    val inBpm: Double,
) {

    val describe: String
        get() = "${style.name} by ${decision.strategy}: ${decision.why}" +
            (decision.substitute?.let { " ($it)" } ?: "")
}

object MixPlanner {

    const val MIN_GRID_CONFIDENCE = 0.2

    private const val FADE_CAP_SEC = 20.0
    private const val FADE_CAP_SHARE = 0.25

    private const val SILENCE_DB = 45.0

    private const val LEVEL_EDGE_SEC = 0.25

    const val LAST_PART_SHARE = 0.75

    private const val END_GUARD_SEC = 0.3

    private val BAR_STEPS = intArrayOf(16, 8, 4, 2, 1)

    private const val KEY_CONFIDENT = 0.25

    private const val SUNG_SHARE = 0.3

    private const val VOCAL_ACTIVE = 0.25

    private const val SOFT_BEAT_CONFIDENCE = 0.5

    private const val STRONG_ENTRY = 0.8

    private const val SEARCH_PHRASES = 2

    private const val SCORE_SPAN_SEC = 15.0

    private const val IN_TAIL_GUARD_SEC = 15.0

    private const val MAX_SLOW_DOWN = 0.1
    private const val MAX_SPEED_UP = 0.25

    fun stretchAllowed(rate: Double): Boolean =
        if (rate >= 1) rate - 1 <= MAX_SPEED_UP else 1 - rate <= MAX_SLOW_DOWN

    fun effectiveBlendBars(requestedBars: Int, fromConfidence: Double, toConfidence: Double): Int {
        val conf = min(fromConfidence, toConfidence)
        if (conf >= 0.6) return requestedBars
        if (conf >= 0.45) return min(requestedBars, 8)
        return min(requestedBars, 4)
    }

    private fun foldRate(raw: Double): Double =
        listOf(raw, raw / 2, raw * 2).minByOrNull { abs(it - 1) }!!

    private fun mapConfidence(raw: Double) = ((raw - 0.35) / 0.6).coerceIn(0.0, 1.0)

    private fun gridOf(side: BeatSide?): MixGrid? {
        if (side == null || side.bpm <= 0) return null
        val downbeat = side.downbeats.firstOrNull() ?: side.beats.firstOrNull() ?: return null
        return MixGrid(60.0 / side.bpm, downbeat, side.bpm, mapConfidence(side.confidence))
    }

    private fun wholeGrid(a: TrackAnalysis): MixGrid? {
        if (a.bpm <= 0 || a.beatInterval <= 0) return null
        val downbeat = a.downbeats.firstOrNull() ?: a.firstBeat
        return MixGrid(a.beatInterval, downbeat, 60.0 / a.beatInterval, mapConfidence(a.beatConfidence))
    }

    fun gridFor(a: TrackAnalysis, outgoing: Boolean): MixGrid? {
        if (!a.isUsable) return null
        return gridOf(if (outgoing) a.tailBeats else a.headBeats) ?: wholeGrid(a)
    }

    private fun usableGrid(a: TrackAnalysis, outgoing: Boolean): MixGrid? =
        gridFor(a, outgoing)?.takeIf { it.confidence >= MIN_GRID_CONFIDENCE }

    private fun energyAt(a: TrackAnalysis, grid: MixGrid?, t: Double): Double {
        val curve = a.energyCurve
        if (curve.isEmpty()) return 0.5
        val window = grid?.let { it.beatSec * 16 } ?: 4.0
        fun windowAt(k: Int): Double? {
            val from = k * window
            val to = from + window
            var sum = 0.0
            var n = 0
            for (s in curve) if (s.time >= from && s.time < to) {
                sum += s.energy
                n++
            }
            return if (n > 0) sum / n else null
        }
        val last = (curve.last().time / window).toInt()
        val peak = (0..last).mapNotNull(::windowAt).maxOrNull()?.takeIf { it > 0 } ?: return 0.5
        val k = floor(t / window).toInt().coerceIn(0, last)
        val here = windowAt(k) ?: curve.minByOrNull { abs(it.time - t) }!!.energy
        return (here / peak).coerceIn(0.0, 1.0)
    }

    fun soundStart(a: TrackAnalysis): Double? {
        val floor = silenceFloor(a) ?: return null
        val head = a.levelWindows.firstOrNull { it.startTime <= LEVEL_EDGE_SEC } ?: return null
        val first = head.values.indexOfFirst { it > 0f && it >= floor }
        if (first < 0) return null
        return head.startTime + first / head.frameRate
    }

    fun soundEnd(a: TrackAnalysis, durationSec: Double): Double? {
        val floor = silenceFloor(a) ?: return null
        val tail = a.levelWindows.lastOrNull { it.endTime >= durationSec - LEVEL_EDGE_SEC } ?: return null
        val last = tail.values.indexOfLast { it > 0f && it >= floor }
        if (last < 0) return null
        return min(durationSec, tail.startTime + (last + 1) / tail.frameRate)
    }

    private fun silenceFloor(a: TrackAnalysis): Double? {
        val peak = a.levelWindows.maxOfOrNull { w -> w.values.maxOrNull()?.toDouble() ?: 0.0 } ?: return null
        if (peak <= 0) return null
        return peak - SILENCE_DB / 60.0
    }

    fun sungShare(windows: List<CurveWindow>, from: Double, to: Double): Double? {
        if (windows.isEmpty() || !(to > from)) return null
        var sung = 0
        var n = 0
        var covered = 0.0
        for (w in windows) {
            val a = max(0, ceil((from - w.startTime) * w.frameRate).toInt())
            val b = min(w.values.size, floor((to - w.startTime) * w.frameRate).toInt())
            for (i in a until b) {
                n++
                if (w.values[i] > VOCAL_ACTIVE) sung++
            }
            if (b > a) covered += (b - a) / w.frameRate
        }
        return if (n > 0 && covered >= (to - from) * 0.8) sung.toDouble() / n else null
    }

    private val PITCH = mapOf(
        "C" to 0, "C♯" to 1, "C#" to 1, "D♭" to 1, "Db" to 1, "D" to 2, "D♯" to 3, "D#" to 3, "E♭" to 3, "Eb" to 3,
        "E" to 4, "F" to 5, "F♯" to 6, "F#" to 6, "G♭" to 6, "Gb" to 6, "G" to 7, "G♯" to 8, "G#" to 8,
        "A♭" to 8, "Ab" to 8, "A" to 9, "A♯" to 10, "A#" to 10, "B♭" to 10, "Bb" to 10, "B" to 11,
    )

    fun camelot(key: String): Pair<Int, Boolean>? {
        val parts = key.trim().split(' ')
        val pitch = PITCH[parts.firstOrNull()] ?: return null
        val minor = when (parts.getOrNull(1)?.lowercase()) {
            "minor" -> true
            "major" -> false
            else -> return null
        }
        val major = if (minor) (pitch + 3) % 12 else pitch
        return ((7 * major + 7) % 12 + 1) to minor
    }

    fun camelotScore(from: Pair<Int, Boolean>, to: Pair<Int, Boolean>): Double {
        fun dist(a: Int, b: Int) = min((a - b + 12) % 12, (b - a + 12) % 12)
        if (from.second == to.second) {
            return when (dist(from.first, to.first)) {
                0 -> 3.0
                1 -> 2.5
                2 -> 1.0
                else -> 0.0
            }
        }
        return if (dist(from.first, to.first) == 0) 2.5 else 0.0
    }

    fun clampMixIn(mixIn: Double, into: TrackAnalysis, blendInputSec: Double, durationSec: Double): Double {
        val safe = max(0.0, mixIn)
        if (durationSec <= 0) return safe
        val outro = into.outroStartTime.takeIf { it > 0 && it <= durationSec } ?: durationSec
        return min(safe, max(0.0, outro - blendInputSec - IN_TAIL_GUARD_SEC))
    }

    fun plan(input: MixPlanInput): MixPlan {
        val out = input.out
        val into = input.into
        val haveAnalysis = out.isUsable && into.isUsable
        val outDur = input.outDurationSec.takeIf { it > 0 } ?: out.duration
        val inDur = input.inDurationSec.takeIf { it > 0 } ?: into.duration
        val audibleEnd = min(
            outDur,
            (if (out.isUsable) soundEnd(out, outDur) else null)
                ?: out.contentEndTime.takeIf { out.isUsable && it > 1 }
                ?: outDur,
        )
        val inStart = if (into.isUsable) max(0.0, soundStart(into) ?: into.audibleStartTime ?: 0.0) else 0.0

        val lastPart = min(LAST_PART_SHARE * outDur, max(0.0, audibleEnd - END_GUARD_SEC))
        val earliest = max(max(0.0, input.earliestOutSec), lastPart)
        val fadeCap = min(FADE_CAP_SEC, FADE_CAP_SHARE * outDur)
        val runwaySec = max(0.0, audibleEnd - END_GUARD_SEC - earliest)

        val outGrid = usableGrid(out, outgoing = true)
        val inGrid = if (haveAnalysis) usableGrid(into, outgoing = false) else null
        var rate = 1.0
        var beatLocked = false
        if (outGrid != null && inGrid != null) {
            rate = foldRate(outGrid.bpm / inGrid.bpm)
            beatLocked = stretchAllowed(rate)
        }
        val barsAvailable = outGrid?.let { floor(min(runwaySec, fadeCap) / it.barSec).toInt() } ?: 0

        val probeOut = outGrid?.let { naturalExit(out, it, audibleEnd, 8 * it.barSec, lastPart) } ?: max(0.0, audibleEnd - 10)
        val probeOutEnd = outGrid?.let { probeOut + 8 * it.barSec } ?: audibleEnd
        val probeIn = inGrid?.let { naturalEntry(into, it, 8 * it.barSec) } ?: inStart
        val probeInEnd = probeIn + (inGrid?.let { 8 * it.barSec } ?: 10.0)

        val outSung = sungShare(out.vocalWindows, probeOut, probeOutEnd) ?: 0.0
        val inSung = if (haveAnalysis) sungShare(into.vocalWindows, probeIn, probeInEnd) ?: 0.0 else 0.0
        val outConf = out.tailBeats?.confidence
        val inConf = if (haveAnalysis) into.headBeats?.confidence else null
        val outKey = camelot(out.key)
        val inKey = camelot(into.key)
        val facts = PairFacts(
            haveAnalysis = haveAnalysis,
            outGrid = outGrid != null,
            beatLocked = beatLocked,
            keysClash = haveAnalysis && outKey != null && inKey != null &&
                out.keyConfidence >= KEY_CONFIDENT && into.keyConfidence >= KEY_CONFIDENT &&
                camelotScore(outKey, inKey) == 0.0,
            vocalClash = outSung > SUNG_SHARE && inSung > SUNG_SHARE,
            soft = haveAnalysis && (
                (outConf != null && outConf < SOFT_BEAT_CONFIDENCE) || (inConf != null && inConf < SOFT_BEAT_CONFIDENCE)
                ),
            strongEntry = haveAnalysis && energyAt(into, inGrid, probeIn) >= STRONG_ENTRY,
            runwaySec = runwaySec,
            barsAvailable = barsAvailable,
            outId = input.outId,
            inId = input.inId,
        )

        var decision = input.seamReason?.let {
            MixDecision(MixStyles[MixStyleId.SEAM], MixStyleId.SEAM, "seam", it)
        } ?: MixStrategy.select(facts)
        val outBpm = outGrid?.bpm ?: 0.0
        val inBpm = inGrid?.bpm ?: 0.0

        if (decision.style.id == MixStyleId.SEAM) {
            val dur = decision.style.seconds!!
            return MixPlan(
                style = decision.style, decision = decision, facts = facts,
                mixOutSec = max(earliest, audibleEnd - dur),
                mixInSec = clampMixIn(inStart, into, dur, inDur),
                inStartDelaySec = 0.0, durationSec = dur, rate = 1.0,
                bars = null, beatSec = null, bassSwapAt = null, outBpm = outBpm, inBpm = inBpm,
            )
        }

        if (decision.style.onGrid && outGrid != null) {
            val style = decision.style
            var cap = minOf(style.bars ?: 8, input.maxBars, barsAvailable)
            if (style.beatMatched) cap = min(cap, effectiveBlendBars(cap, outGrid.confidence, inGrid?.confidence ?: 0.0))
            var bars = BAR_STEPS.firstOrNull { it <= cap } ?: 0
            var blendIn = bars * outGrid.barSec

            val anchor = naturalExit(out, outGrid, audibleEnd, blendIn, lastPart)
            val latest = audibleEnd - END_GUARD_SEC - blendIn
            var exits = listOf(0, -1, 1, -2, 2)
                .filter { abs(it) <= SEARCH_PHRASES }
                .map { anchor + it * outGrid.phraseSec }
                .filter { it >= 0 && it >= earliest - 1e-6 && it <= latest + 1e-6 }
            if (exits.isEmpty()) {

                val x = outGrid.downbeatAtOrAfter(earliest)
                val room = audibleEnd - END_GUARD_SEC - x
                bars = BAR_STEPS.firstOrNull { it <= min(bars, floor(room / outGrid.barSec).toInt()) } ?: 0
                blendIn = bars * outGrid.barSec
                exits = if (bars > 0) listOf(x) else emptyList()
            }
            if (bars > 0 && exits.isNotEmpty()) {
                val durationSec = blendIn
                val inSpan = if (style.beatMatched) durationSec * rate else durationSec * (1 - style.inStartsAt)

                val inAnchor: Double
                val entries: List<Double>
                if (style.beatMatched && inGrid != null) {
                    inAnchor = naturalEntry(into, inGrid, inSpan)
                    entries = (listOf(0, -1, 1).map { inAnchor + it * inGrid.phraseSec } + inGrid.downbeatSec)
                        .filter { it >= inGrid.downbeatSec - 1e-6 }
                        .distinct()
                } else {
                    inAnchor = inGrid?.downbeatSec ?: inStart
                    entries = listOf(inAnchor)
                }

                var bestX = exits[0]
                var bestY = entries[0]
                var bestScore = Double.NEGATIVE_INFINITY
                for (x in exits) {
                    val vOut = sungShare(out.vocalWindows, x, x + blendIn) ?: 0.0
                    for (y in entries) {
                        val vIn = if (haveAnalysis) sungShare(into.vocalWindows, y, y + inSpan) ?: 0.0 else 0.0
                        val score =
                            0.6 * (1 - abs(energyAt(out, outGrid, x) - energyAt(into, inGrid, y))) -
                                0.25 * min(1.0, abs(x - anchor) / SCORE_SPAN_SEC) -
                                0.15 * min(1.0, abs(y - inAnchor) / SCORE_SPAN_SEC) -
                                0.4 * vOut * vIn
                        if (score > bestScore + 1e-9) {
                            bestX = x
                            bestY = y
                            bestScore = score
                        }
                    }
                }

                var mixIn = bestY
                val clamped = clampMixIn(mixIn, into, inSpan, inDur)
                mixIn = if (clamped < mixIn && inGrid != null) {

                    val over = mixIn - clamped
                    val byPhrase = mixIn - ceil(over / inGrid.phraseSec) * inGrid.phraseSec
                    val byBar = mixIn - ceil(over / inGrid.barSec) * inGrid.barSec
                    if (byPhrase >= 0) byPhrase else if (byBar >= 0) byBar else clamped
                } else {
                    clamped
                }

                return MixPlan(
                    style = style, decision = decision, facts = facts,
                    mixOutSec = bestX, mixInSec = mixIn,
                    inStartDelaySec = style.inStartsAt * durationSec,
                    durationSec = durationSec,
                    rate = if (style.beatMatched) rate else 1.0,
                    bars = bars, beatSec = outGrid.beatSec, bassSwapAt = style.bassSwapAt,
                    outBpm = outBpm, inBpm = inBpm,
                )
            }

            decision = decision.copy(style = MixStyles[MixStyleId.CROSSFADE], substitute = "no-room ${style.id.id} → crossfade")
        }

        val style = if (decision.style.onGrid) MixStyles[MixStyleId.CROSSFADE] else decision.style
        if (style != decision.style) {
            decision = decision.copy(style = style, substitute = "no-grid ${decision.style.id.id} → crossfade")
        }
        val durationSec = max(0.5, minOf(style.seconds ?: 8.0, fadeCap, runwaySec))
        return MixPlan(
            style = style, decision = decision, facts = facts,
            mixOutSec = max(earliest, audibleEnd - END_GUARD_SEC - durationSec),
            mixInSec = clampMixIn(inStart, into, durationSec, inDur),
            inStartDelaySec = style.inStartsAt * durationSec,
            durationSec = durationSec, rate = 1.0,
            bars = null, beatSec = null, bassSwapAt = style.bassSwapAt, outBpm = outBpm, inBpm = inBpm,
        )
    }

    private fun naturalExit(out: TrackAnalysis, g: MixGrid, audibleEnd: Double, blendIn: Double, lastPart: Double): Double {
        val outro = min(out.outroStartTime.takeIf { it >= lastPart } ?: audibleEnd, audibleEnd)
        return max(0.0, min(g.phraseAtOrBefore(outro - blendIn), g.phraseAtOrBefore(audibleEnd - blendIn - g.barSec)))
    }

    private fun naturalEntry(into: TrackAnalysis, g: MixGrid, inSpan: Double): Double {
        val fullEnergy = g.phraseAtOrAfter(max(into.introEndTime, g.downbeatSec))
        return max(g.downbeatSec, fullEnergy - inSpan)
    }

    fun toTransitionPlan(plan: MixPlan): TransitionPlan {
        val style = plan.style
        val end = plan.mixOutSec + plan.durationSec
        val echo = plan.beatSec?.takeIf { style.echoes && it > 0 }?.let { beat ->
            var delay = beat
            while (delay > MAX_ECHO_SECONDS) delay /= 2
            delay
        } ?: 0.0
        return TransitionPlan(
            markerVisible = style.id != MixStyleId.SEAM,
            reason = plan.describe,
            transitionStart = plan.mixOutSec,
            transitionEnd = end,
            fadeSeconds = plan.durationSec,
            transitionStyle = when {
                style.id == MixStyleId.SEAM -> TransitionStyle.GAPLESS
                style.beatMatched -> TransitionStyle.DJ_BLEND
                style.onGrid -> TransitionStyle.DJ_FILTER
                else -> TransitionStyle.EQUAL_POWER
            },
            incomingCueTime = plan.mixInSec,
            incomingPlaybackRate = plan.rate,
            outgoingPlaybackRate = 1.0,
            transitionBeats = (plan.bars ?: 0) * MixGrid.BEATS_PER_BAR,
            bassSwap = plan.bassSwapAt != null,
            beatSeconds = plan.beatSec ?: 0.0,
            echoSeconds = echo,
            policyReasons = listOfNotNull(plan.decision.strategy, plan.decision.why, plan.decision.substitute),
            mixStyle = style.id.id,
            mixStyleName = style.name,
            inStartFraction = style.inStartsAt,
        )
    }
}
