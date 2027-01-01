package com.music.etherealv2.playback

import com.music.etherealv2.data.TrackLog
import java.io.IOException

internal interface BufferedPlayback {

    val totalBytes: Long

    val availablePrefix: Long

    val complete: Boolean

    fun availableFrom(position: Long): Long

    fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int

    fun requestRange(position: Long, length: Long)

    fun close()
}

internal interface HandoverChannel<T> {
    fun open(payload: T, position: Long, length: Long): Long
    fun read(buffer: ByteArray, offset: Int, length: Int): Int
    fun close()
}

internal data class HandoverRequest<T>(
    val playbackUri: String,
    val position: Long,
    val length: Long,
    val payload: T,
)

internal class HandoverEngine<T>(
    private val createUpstream: (T) -> HandoverChannel<T>,
    private val acquirePlayback: (String) -> BufferedPlayback?,
    private val onEvent: (message: String, mediaId: String?) -> Unit = { _, _ -> },
    private val onLocalOpen: (T, Long, Long) -> Unit = { _, _, _ -> },
    private val onLocalRead: (T, Int) -> Unit = { _, _ -> },
    private val onLocalClose: (T) -> Unit = {},

    private val checkBytesFor: (String) -> Long = { HANDOVER_CHECK_EVERY_BYTES },

    private val rangeRequestBytesFor: (String, Long) -> Long = { _, requested -> requested },
) {

    var activeChannel: HandoverChannel<T>? = null
        private set

    val readingFromBuffer: Boolean
        get() = readingLocal

    private var local: BufferedPlayback? = null
    private var readingLocal = false
    private var request: HandoverRequest<T>? = null
    private var position = 0L
    private var bytesRead = 0L
    private var nextHandoverAt = 0L
    private var checkEveryBytes = HANDOVER_CHECK_EVERY_BYTES

    fun open(req: HandoverRequest<T>): Long {
        closeActive()
        request = req
        position = req.position
        bytesRead = 0
        nextHandoverAt = 0
        if (req.position < 0) throw IOException("negative position ${req.position}")

        local = runCatching { acquirePlayback(req.playbackUri) }.getOrNull()
        val buffer = local

        if (buffer != null && canServe(buffer, position)) {
            val openLength = localOpenLength(req, buffer, position)
            event(
                "open at $position+${req.length}: local " +
                    "(prefix=${buffer.availablePrefix}, run=${buffer.availableFrom(position)}, " +
                    "total=${buffer.totalBytes}, complete=${buffer.complete})",
            )
            activateLocal(req, position, openLength)
            return openLength
        }

        if (buffer != null) requestMissingRange(buffer, position, req.length, req.playbackUri)

        try {
            val upstream = createUpstream(req.payload)
            activeChannel = upstream
            checkEveryBytes = checkBytesFor(req.playbackUri)
                .coerceAtLeast(1L)
                .coerceAtMost(HANDOVER_CHECK_EVERY_BYTES)
            nextHandoverAt = bytesRead + checkEveryBytes

            if (buffer != null) {
                event(
                    "open at $position+${req.length}: upstream " +
                        "(local prefix=${buffer.availablePrefix}/${buffer.totalBytes}, " +
                        "run=${buffer.availableFrom(position)})",
                )
            }
            return upstream.open(req.payload, req.position, req.length)
        } catch (e: Throwable) {
            event("open at $position+${req.length}: upstream failed (${e.message})")

            if (buffer != null && canServe(buffer, position)) {
                val openLength = localOpenLength(req, buffer, position)
                event("open at $position: falling back to local after the upstream failure")
                activateLocal(req, position, openLength)
                return openLength
            }
            runCatching { activeChannel?.close() }
            activeChannel = null
            closeLocalHandle()
            throw e
        }
    }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val req = request ?: return -1
        if (length <= 0) return 0
        val bound = if (req.length >= 0) req.position + req.length else Long.MAX_VALUE
        var attempts = 0
        while (attempts++ < MAX_READ_TRANSITIONS) {
            val remaining = bound - position
            if (remaining <= 0) return -1
            val want = minOf(length.toLong(), remaining).toInt()
            if (want <= 0) return -1

            if (readingLocal) {
                val bufferView = local ?: return -1
                val read = try {
                    bufferView.readAt(position, buffer, offset, want)
                } catch (e: IOException) {
                    if (canServe(bufferView, position)) throw e
                    -1
                }
                if (read > 0) {
                    position += read
                    bytesRead += read
                    onLocalRead(req.payload, read)
                    return read
                }
                if (read < 0) return -1

                requestMissingRange(bufferView, position, remaining, req.playbackUri)
                if (canServe(bufferView, position)) continue
                event("local gap at $position (prefix=${bufferView.availablePrefix}); opening upstream")
                deactivateLocal(req.payload)
                val upstream = try {
                    openUpstream(req, position)
                } catch (e: Throwable) {
                    if (canServe(bufferView, position)) {
                        activateLocal(req, position, remaining)
                        continue
                    }
                    event("upstream open at $position failed (${e.message}) with no local bytes")
                    throw IOException("no buffered bytes at $position and upstream open failed", e)
                }
                activeChannel = upstream
                checkEveryBytes = checkBytesFor(req.playbackUri)
                    .coerceAtLeast(1L)
                    .coerceAtMost(HANDOVER_CHECK_EVERY_BYTES)
                nextHandoverAt = bytesRead + checkEveryBytes
                continue
            }

            var localNow = local
            if (activeChannel == null) {
                if (localNow == null) {
                    localNow = runCatching { acquirePlayback(req.playbackUri) }
                        .getOrNull()
                        ?.also { local = it }
                }
                if (localNow != null && canServe(localNow, position)) {
                    activateLocal(req, position, bound - position)
                    continue
                }
                if (localNow != null) requestMissingRange(localNow, position, remaining, req.playbackUri)
                activeChannel = try {
                    openUpstream(req, position)
                } catch (e: Throwable) {
                    if (localNow != null && canServe(localNow, position)) {
                        activateLocal(req, position, bound - position)
                        continue
                    }
                    throw e
                }
                checkEveryBytes = checkBytesFor(req.playbackUri)
                    .coerceAtLeast(1L)
                    .coerceAtMost(HANDOVER_CHECK_EVERY_BYTES)
                nextHandoverAt = bytesRead + checkEveryBytes
            }

            if (bytesRead >= nextHandoverAt) {

                if (localNow == null) {
                    localNow = runCatching { acquirePlayback(req.playbackUri) }
                        .getOrNull()
                        ?.also { local = it }
                }
                if (localNow != null && canServe(localNow, position)) {
                    val previous = activeChannel
                    activeChannel = null
                    runCatching { previous?.close() }
                    activateLocal(req, position, bound - position)
                    onEvent(
                        "reading ${req.playbackUri} from local buffer at byte $position",
                        mediaIdFrom(req.playbackUri),
                    )
                    continue
                }
                checkEveryBytes = checkBytesFor(req.playbackUri)
                    .coerceAtLeast(1L)
                    .coerceAtMost(HANDOVER_CHECK_EVERY_BYTES)
                nextHandoverAt = bytesRead + checkEveryBytes
            }

            val upstream = activeChannel ?: continue
            val read = try {
                upstream.read(buffer, offset, want)
            } catch (e: Throwable) {
                if (e is IOException) {
                    if (localNow != null && canServe(localNow, position)) {
                        event("upstream read failed at $position (${e.message}); handing over to local")
                        activeChannel = null
                        runCatching { upstream.close() }
                        activateLocal(req, position, bound - position)
                        continue
                    }
                }
                throw e
            }
            if (read > 0) {
                position += read
                bytesRead += read
                return read
            }

            if (read < 0) {
                if (localNow != null && canTransferToLocal(localNow, position)) {
                    activeChannel = null
                    runCatching { upstream.close() }
                    activateLocal(req, position, bound - position)
                    continue
                }
                return -1
            }
        }
        throw IOException("could not make progress at byte $position")
    }

    fun close() {
        closeActive()
        request = null
        position = 0
        bytesRead = 0
        nextHandoverAt = 0
    }

    private fun openUpstream(req: HandoverRequest<T>, at: Long): HandoverChannel<T> {
        val remaining = if (req.length >= 0) {
            (req.position + req.length - at).coerceAtLeast(0L)
        } else {
            -1L
        }
        val source = createUpstream(req.payload)
        return try {
            source.open(req.payload, at, remaining)
            source
        } catch (e: Throwable) {
            runCatching { source.close() }
            throw e
        }
    }

    private fun canServe(view: BufferedPlayback, at: Long): Boolean {
        if (at < 0) return false
        val total = view.totalBytes

        if (total > 0 && at >= total) return true
        if (view.complete) {
            return total <= 0 || at <= total || view.availableFrom(at) > 0
        }
        return view.availableFrom(at) > 0
    }

    private fun canTransferToLocal(view: BufferedPlayback, at: Long): Boolean {
        if (view.availableFrom(at) > 0) return true
        return view.complete && view.totalBytes > 0 && at < view.totalBytes
    }

    private fun localOpenLength(req: HandoverRequest<T>, view: BufferedPlayback, at: Long): Long {
        val total = view.totalBytes
        if (total > 0 && at >= total) return 0

        if (total > 0) {
            val remaining = (total - at).coerceAtLeast(0)
            return if (req.length >= 0) minOf(req.length, remaining) else remaining
        }
        if (view.complete) {

            return if (req.length >= 0) req.length else -1L
        }

        if (req.length >= 0 && view.availableFrom(at) >= req.length) return req.length
        return -1L
    }

    private fun requestMissingRange(
        view: BufferedPlayback,
        at: Long,
        length: Long,
        playbackUri: String,
    ) {
        if (view.complete) return
        val prefix = view.availablePrefix

        if (at <= prefix) return
        if (view.availableFrom(at) > 0) return
        val requested = rangeRequestBytesFor(playbackUri, if (length > 0) length else 0L)
        TrackLog.d(
            TAG,
            "seek-ahead at byte $at requesting $requested bytes " +
                "(${SmartBufferProtocol.describeUrl(playbackUri)})",
            about = mediaIdFrom(playbackUri),
        )
        view.requestRange(at, requested)
    }

    private fun activateLocal(req: HandoverRequest<T>, at: Long, length: Long) {
        if (readingLocal) return
        readingLocal = true

        val reported = if (req.length >= 0) {
            (req.position + req.length - at).coerceAtLeast(0L)
        } else {
            -1L
        }
        onLocalOpen(req.payload, at, reported)
    }

    private fun deactivateLocal(payload: T) {
        if (!readingLocal) return
        readingLocal = false
        onLocalClose(payload)
    }

    private fun closeLocalHandle() {
        val view = local
        local = null
        if (view != null) runCatching { view.close() }
    }

    private fun closeActive() {
        val req = request
        val wasLocal = readingLocal
        readingLocal = false
        val upstream = activeChannel
        activeChannel = null
        if (upstream != null) runCatching { upstream.close() }
        if (wasLocal && req != null) runCatching { onLocalClose(req.payload) }
        closeLocalHandle()
    }

    private fun mediaIdFrom(playbackUri: String): String? =
        playbackUri.substringAfter("v=", "").substringBefore('&').takeIf { it.isNotEmpty() }

    private fun event(message: String) {
        val uri = request?.playbackUri ?: return
        onEvent(message, mediaIdFrom(uri))
    }

    companion object {
        const val HANDOVER_CHECK_EVERY_BYTES = 256L * 1024
        private const val MAX_READ_TRANSITIONS = 16
        const val TAG = "Ethereal"
    }
}
