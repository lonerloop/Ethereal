package com.music.etherealv2.playback

import com.music.etherealv2.data.sources.StreamFormat
import java.util.Locale
import kotlin.math.ceil

internal object SmartBufferProtocol {

    data class ContentRange(val start: Long, val end: Long, val total: Long)

    data class BufferProfile(
        val bytesPerSecond: Double? = null,

        val chunkBytes: Long = 0L,

        val seekAheadBytes: Long = 0L,
    )

    fun contentLengthFromQuery(url: String): Long? {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null
        return query.split('&').firstNotNullOfOrNull { pair ->
            val name = pair.substringBefore('=')
            if (name != "clen") return@firstNotNullOfOrNull null
            pair.substringAfter('=', "").toLongOrNull()?.takeIf { it > 0 }
        }
    }

    fun parseContentRange(header: String?): ContentRange? {
        if (header == null) return null
        val value = header.trim()
        if (!value.startsWith("bytes ", ignoreCase = true)) return null
        val rangeAndTotal = value.substringAfter(' ', "").trim()
        val range = rangeAndTotal.substringBefore('/')
        val total = rangeAndTotal.substringAfter('/', "").toLongOrNull() ?: return null
        val start = range.substringBefore('-').toLongOrNull() ?: return null
        val end = range.substringAfter('-', "").toLongOrNull() ?: return null

        if (start < 0 || end < start || total <= 0 || end >= total) return null
        return ContentRange(start, end, total)
    }

    fun parseContentRangeTotal(header: String?): Long? {
        if (header == null) return null
        val value = header.trim()
        if (!value.startsWith("bytes ", ignoreCase = true)) return null
        val rangeAndTotal = value.substringAfter(' ', "").trim()
        if (!rangeAndTotal.startsWith("*/")) return null
        return rangeAndTotal.substringAfter("*/", "").toLongOrNull()?.takeIf { it >= 0 }
    }

    fun stateOf(written: Long, total: Long): SmartTrackBuffer.State = when {
        total > 0 && written >= total -> SmartTrackBuffer.State.FULLY_BUFFERED
        written <= 0 -> SmartTrackBuffer.State.BUFFERING
        else -> SmartTrackBuffer.State.PARTIALLY_BUFFERED
    }

    fun nextChunk(position: Long, total: Long, chunkBytes: Long): Long {
        val remaining = (total - position).coerceAtLeast(0)
        return minOf(chunkBytes, remaining)
    }

    fun profileFor(
        format: StreamFormat?,
        durationSec: Int?,
        totalBytes: Long?,
        url: String,
    ): BufferProfile {
        val stated = format ?: formatFromUrl(url)
        val explicitKbps = stated?.kbps?.takeIf { it > 0 && !stated.kbpsInferred }
        val inferredKbps = stated?.kbps?.takeIf { it > 0 }
        val perSecond = explicitKbps?.let { it * 125.0 }
            ?: if (totalBytes != null && totalBytes > 0 && durationSec != null && durationSec > 0) {
                totalBytes.toDouble() / durationSec
            } else {
                null
            }
            ?: losslessBytesPerSecond(stated)
            ?: inferredKbps?.let { it * 125.0 }
            ?: bitrateFromUrl(url)?.let { it * 125.0 }
        if (perSecond == null || perSecond <= 0.0) return BufferProfile()

        val chunk = ceil(perSecond * TARGET_CHUNK_SECONDS)
            .toLong()
            .coerceAtMost(MAX_ADAPTIVE_CHUNK_BYTES)
        val seek = ceil(perSecond * TARGET_SEEK_SECONDS)
            .toLong()
            .coerceIn(MIN_ADAPTIVE_SEEK_BYTES, MAX_ADAPTIVE_SEEK_BYTES)
        return BufferProfile(perSecond, chunk, seek)
    }

