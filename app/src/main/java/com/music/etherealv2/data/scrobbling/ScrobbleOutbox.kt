package com.music.etherealv2.data.scrobbling

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.min
import kotlin.math.pow

enum class ScrobbleProvider {
    LASTFM,
    LISTENBRAINZ,
}

@Serializable
data class PendingScrobble(
    val provider: ScrobbleProvider,
    val account: String,
    val artist: String,
    val track: String,
    val album: String? = null,
    val durationSeconds: Int? = null,

    val timestampSeconds: Long = 0L,

    val listenedAtSeconds: Long = 0L,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val attempts: Int = 0,
    val nextAttemptAtMs: Long = 0L,
    val lastError: String? = null,
) {

    val key: String
        get() = listOf(provider.name, account, artist, track, timestampSeconds.toString())
            .joinToString("\u0000")
}

sealed interface ScrobbleDelivery {

    data object Sent : ScrobbleDelivery

    data class Transient(
        val reason: String,
        val retryAfterMs: Long? = null,
    ) : ScrobbleDelivery

    data class Permanent(val reason: String) : ScrobbleDelivery
}

interface ScrobbleStore {
    fun read(): String?

    fun write(text: String)
}

data class DrainResult(
    val sent: Int,
    val dropped: Int,
    val retrying: Int,
    val remaining: Int,
)

class ScrobbleOutbox(
    private val store: ScrobbleStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val capacity: Int = DEFAULT_CAPACITY,
    private val baseBackoffMs: Long = DEFAULT_BASE_BACKOFF_MS,
    private val maxBackoffMs: Long = DEFAULT_MAX_BACKOFF_MS,
    private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    private val jitter: (Long) -> Long = { window ->
        if (window <= 0L) 0L else (Math.random() * window).toLong()
    },
) {
    private val lock = Any()

    private var loaded = false

    private var events = mutableListOf<PendingScrobble>()

    fun enqueue(event: PendingScrobble): Boolean =
        synchronized(lock) {
            loadLocked()
            if (events.any { it.key == event.key }) return false
            events += event.copy(attempts = 0, nextAttemptAtMs = 0L, lastError = null)
            trimLocked()
            persistLocked()
            true
        }

    fun pendingCount(account: String? = null): Int =
        synchronized(lock) {
            loadLocked()
            if (account == null) events.size else events.count { it.account == account }
        }

    fun snapshot(): List<PendingScrobble> =
        synchronized(lock) {
            loadLocked()
            events.toList()
        }

    fun clearAccount(account: String): Int {
        if (account.isBlank()) return 0
        return removeWhere { it.account == account }
    }

    fun clearProvider(provider: ScrobbleProvider): Int = removeWhere { it.provider == provider }

    fun retainAccounts(accounts: Set<String>): Int = removeWhere { it.account !in accounts }

    suspend fun drain(
        currentAccounts: Set<String>,
        send: suspend (PendingScrobble) -> ScrobbleDelivery,
    ): DrainResult {
        val due =
            synchronized(lock) {
                loadLocked()
                val now = clock()
                events.filter { it.account in currentAccounts && it.nextAttemptAtMs <= now }
            }

        var sent = 0
        var dropped = 0
        var retrying = 0

        for (event in due) {
            val outcome =
                try {
                    send(event)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (failure: Throwable) {
                    ScrobbleDelivery.Transient(failure.message ?: failure::class.java.simpleName)
                }

            synchronized(lock) {
                val index = events.indexOfFirst { it.key == event.key }
                if (index < 0) return@synchronized
                when (outcome) {
                    ScrobbleDelivery.Sent -> {
                        events.removeAt(index)
                        sent++
                    }

                    is ScrobbleDelivery.Permanent -> {
                        events.removeAt(index)
                        dropped++
                    }

                    is ScrobbleDelivery.Transient -> {
                        val attempts = events[index].attempts + 1
                        if (attempts >= maxAttempts) {

                            events.removeAt(index)
                            dropped++
                        } else {
                            events[index] =
                                events[index].copy(
                                    attempts = attempts,
                                    lastError = outcome.reason,
                                    nextAttemptAtMs =
                                        clock() + backoffMs(attempts, outcome.retryAfterMs),
                                )
                            retrying++
                        }
                    }
                }
            }
        }

        if (due.isNotEmpty()) {
            synchronized(lock) { persistLocked() }
        }

        return DrainResult(
            sent = sent,
            dropped = dropped,
            retrying = retrying,
            remaining = pendingCount(),
        )
    }

    internal fun backoffMs(
        attempt: Int,
        retryAfterMs: Long? = null,
    ): Long {
        if (retryAfterMs != null && retryAfterMs > 0L) return min(retryAfterMs, maxBackoffMs)
        val factor = 2.0.pow((attempt - 1).coerceAtLeast(0))
        val window = min(maxBackoffMs, (baseBackoffMs * factor).toLong())
        val spread = min(window / 5, MAX_JITTER_MS)
        return (window + jitter(spread)).coerceAtLeast(0L)
    }

    private fun removeWhere(predicate: (PendingScrobble) -> Boolean): Int =
        synchronized(lock) {
            loadLocked()
            val before = events.size
            events.removeAll(predicate)
            val removed = before - events.size
            if (removed > 0) persistLocked()
            removed
        }

    private fun trimLocked() {
        val limit = capacity.coerceAtLeast(1)
        if (events.size <= limit) return
        events = events.takeLast(limit).toMutableList()
    }

    private fun persistLocked() {
        val payload =
            buildJsonObject {
                put("version", FORMAT_VERSION)
                putJsonArray("events") {
                    events.forEach { add(json.encodeToJsonElement(PendingScrobble.serializer(), it)) }
                }
            }
        runCatching { store.write(payload.toString()) }
    }

    private fun loadLocked() {
        if (loaded) return
        loaded = true
        val raw = runCatching { store.read() }.getOrNull() ?: return
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return
        val array =
            root["events"]?.let { element -> runCatching { element.jsonArray }.getOrNull() } ?: return
        val recovered =
            array.mapNotNull { element ->
                runCatching {
                    json.decodeFromJsonElement(PendingScrobble.serializer(), element)
                }.getOrNull()
            }

        val unique = LinkedHashMap<String, PendingScrobble>()
        recovered.forEach { unique[it.key] = it }
        events = unique.values.toMutableList()
        trimLocked()
    }

    companion object {
        private const val FORMAT_VERSION = 1
        private const val DEFAULT_CAPACITY = 500
        private const val DEFAULT_BASE_BACKOFF_MS = 30_000L
        private const val DEFAULT_MAX_BACKOFF_MS = 6 * 60 * 60 * 1000L
        private const val DEFAULT_MAX_ATTEMPTS = 8
        private const val MAX_JITTER_MS = 60_000L
        private const val FINGERPRINT_BYTES = 8

        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }

        fun fingerprint(secret: String): String {
            if (secret.isEmpty()) return ""
            val digest = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray(Charsets.UTF_8))
            return digest.take(FINGERPRINT_BYTES).joinToString("") {
                String.format(Locale.ROOT, "%02x", it)
            }
        }
    }
}
