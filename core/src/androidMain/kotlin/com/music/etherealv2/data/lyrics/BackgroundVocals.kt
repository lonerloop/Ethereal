package com.music.etherealv2.data.lyrics

fun List<LyricLine>.withBackgroundVocals(): List<LyricLine> =
    map { it.splitTrailingBracket() }

private fun LyricLine.splitTrailingBracket(): LyricLine {

    if (background != null || isGap) return this

    val open = bracketStart(text) ?: return this
    val lead = text.substring(0, open).trimEnd()
    val backing = text.substring(open).trim()
    if (lead.isEmpty() || !backing.any { it.isLetterOrDigit() }) return this

    if (words.isEmpty()) {

        return copy(
            text = lead,
            background = LyricLine(timeMs, backing, sungUntilMs = sungUntilMs),
        )
    }

    val split = words.indexOfFirstStartingAt(open) ?: return this
    if (split <= 0) return this

    val backingWords = words.drop(split)
    return copy(
        text = lead,
        words = words.take(split),
        background = LyricLine(
            timeMs = backingWords.first().startMs,
            text = backing,
            words = backingWords,
        ),
    )
}

internal class LrcRow(val line: String) {

    val backgrounds = ArrayList<String>()
}

internal fun lrcRows(lrc: String, isLead: (String) -> Boolean): List<LrcRow> {
    val rows = ArrayList<LrcRow>()
    var lead: LrcRow? = null
    for (line in lrc.lineSequence()) {
        val body = BACKGROUND_TAG.matchEntire(line)?.groupValues?.get(1)
        if (body != null) {
            lead?.backgrounds?.add(body)
            continue
        }
        val row = LrcRow(line)
        rows += row
        if (isLead(line)) lead = row
    }
    return rows
}

internal fun LyricLine.withBackgroundRows(bodies: List<String>): LyricLine =
    bodies.fold(this) { line, body ->
        val backing = LrcLib.backgroundLine(body, line.timeMs) ?: return@fold line
        val merged = line.background?.let { earlier ->
            LyricLine(
                timeMs = minOf(earlier.timeMs, backing.timeMs),
                text = earlier.text + " " + backing.text,
                words = if (earlier.isWordSynced && backing.isWordSynced) earlier.words + backing.words else emptyList(),
            )
        } ?: backing
        line.copy(background = merged)
    }

private val BACKGROUND_TAG = Regex("""^\s*\[bg:(.*)]\s*$""", RegexOption.IGNORE_CASE)

private fun List<LyricWord>.indexOfFirstStartingAt(offset: Int): Int? {
    var at = 0
    forEachIndexed { index, word ->
        if (at == offset) return index
        if (at > offset) return null

        at += word.text.length + 1
    }
    return null
}

private fun bracketStart(text: String): Int? {
    if (!text.endsWith(')')) return null
    var depth = 0
    for (index in text.indices.reversed()) {
        when (text[index]) {
            ')' -> depth++
            '(' -> {
                depth--
                if (depth == 0) return index.takeIf { it > 0 }
            }
        }
    }
    return null
}