    fun formatFromUrl(url: String): StreamFormat? {
        val withoutFragment = url.substringBefore('#')
        val hasQuery = withoutFragment.contains('?')
        val query = if (hasQuery) withoutFragment.substringAfter('?', "") else ""
        if (!hasQuery && withoutFragment.substringAfterLast('.').isEmpty()) return null
        var mime: String? = null
        for (pair in query.split('&')) {
            if (pair.substringBefore('=') != "mime") continue
            mime = pair.substringAfter('=', "").replace("%2F", "/", ignoreCase = true)
            break
        }
        val codec = mime?.substringAfterLast('/')?.substringBefore(';')?.trim()
            ?.lowercase()?.let { subtype ->
                when (subtype) {
                    "x-flac" -> "flac"
                    "mpeg", "mp3" -> "mp3"

                    "mp4" -> null
                    "aac", "x-aac" -> "aac"
                    "x-wav", "vnd.wave" -> "wav"
                    "x-dsf" -> "dsf"
                    "x-dff" -> "dff"
                    else -> subtype.takeIf { it.isNotEmpty() }
                }
            }
            ?: if (hasQuery) codecFromExtension(withoutFragment) else null
        val kbps = bitrateFromUrl(url)
        if (codec == null && kbps == null) return null
        return StreamFormat(codec = codec, kbps = kbps)
    }

    private fun codecFromExtension(url: String): String? {

        val path = url.substringBefore('?')
        val ext = path.substringAfterLast('.').lowercase(Locale.ROOT)
        return when (ext) {
            "mp3" -> "mp3"
            "flac" -> "flac"
            "webm", "ogg", "opus" -> "opus"
            "wav" -> "wav"
            else -> null
        }
    }

    fun chunkBytesFor(
        configuredChunkBytes: Long,
        profile: BufferProfile,
        remaining: Long,
        clientCap: Long,
    ): Long {
        val configured = configuredChunkBytes.coerceAtLeast(1L)
        val desired = maxOf(configured, profile.chunkBytes)
        return minOf(desired, MAX_SEQUENTIAL_CHUNK_BYTES, remaining, clientCap)
            .coerceAtLeast(1L)
    }

    fun seekAheadBytesFor(profile: BufferProfile, requested: Long): Long {
        val base = requested
            .takeIf { it in 1..DEFAULT_SEEK_AHEAD_BYTES }
            ?: DEFAULT_SEEK_AHEAD_BYTES
        val desired = if (profile.seekAheadBytes > 0) {
            profile.seekAheadBytes
        } else {
            base
        }
        return desired.coerceIn(MIN_ADAPTIVE_SEEK_BYTES, MAX_ADAPTIVE_SEEK_BYTES)
    }

    fun handoverCheckBytes(
        profile: BufferProfile,
        default: Long,
    ): Long {
        val perSecond = profile.bytesPerSecond?.takeIf { it > 0.0 }
            ?: return default
        return ceil(perSecond * TARGET_HANDOVER_CHECK_SECONDS)
            .toLong()
            .coerceIn(MIN_HANDOVER_CHECK_BYTES, default)
    }

    fun bitrateFromUrl(url: String): Int? {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null
        for (pair in query.split('&')) {
            val name = pair.substringBefore('=')
            val value = pair.substringAfter('=', "").toLongOrNull()?.takeIf { it > 0 } ?: continue
            when (name) {

                "bitrate" -> return ((value + 500) / 1000).coerceAtLeast(1).toInt()
                "kbps" -> return value.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            }
        }
        return null
    }

    fun describeUrl(url: String): String {
        val withoutFragment = url.substringBefore('#')

        val base = withoutFragment.substringBefore('?').replace(USERINFO, "$1")
        val names = withoutFragment.substringAfter('?', "")
            .split('&')
            .mapNotNull { pair -> pair.substringBefore('=').takeIf { it.isNotEmpty() } }
        return if (names.isEmpty()) base else "$base?${names.joinToString("&") { "$it=…" }}"
    }

    private val USERINFO = Regex("""^([a-zA-Z][a-zA-Z0-9+.-]*://)[^/@]*@""")

