package com.music.etherealv2.data.lyrics

internal const val MIN_GAP_MS = 4_000L

internal fun List<LyricLine>.withInstrumentalGaps(): List<LyricLine> {
    if (isEmpty()) return this
    val out = ArrayList<LyricLine>(size + 4)

    if (first().timeMs >= MIN_GAP_MS) out += LyricLine(0L, "")
    forEachIndexed { index, line ->
        out += line
        val next = getOrNull(index + 1) ?: return@forEachIndexed
        if (!line.hasKnownEnd) return@forEachIndexed
        val silence = next.timeMs - line.endMs

        if (silence >= MIN_GAP_MS && line.endMs > line.timeMs) out += LyricLine(line.endMs, "")
    }
    return out
}

private val INSTRUMENTAL_MARKS = setOf(0x266A, 0x266B, 0x266C, 0x2669, 0x1F3B5, 0x1F3B6)

internal fun isInstrumentalMark(text: String): Boolean {
    var any = false
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        when {
            cp in INSTRUMENTAL_MARKS -> any = true

            !Character.isWhitespace(cp) && cp != 0xFE0F && cp != 0xFE0E -> return false
        }
        i += Character.charCount(cp)
    }
    return any
}

internal fun List<LyricLine>.withoutDoubledGaps(): List<LyricLine> =
    filterIndexed { index, line -> !line.isGap || getOrNull(index - 1)?.isGap != true }
