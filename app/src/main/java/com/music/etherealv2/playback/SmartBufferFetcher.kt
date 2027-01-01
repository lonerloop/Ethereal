package com.music.etherealv2.playback

import com.music.etherealv2.data.TrackLog
import com.music.etherealv2.data.innertube.PlayerClient
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.coroutineContext

internal open class SmartBufferFetcher(
    private val callFactory: Call.Factory,
    private val chunkBytes: Long = DEFAULT_CHUNK_BYTES,
    private val holdLimitMs: Long = DEFAULT_HOLD_LIMIT_MS,
) {

    @Volatile
    internal var profile: SmartBufferProtocol.BufferProfile = SmartBufferProtocol.BufferProfile()

    internal data class RangeResult(
        val start: Long,
        val bytes: ByteArray,
        val total: Long,
    )

    open suspend fun fetchRange(
        url: String,
        headers: Map<String, String>,
        start: Long,
        length: Long,
        expectedTotal: Long? = null,
        onRefusal: (Int) -> Unit = {},
    ): RangeResult = withContext(Dispatchers.IO) {
        if (start < 0 || length <= 0) throw IOException("invalid range $start+$length")
        if (length > MAX_RANGE_FETCH_BYTES) {
            throw IOException("range length $length is too large for a seek fetch")
        }
        val out = ByteArray(minOf(length, Int.MAX_VALUE.toLong()).toInt())
        var outFilled = 0
        var position = start
        var knownTotal = expectedTotal?.takeIf { it > 0 }
        val requestedEndExclusive = start + length
        var requests = 0
        while (position < requestedEndExclusive && requests < MAX_RANGE_REQUESTS) {
            requests++
            coroutineContext.ensureActive()
            if (knownTotal != null && position >= knownTotal) break
            val remaining = requestedEndExclusive - position
            val requestedEnd = if (knownTotal != null) {
                minOf(position + remaining - 1, knownTotal - 1)
            } else {
                position + remaining - 1
            }
            callFactory.newCall(request(url, headers, "bytes=$position-$requestedEnd"))
                .execute().use { response ->
                    when {
                        response.code == 416 -> throw IOException("range refused at $position (HTTP 416)")
                        response.code in REFUSAL_CODES -> {
                            onRefusal(response.code)
                            throw IOException("range refused at $position (HTTP ${response.code})")
                        }
                        response.code == 200 ->
                            throw IOException("provider ignored Range at $position; cannot cache slice")
                        response.code !in 200..299 ->
                            throw IOException("HTTP ${response.code} at $position")
                    }
                    val range = SmartBufferProtocol.parseContentRange(response.header("Content-Range"))
                        ?: throw IOException("invalid Content-Range at $position")
                    if (range.start != position) {
                        throw IOException("server sent ${range.start}, wanted $position")
                    }
                    if (range.end > requestedEnd) {
                        throw IOException("server sent through ${range.end}, past requested $requestedEnd")
                    }
                    if (knownTotal == null) knownTotal = range.total
                    if (range.total != knownTotal) {
                        throw IOException("server stated total ${range.total}, expected $knownTotal")
                    }
                    val span = range.end - range.start + 1
                    if (outFilled + span > out.size) {
                        throw IOException("range response exceeded requested length at $position")
                    }
                    val declared = declaredContentLength(response)
                    if (declared != null && declared > span) {
                        throw IOException("response body $declared longer than its range $span at $position")
                    }
                    var filled = 0
                    bodyOf(response).use { body ->
                        while (filled < span.toInt()) {
                            coroutineContext.ensureActive()
                            val read = body.read(out, outFilled + filled, span.toInt() - filled)
                            if (read == -1) break
                            if (read <= 0) continue
                            filled += read
                        }
                    }
                    if (filled != span.toInt()) {
                        throw IOException("incomplete range at $position: $filled of $span bytes")
                    }
                    outFilled += span.toInt()
                    position += span
                }
        }
        val effectiveEnd = if (knownTotal != null) {
            minOf(requestedEndExclusive, knownTotal)
        } else {
            requestedEndExclusive
        }
        if (position < effectiveEnd) {
            throw IOException("incomplete range at $start: stopped at $position of $effectiveEnd")
        }
        if (outFilled <= 0) throw IOException("empty range at $start")
        val bytes = if (outFilled == out.size) out else out.copyOf(outFilled)
        RangeResult(start, bytes, knownTotal ?: (start + bytes.size))
    }

    open suspend fun fetch(
        url: String,
        headers: Map<String, String>,
        destination: File,
        totalHint: Long?,
        onRefusal: (Int) -> Unit = {},
        onProgress: (written: Long, total: Long) -> Unit = { _, _ -> },
        isHolding: () -> Boolean = { false },
    ): Long = withContext(Dispatchers.IO) {
        val hinted = totalHint?.takeIf { it > 0 }
        if (hinted != null) {
            fetchRanged(url, headers, destination, hinted, onRefusal, onProgress, isHolding)
        } else {
            fetchWhole(url, headers, destination, onRefusal, onProgress)
        }
    }

    private suspend fun fetchRanged(
        url: String,
        headers: Map<String, String>,
        destination: File,
        hintedTotal: Long,
        onRefusal: (Int) -> Unit,
        onProgress: (written: Long, total: Long) -> Unit,
        isHolding: () -> Boolean,
    ): Long = coroutineScope {
        val total = hintedTotal
        var position = destination.length()
        if (position > total) {
            truncate(destination)
            position = 0
            onProgress(0, total)
        }

        if (position < total) {
            val length = rangeLength(url, position, total)
            val requestedEnd = position + length - 1
            callFactory.newCall(request(url, headers, "bytes=$position-$requestedEnd"))
                .execute().use { response ->
                    when {
                        response.code == 416 -> {
                            if (destination.length() >= total) return@coroutineScope total
                            throw IOException("range refused at $position (HTTP 416)")
                        }
                        response.code in REFUSAL_CODES -> {
                            onRefusal(response.code)
                            throw IOException("range refused at $position (HTTP ${response.code})")
                        }
                        response.code !in 200..299 -> throw IOException("HTTP ${response.code} at $position")
                        response.code == 200 ->
                            return@coroutineScope acceptWholeBody(
                                destination = destination,
                                response = response,
                                expectedTotal = total,
                                onProgress = onProgress,
                            )
                        else -> {
                            val rawRange = SmartBufferProtocol.parseContentRange(response.header("Content-Range"))
                            if (rawRange != null && rawRange.start != position) {
                                truncate(destination)
                                throw IOException("server sent ${rawRange.start}, wanted $position")
                            }
                            val range = validatedContentRange(
                                header = response.header("Content-Range"),
                                requestedStart = position,
                                requestedEnd = requestedEnd,
                                expectedTotal = total,
                            )
                            val span = range.end - range.start + 1
                            val declared = declaredContentLength(response)
                            if (declared != null && declared > span) {
                                throw IOException("response body $declared longer than its range $span at $position")
                            }
                            val appended = appendRangeBody(
                                destination = destination,
                                position = position,
                                body = bodyOf(response),
                                maxBytes = span,
                                onWritten = { written -> onProgress(written, total) },
                            )
                            if (appended == 0L) throw IOException("empty range at $position")
                            onProgress(destination.length(), total)
                        }
                    }
                }
        }

        var committed = destination.length()
        var scheduled = committed
        val inFlight = ArrayDeque<InFlightChunk>()
        var spare: ByteArray? = null
        var window = 1
        var bestRate = 0.0
        var lastAt = System.nanoTime()
        var emptyPasses = 0
        val plan = profile
        val effectiveChunk = SmartBufferProtocol.chunkBytesFor(
            configuredChunkBytes = chunkBytes,
            profile = plan,
            remaining = total.coerceAtLeast(1L),
            clientCap = PlayerClient.rangeBytesFor(url),
        )
        val maxParallel = SmartBufferProtocol.maxParallelRanges(
            profile = plan,
            chunkBytes = effectiveChunk,
            hardMax = MAX_PARALLEL_RANGES,
        )

        var holdStartedAt = 0L
        val holdLimitNanos = holdLimitMs.coerceAtLeast(0L) * 1_000_000L

        if (committed < total) {

            FileOutputStream(destination, true).use { sink ->
                while (committed < total) {
                    coroutineContext.ensureActive()
                    val holding = isHolding()
                    if (holding) {
                        val now = System.nanoTime()
                        if (holdStartedAt == 0L) holdStartedAt = now
                        if (now - holdStartedAt < holdLimitNanos) {
                            delay(minOf(HOLD_POLL_MS, (holdLimitNanos - (now - holdStartedAt)) / 1_000_000L + 1L))
                            lastAt = System.nanoTime()
                            continue
                        }
                    } else {
                        holdStartedAt = 0L
                    }

                    val allowedWindow = if (holding) 1 else window
                    while (inFlight.size < allowedWindow && scheduled < total) {
                        val start = scheduled
                        val length = rangeLength(url, start, total, plan)
                        if (length > Int.MAX_VALUE) {
                            throw IOException("range length $length cannot be buffered")
                        }
                        val size = length.toInt()
                        val recycled = spare
                        spare = null
                        val buffer = recycled?.takeIf { it.size == size } ?: ByteArray(size)
                        val slot = InFlightChunk(start, size, buffer)
                        inFlight.addLast(slot)
                        slot.result = async {
                            fetchChunk(url, headers, start, length, total, onRefusal, buffer)
                        }
                        scheduled += length
                    }

                    val pending = inFlight.removeFirst()
                    try {
                        pending.result.await()
                    } catch (e: Exception) {

                        inFlight.forEach { runCatching { it.result.cancel() } }
                        throw e
                    }
                    if (pending.start != committed) {
                        throw IOException("${pending.start} arrived where $committed was expected")
                    }
                    if (destination.length() != committed) {
                        throw IOException("file moved from $committed to ${destination.length()} before a commit")
                    }
                    val bytes = pending.buffer
                    sink.write(bytes, 0, pending.size)
                    sink.flush()
                    committed += pending.size.toLong()
                    spare = bytes
                    emptyPasses = if (pending.size == 0) emptyPasses + 1 else 0
                    if (emptyPasses >= MAX_EMPTY_PASSES) throw IOException("stalled at $committed")
                    if (holdStartedAt != 0L) holdStartedAt = 0L

                    val now = System.nanoTime()
                    val rate = pending.size.toDouble() / (((now - lastAt) / 1_000_000L).coerceAtLeast(1))
                    if (rate > bestRate) bestRate = rate
                    window = SmartBufferProtocol.nextWindow(window, rate, bestRate, maxParallel)
                    lastAt = now
                    onProgress(committed, total)
                }
            }
        }
        total
    }

    private class InFlightChunk(
        val start: Long,
        val size: Int,
        val buffer: ByteArray,
    ) {
        lateinit var result: Deferred<Unit>
    }

    private suspend fun fetchChunk(
        url: String,
        headers: Map<String, String>,
        start: Long,
        length: Long,
        total: Long,
        onRefusal: (Int) -> Unit,
        out: ByteArray,
    ) {
        if (length <= 0 || length > Int.MAX_VALUE || out.size != length.toInt()) {
            throw IOException("range length $length cannot be buffered")
        }
        var filled = 0
        while (filled < length) {
            coroutineContext.ensureActive()
            val at = start + filled
            val want = length - filled
            val requestedEnd = at + want - 1
            callFactory.newCall(request(url, headers, "bytes=$at-$requestedEnd"))
                .execute().use { response ->
                    when {
                        response.code == 416 -> throw IOException("range refused at $at (HTTP 416)")
                        response.code in REFUSAL_CODES -> {
                            onRefusal(response.code)
                            throw IOException("range refused at $at (HTTP ${response.code})")
                        }
                        response.code == 200 ->

                            throw IOException("range ignored at $at")
                        response.code !in 200..299 -> throw IOException("HTTP ${response.code} at $at")
                    }
                    val range = validatedContentRange(
                        header = response.header("Content-Range"),
                        requestedStart = at,
                        requestedEnd = requestedEnd,
                        expectedTotal = total,
                    )
                    val span = range.end - range.start + 1
                    val expected = minOf(want, span)
                    val declared = declaredContentLength(response)
                    if (declared != null && declared > expected) {
                        throw IOException("response body $declared longer than its range $expected at $at")
                    }
                    var read = 0
                    bodyOf(response).use { body ->
                        while (read < expected) {
                            coroutineContext.ensureActive()
                            val n = body.read(out, filled + read, (expected - read).toInt())
                            if (n == -1) break
                            if (n <= 0) continue
                            read += n
                        }
                    }

                    if (read == 0) throw IOException("empty range at $at")
                    filled += read
                }
        }
    }

    private suspend fun fetchWhole(
        url: String,
        headers: Map<String, String>,
        destination: File,
        onRefusal: (Int) -> Unit,
        onProgress: (written: Long, total: Long) -> Unit,
    ): Long {
        coroutineContext.ensureActive()
        var position = destination.length()
        var totalWritten = position
        var declaredTotal: Long? = null
        val describedUrl = SmartBufferProtocol.describeUrl(url)

        while (true) {
            coroutineContext.ensureActive()
            callFactory.newCall(request(url, headers, "bytes=$position-")).execute().use { response ->
                val code = response.code
                val contentRange = response.header("Content-Range")
                when {
                    code == 416 -> {

                        val statedBy416 = if (contentRange != null) {
                            SmartBufferProtocol.parseContentRangeTotal(contentRange)
                                ?: throw IOException("invalid Content-Range on 416 at $position")
                        } else {
                            null
                        }
                        if (statedBy416 != null && declaredTotal != null && statedBy416 != declaredTotal) {
                            throw IOException(
                                "416 total $statedBy416 disagrees with declared $declaredTotal at $position",
                            )
                        }
                        val total = declaredTotal ?: statedBy416
                        TrackLog.d(
                            TAG,
                            "segment HTTP 416 at $position ($describedUrl): " +
                                "Content-Range=${contentRange ?: "none"}, total=${total ?: "unknown"}, " +
                                "received=$totalWritten",
                        )
                        if (total != null) {
                            if (position != total || totalWritten != total) {
                                throw IOException(
                                    "incomplete segment at $position: received $totalWritten of $total bytes",
                                )
                            }
                            if (destination.length() != total) {
                                throw IOException(
                                    "incomplete segment file at $position: " +
                                        "${destination.length()} of $total bytes",
                                )
                            }
                            return totalWritten
                        }

                        if (position <= 0 || totalWritten <= 0) {
                            throw IOException("segment is empty")
                        }
                        return totalWritten
                    }
                    code in REFUSAL_CODES -> {
                        onRefusal(code)
                        TrackLog.d(TAG, "segment HTTP $code at $position ($describedUrl)")
                        throw IOException("range refused at $position (HTTP $code)")
                    }
                    code !in 200..299 -> {
                        TrackLog.d(TAG, "segment HTTP $code at $position ($describedUrl)")
                        throw IOException("HTTP $code at $position")
                    }
                    code == 200 -> {

                        if (position > 0) {
                            throw IOException("server ignored Range at $position; cannot resume")
                        }
                        val written = acceptWholeBody(
                            destination = destination,
                            response = response,
                            expectedTotal = declaredTotal,
                            onProgress = onProgress,
                        )
                        TrackLog.d(
                            TAG,
                            "segment HTTP 200 whole body at 0 ($describedUrl): " +
                                "Content-Length=${declaredContentLengthOrNull(response) ?: "none"}, " +
                                "received=$written",
                        )
                        return written
                    }
                    else -> {
                        if (code != 206) {
                            TrackLog.d(TAG, "segment HTTP $code at $position ($describedUrl)")
                            throw IOException("unexpected HTTP $code at $position")
                        }

                        val range = SmartBufferProtocol.parseContentRange(contentRange)
                            ?: throw IOException("206 without valid Content-Range at $position")
                        if (range.start != position) {
                            throw IOException("server sent ${range.start}, wanted $position")
                        }
                        if (declaredTotal == null) {
                            declaredTotal = range.total
                        } else if (range.total != declaredTotal) {
                            throw IOException("server stated total ${range.total}, expected $declaredTotal at $position")
                        }
                        val span = range.end - range.start + 1
                        val declared = declaredContentLength(response)
                        if (declared != null && declared != span) {
                            throw IOException("response body $declared does not match its range $span at $position")
                        }
                        TrackLog.d(
                            TAG,
                            "segment HTTP 206 bytes=${range.start}-${range.end}/${range.total} at $position " +
                                "($describedUrl): Content-Range=${contentRange ?: "none"}, " +
                                "Content-Length=${declared ?: "none"}, expected=$span",
                        )
                        val total = range.total
                        val appended = appendRangeBody(
                            destination = destination,
                            position = position,
                            body = bodyOf(response),
                            maxBytes = span,
                            onWritten = { written -> onProgress(written, total) },
                        )
                        if (appended != span) {
                            throw IOException(
                                "incomplete 206 at $position: received $appended of $span bytes",
                            )
                        }
                        position += appended
                        totalWritten += appended
                        if (totalWritten > range.total) {
                            throw IOException("segment exceeded declared total $totalWritten of ${range.total}")
                        }
                        onProgress(totalWritten, range.total)
                    }
                }
            }

            val stated = declaredTotal
            if (stated != null && position == stated && totalWritten == stated &&
                destination.length() == stated
            ) {
                return totalWritten
            }
        }
    }

    private fun declaredContentLengthOrNull(response: Response): Long? =
        response.header("Content-Length")?.trim()?.toLongOrNull()?.takeIf { it >= 0 }

    private suspend fun acceptWholeBody(
        destination: File,
        response: Response,
        expectedTotal: Long?,
        onProgress: (written: Long, total: Long) -> Unit,
    ): Long {
        val declared = declaredContentLength(response)
        val hinted = expectedTotal?.takeIf { it > 0 }
        if (declared != null && declared > 0 && hinted != null && declared != hinted) {
            throw IOException("response declares $declared bytes, expected $hinted")
        }
        val framed = response.protocol == Protocol.HTTP_2 ||
            response.header("Transfer-Encoding")?.split(',')
                ?.any { it.trim().equals("chunked", ignoreCase = true) } == true
        val expected = declared?.takeIf { it > 0 } ?: hinted
        if (expected == null && !framed) {
            throw IOException("response states no length and is not framed as complete")
        }
        var written = 0L
        bodyOf(response).use { body ->
            FileOutputStream(destination, false).use { sink ->

                onProgress(0L, expected ?: hinted ?: 0L)
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = body.read(buffer)
                    if (read == -1) break
                    if (read <= 0) continue
                    if (expected != null && written + read > expected) {
                        throw IOException("response sent more than its declared $expected bytes")
                    }
                    sink.write(buffer, 0, read)
                    written += read
                    onProgress(written, expected ?: 0L)
                }
                sink.flush()
            }
        }
        if (written <= 0) throw IOException("empty response")
        if (expected != null && written != expected) {
            throw IOException("incomplete response: $written of $expected bytes")
        }
        return written
    }

    private fun validatedContentRange(
        header: String?,
        requestedStart: Long,
        requestedEnd: Long,
        expectedTotal: Long,
    ): SmartBufferProtocol.ContentRange {
        val range = SmartBufferProtocol.parseContentRange(header)
            ?: throw IOException("invalid Content-Range at $requestedStart")
        if (range.start != requestedStart) {
            throw IOException("server sent ${range.start}, wanted $requestedStart")
        }
        if (range.end > requestedEnd) {
            throw IOException("server sent through ${range.end}, past requested $requestedEnd")
        }
        if (range.total != expectedTotal) {
            throw IOException("server stated total ${range.total}, expected $expectedTotal")
        }
        return range
    }

    private fun declaredContentLength(response: Response): Long? {
        val header = response.header("Content-Length") ?: return null
        return header.trim().toLongOrNull()?.takeIf { it >= 0 }
            ?: throw IOException("invalid Content-Length: $header")
    }

    private suspend fun appendRangeBody(
        destination: File,
        position: Long,
        body: InputStream,
        maxBytes: Long,
        onWritten: (Long) -> Unit = {},
    ): Long {
        if (destination.length() != position) {
            throw IOException("file moved from $position to ${destination.length()} during a response")
        }
        var appended = 0L
        var reported = 0L
        body.use { stream ->
            FileOutputStream(destination, true).use { sink ->
                onWritten(position)
                val buffer = ByteArray(BUFFER_BYTES)
                while (appended < maxBytes) {
                    coroutineContext.ensureActive()
                    val want = minOf(buffer.size.toLong(), maxBytes - appended).toInt()
                    val read = stream.read(buffer, 0, want)
                    if (read == -1) break
                    if (read <= 0) continue
                    sink.write(buffer, 0, read)
                    appended += read
                    if (appended - reported >= PROGRESS_STEP_BYTES) {
                        reported = appended
                        onWritten(position + appended)
                    }
                }
                sink.flush()
            }
        }
        return appended
    }

    private fun truncate(destination: File) {
        FileOutputStream(destination, false).close()
    }

    private fun rangeLength(
        url: String,
        position: Long,
        total: Long,
        plan: SmartBufferProtocol.BufferProfile = profile,
    ): Long =
        SmartBufferProtocol.chunkBytesFor(
            configuredChunkBytes = chunkBytes,
            profile = plan,
            remaining = (total - position).coerceAtLeast(1L),
            clientCap = PlayerClient.rangeBytesFor(url),
        ).coerceAtLeast(1)

    private fun bodyOf(response: Response): InputStream =
        (response.body ?: throw IOException("no response body")).byteStream()

    private fun request(url: String, headers: Map<String, String>, range: String?): Request =
        Request.Builder()
            .url(url)

            .apply { headers.forEach { (name, value) -> header(name, value) } }

            .header("Accept-Encoding", "identity")
            .apply { range?.let { header("Range", it) } }
            .build()

    private companion object {
        const val TAG = "Ethereal"
        const val BUFFER_BYTES = 64 * 1024
        const val PROGRESS_STEP_BYTES = 256L * 1024
        const val DEFAULT_CHUNK_BYTES = 2L * 1024 * 1024
        const val MAX_EMPTY_PASSES = 3
        const val HOLD_POLL_MS = 250L
        const val DEFAULT_HOLD_LIMIT_MS = 8_000L

        const val MAX_PARALLEL_RANGES = 4
        private const val MAX_RANGE_FETCH_BYTES = 2L * 1024 * 1024
        private const val MAX_RANGE_REQUESTS = 64
        val REFUSAL_CODES = setOf(403, 404, 410)
    }
}
