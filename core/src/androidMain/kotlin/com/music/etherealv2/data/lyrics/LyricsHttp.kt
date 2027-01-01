package com.music.etherealv2.data.lyrics

import com.music.etherealv2.data.Http
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.util.concurrent.TimeUnit

private const val LYRICS_TIMEOUT_SECONDS = 6L

internal const val LYRICS_AGENT = "Ethereal (https://github.com/ethereal)"

val lyricsJson = Json { ignoreUnknownKeys = true; isLenient = true }

private val client by lazy {

    Http.client.newBuilder()
        .callTimeout(LYRICS_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .connectTimeout(3, TimeUnit.SECONDS)
        .build()
}

internal fun lyricsGet(url: String): String? = runCatching {
    val request = Request.Builder().url(url)
        .header("User-Agent", LYRICS_AGENT)
        .header("Accept", "application/json")
        .build()
    client.newCall(request).execute().use { response ->
        if (response.isSuccessful) response.body?.string() else null
    }
}.getOrNull()
