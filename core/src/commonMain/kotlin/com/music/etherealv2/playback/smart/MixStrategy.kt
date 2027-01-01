package com.music.etherealv2.playback.smart

data class PairFacts(

    val haveAnalysis: Boolean,

    val outGrid: Boolean,

    val beatLocked: Boolean,

    val keysClash: Boolean,

    val vocalClash: Boolean,

    val soft: Boolean,

    val strongEntry: Boolean,

    val runwaySec: Double,

    val barsAvailable: Int,
    val outId: String,
    val inId: String,
)

data class MixDecision(

    val style: MixStyle,

    val selected: MixStyleId,

    val strategy: String,

    val why: String,

    val substitute: String? = null,
)

object MixStrategy {

    const val MIN_RUNWAY_SEC = 1.5

    private class Strategy(
        val name: String,
        val why: String,
        val applies: (PairFacts) -> Boolean,
        val candidates: (PairFacts) -> List<Pair<MixStyleId, Int>>,
    )

    private val STRATEGIES = listOf(
        Strategy(
            name = "groove",
            why = "one tempo, keys and vocals clear",
            applies = { it.beatLocked && !it.soft && !it.keysClash && !it.vocalClash },
            candidates = {
                listOf(
                    MixStyleId.BASS_SWAP to 2,
                    MixStyleId.FILTER_SWEEP to 2,
                    MixStyleId.EARLY_HANDOVER to if (it.strongEntry) 3 else 1,
                )
            },
        ),
        Strategy(
            name = "groove-clash",
            why = "one tempo, but the keys or the vocals clash: kept short",
            applies = { it.beatLocked && !it.soft },
            candidates = {
                listOf(
                    MixStyleId.BEAT_ECHO_OUT to if (it.vocalClash) 2 else 1,
                    MixStyleId.QUICK_SWAP to if (it.vocalClash) 1 else 2,
                )
            },
        ),
        Strategy(
            name = "phrase",
            why = "tempi too far apart to match: placed on the phrase",
            applies = { it.outGrid && !it.soft },
            candidates = {
                if (it.vocalClash || it.keysClash) {
                    listOf(MixStyleId.ECHO_OUT to 2, MixStyleId.FILTER_HANDOVER to 1)
                } else {
                    listOf(MixStyleId.FILTER_HANDOVER to 2, MixStyleId.ECHO_OUT to 1)
                }
            },
        ),
        Strategy(
            name = "soft",
            why = "a loose pulse: no beat mix",
            applies = { it.soft },
            candidates = { listOf(MixStyleId.SOFT_LANDING to 1) },
        ),
    )

    fun pairHash(outId: String, inId: String): Long {
        var h = 5381L
        for (b in "$outId:$inId".encodeToByteArray()) h = ((h shl 5) + h + (b.toLong() and 0xFF)) and 0xFFFFFFFFL
        return h
    }

    private fun pick(candidates: List<Pair<MixStyleId, Int>>, f: PairFacts): MixStyleId {
        val usable = candidates.filter { (id, w) ->
            val style = MixStyles[id]
            w > 0 && (!style.onGrid || style.minBars <= f.barsAvailable)
        }
        if (usable.isEmpty()) return candidates.first().first
        val top = usable.maxOf { it.second }
        val tied = usable.filter { it.second == top }
        return if (tied.size == 1) tied[0].first else tied[(pairHash(f.outId, f.inId) % tied.size).toInt()].first
    }

    fun select(f: PairFacts): MixDecision {
        if (f.runwaySec < MIN_RUNWAY_SEC) {
            return MixDecision(
                MixStyles[MixStyleId.SEAM], MixStyleId.SEAM, "refused",
                "${(f.runwaySec * 10).toInt() / 10.0} s left: gapless",
            )
        }
        if (!f.haveAnalysis) {
            return MixDecision(MixStyles[MixStyleId.CROSSFADE], MixStyleId.CROSSFADE, "fallback", "not analysed in time")
        }
        for (s in STRATEGIES) {
            if (!s.applies(f)) continue
            val selected = pick(s.candidates(f), f)
            var style = MixStyles[selected]
            var substitute: String? = null
            if (style.onGrid && style.minBars > f.barsAvailable) {
                val shorter = if (style.beatMatched && f.barsAvailable >= MixStyles[MixStyleId.QUICK_SWAP].minBars) {
                    MixStyleId.QUICK_SWAP
                } else {
                    MixStyleId.CROSSFADE
                }
                substitute = "short-runway ${selected.id} → ${shorter.id}"
                style = MixStyles[shorter]
            }
            return MixDecision(style, selected, s.name, s.why, substitute)
        }
        return MixDecision(
            MixStyles[MixStyleId.CROSSFADE], MixStyleId.CROSSFADE, "fallback",
            if (f.outGrid) "no strategy fits" else "this song has no beat grid at its end",
        )
    }
}
