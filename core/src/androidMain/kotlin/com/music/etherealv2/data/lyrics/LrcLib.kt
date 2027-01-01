package com.music.etherealv2.data.lyrics

import com.music.etherealv2.data.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import kotlin.math.abs

object LrcLib {

    private const val BASE = "https://lrclib.net/api"
    private const val AGENT = "Ethereal (https://github.com/ethereal)"

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun lyrics(title: String, artist: String, durationMs: Long): List<LyricLine>? =
        withContext(Dispatchers.IO) {
            val cleanTitle = title.clean()
            val cleanArtist = artist.clean()
            val seconds = (durationMs / 1000).toInt()

            val exact = runCatching { exactMatch(cleanTitle, cleanArtist, seconds) }.getOrNull()
            val synced = exact ?: runCatching { bestSearchHit(cleanTitle, cleanArtist, seconds) }
                .getOrNull()
            synced?.let(::parseLrc)?.takeIf { it.isNotEmpty() }
        }

    private fun exactMatch(title: String, artist: String, seconds: Int): String? {
        val url = "$BASE/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .addQueryParameter("duration", seconds.toString())
            .build()
        val body = get(url.toString()) ?: return null
        return (json.parseToJsonElement(body) as? JsonObject)
            ?.get("syncedLyrics")?.jsonPrimitive?.contentOrNull
    }

    private fun bestSearchHit(title: String, artist: String, seconds: Int): String? {
        val url = "$BASE/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .build()
        val body = get(url.toString()) ?: return null
        val hits = json.parseToJsonElement(body) as? JsonArray ?: return null
        return hits.mapNotNull { it as? JsonObject }
            .filter { it["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.isNotBlank() == true }
            .minByOrNull {
                val d = it["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                abs(d - seconds)
            }
            ?.get("syncedLyrics")?.jsonPrimitive?.contentOrNull
    }

    private fun get(url: String): String? {
        val request = Request.Builder().url(url).header("User-Agent", AGENT).build()
        Http.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return response.body?.string()
        }
    }

    fun parseLrc(lrc: String): List<LyricLine> {

        val all = lrcRows(lrc) { STAMP.containsMatchIn(it) }.asSequence().flatMap { row ->
            val line = row.line

            val stamps = generateSequence(STAMP.find(line)) { previous ->
                STAMP.find(line, previous.range.last + 1)?.takeIf {
                    line.substring(previous.range.last + 1, it.range.first).isBlank()
                }
            }.toList()
            if (stamps.isEmpty()) return@flatMap emptySequence()
            val body = line.substring(stamps.last().range.last + 1)

            val (marked, alignment) = stripAlignmentMarker(body)

            val voice = VOICE_TAG.find(marked)
            val text = voice?.let { marked.substring(it.range.last + 1) } ?: marked
            val singer = voice?.groupValues?.get(1)?.lowercase()
            val sung = stamps.map { match ->
                val (minutes, seconds, fraction) = match.destructured

                val fractionMs = when (fraction.length) {
                    2 -> fraction.toLong() * 10
                    3 -> fraction.toLong()
                    else -> 0L
                }
                singer to LyricLine(
                    timeMs = minutes.toLong() * 60_000 + seconds.toLong() * 1_000 + fractionMs,

                    text = EnhancedLrc.decodeEntities(text.replace(WORD_STAMP, "")).trim(),
                    words = parseWordRuns(text),
                    alignment = alignment,
                )
            }
            if (row.backgrounds.isEmpty()) return@flatMap sung.asSequence()
            val backed = sung.map { (voice, lyric) -> voice to lyric.withBackgroundRows(row.backgrounds) }

            val backing = backed.first().second.background
            val owner = if (backing?.isWordSynced == true) {
                backed.indexOfLast { it.second.timeMs <= backing.timeMs }.coerceAtLeast(0)
            } else {
                -1
            }
            backed.mapIndexed { index, pair ->
                if (owner < 0 || index == owner) pair else sung[index]
            }.asSequence()
        }.sortedBy { it.second.timeMs }.toList()
            .let { voiced ->
                if (voiced.none { it.first != null }) return@let voiced.map { it.second }

                val sides = lineAlignments(voiced.map { it.first }, emptyMap())
                voiced.mapIndexed { i, (voice, line) -> if (voice == null) line else line.copy(alignment = sides[i]) }
            }

        val kept = all.filterIndexed { index, line ->
            if (!line.isGap) return@filterIndexed true

            val next = all.getOrNull(index + 1) ?: return@filterIndexed true
            next.timeMs - line.timeMs >= MIN_GAP_MS
        }

        val first = kept.firstOrNull() ?: return kept
        return if (!first.isGap && first.timeMs >= MIN_GAP_MS) {
            listOf(LyricLine(0L, "")) + kept
        } else {
            kept
        }
    }

    private fun stripAlignmentMarker(body: String): Pair<String, LyricAlignment> {
        if (body.startsWith(ALIGNMENT_MARKER)) {
            return body.substringAfter(ALIGNMENT_MARKER) to LyricAlignment.End
        }
        return body to LyricAlignment.Start
    }

    private const val ALIGNMENT_MARKER = "<R>"

    private fun String.clean(): String = this
        .replace(NOISE, " ")
        .substringBefore(" | ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .ifBlank { this }

    private fun parseWordRuns(body: String): List<LyricWord> {
        val marks = WORD_STAMP.findAll(body).toList()
        if (marks.isEmpty()) return emptyList()
        val runs = marks.mapIndexed { index, mark ->
            val until = marks.getOrNull(index + 1)?.range?.first ?: body.length
            msOf(mark) to body.substring(mark.range.last + 1, until)
        }

        return wordsFromRuns(
            runs.mapIndexed { index, (startMs, text) ->
                TimedRun(startMs, runs.getOrNull(index + 1)?.first ?: startMs, EnhancedLrc.decodeEntities(text))
            }.withoutClosingStamps(),
        )
    }

    internal fun backgroundLine(body: String, leadMs: Long): LyricLine? {
        val text = EnhancedLrc.decodeEntities(body.replace(WORD_STAMP, "")).trim()
        if (text.isEmpty()) return null
        val words = parseWordRuns(body)
        return LyricLine(timeMs = words.firstOrNull()?.startMs ?: leadMs, text = text, words = words)
    }

    private fun msOf(mark: MatchResult): Long {
        val (minutes, seconds, fraction) = mark.destructured
        val fractionMs = when (fraction.length) {
            2 -> fraction.toLong() * 10
            3 -> fraction.toLong()
            else -> 0L
        }
        return minutes.toLong() * 60_000 + seconds.toLong() * 1_000 + fractionMs
    }

    private val STAMP = Regex("""\[(\d{1,2}):(\d{2})[.:](\d{2,3})]""")
    private val VOICE_TAG = Regex("""^\s*(v\d+):\s*""", RegexOption.IGNORE_CASE)
    private val WORD_STAMP = Regex("""<(\d{1,3}):(\d{2})[.:](\d{2,3})>""")
    private val NOISE = Regex(
        """\((?:from|feat\.?|official|lyrical|video|audio|remix)[^)]*\)|\[[^]]*]|""" +
            """\b(?:official (?:video|audio|music video)|lyrical|full song|4k video)\b""",
        RegexOption.IGNORE_CASE,
    )
}