    private fun losslessBytesPerSecond(format: StreamFormat?): Double? {
        if (format == null) return null
        val codec = format.codec?.lowercase()
        val lossless = format.isLossless == true ||
            codec in setOf("wav", "aiff", "dsf", "dff")
        if (!lossless) return null
        val rate = format.sampleRateHz?.takeIf { it > 0 } ?: return null
        val depth = format.bitDepth?.takeIf { it > 0 } ?: when (codec) {
            "dsf", "dff" -> 1
            else -> 16
        }

        return rate.toDouble() * depth * 2.0 / 8.0
    }

    fun nextWindow(current: Int, bytesPerMs: Double, best: Double, max: Int): Int {
        if (bytesPerMs <= 0) return current
        if (best <= 0) return 1
        return when {
            bytesPerMs >= best * 0.75 -> (current + 1).coerceAtMost(max)
            bytesPerMs < best * 0.4 -> 1
            else -> current
        }
    }

    fun maxParallelRanges(
        profile: BufferProfile,
        chunkBytes: Long,
        hardMax: Int,
    ): Int {
        if (hardMax <= 1) return 1
        val bitsPerSecond = profile.bytesPerSecond?.let { it * 8.0 } ?: 0.0

        val byBitrate = if (bitsPerSecond in 1.0..512_000.0) 2 else hardMax
        val byMemory = if (chunkBytes <= 0) hardMax else (MAX_INFLIGHT_BYTES / chunkBytes).toInt()
        return byMemory.coerceIn(1, minOf(hardMax, byBitrate))
    }

    fun swapSafe(remainingMs: Long, minRemainingMs: Long, crossfading: Boolean): Boolean {
        if (crossfading) return false

        if (remainingMs < 0) return true
        return remainingMs >= minRemainingMs
    }

    fun looksLikeAudio(head: ByteArray, codecHint: String? = null): Boolean =
        containerExtension(head, codecHint) != null

    fun containerExtension(head: ByteArray, codecHint: String? = null): String? {
        if (head.size < 4) return null
        fun ascii(from: Int, to: Int): String? {
            if (to > head.size) return null
            return String(head, from, to - from, Charsets.US_ASCII)
        }
        return when {
            ascii(0, 4) == "fLaC" -> "flac"
            ascii(0, 4) == "OggS" -> "ogg"
            ascii(0, 4) == "RIFF" && ascii(8, 12) == "WAVE" -> "wav"

            ascii(0, 4) == "DSD " -> "dsf"
            ascii(0, 4) == "FRM8" -> "dff"
            ascii(0, 3) == "ID3" -> {

                if (codecHint.equals("aac", ignoreCase = true) ||
                    codecHint.equals("adts", ignoreCase = true)
                ) "aac" else "mp3"
            }

            head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() &&
                head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte() -> "webm"

            ascii(4, 8) == "ftyp" -> "m4a"

            head[0] == 0xFF.toByte() && (head[1].toInt() and 0xE0) == 0xE0 -> {
                val second = head[1].toInt() and 0xFF

                if (second and 0x06 == 0) "aac" else "mp3"
            }
            else -> null
        }
    }

    private const val TARGET_CHUNK_SECONDS = 4.0
    private const val TARGET_SEEK_SECONDS = 4.0
    private const val TARGET_HANDOVER_CHECK_SECONDS = 1.0
    private const val MIN_ADAPTIVE_SEEK_BYTES = 128L * 1024
    private const val MAX_ADAPTIVE_SEEK_BYTES = 2L * 1024 * 1024
    private const val DEFAULT_SEEK_AHEAD_BYTES = 2L * 1024 * 1024
    private const val MIN_HANDOVER_CHECK_BYTES = 16L * 1024
    private const val MAX_SEQUENTIAL_CHUNK_BYTES = 4L * 1024 * 1024
    private const val MAX_ADAPTIVE_CHUNK_BYTES = MAX_SEQUENTIAL_CHUNK_BYTES

    private const val MAX_INFLIGHT_BYTES = 8L * 1024 * 1024
}
