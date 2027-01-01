package com.music.etherealv2.download

import com.music.etherealv2.data.model.Song
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
internal data class PendingDownload(
    val videoId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String? = null,
    val durationText: String? = null,
    val albumName: String? = null,
    val radioName: String? = null,
    val isVideo: Boolean = false,
    val sourceQuality: String? = null,
    val sourceHiRes: Boolean = false,
    val from: String? = null,
    val enqueuedAt: Long = 0L,

    val isExplicit: Boolean? = null,
) {
    fun toSong(): Song = Song(
        videoId = videoId,
        title = title,
        artist = artist,
        thumbnailUrl = thumbnailUrl,
        durationText = durationText,
        albumName = albumName,
        radioName = radioName,
        isVideo = isVideo,
        sourceQuality = sourceQuality,
        sourceHiRes = sourceHiRes,
        isExplicit = isExplicit,
    )

    companion object {
        fun from(song: Song, from: String?, enqueuedAt: Long = System.currentTimeMillis()) = PendingDownload(
            videoId = song.videoId,
            title = song.title,
            artist = song.artist,
            thumbnailUrl = song.thumbnailUrl,
            durationText = song.durationText,
            albumName = song.albumName,
            radioName = song.radioName,
            isVideo = song.isVideo,
            sourceQuality = song.sourceQuality,
            sourceHiRes = song.sourceHiRes,
            from = from,
            enqueuedAt = enqueuedAt,
            isExplicit = song.isExplicit,
        )
    }
}

internal object DownloadJobCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val list = ListSerializer(PendingDownload.serializer())

    fun encode(jobs: Collection<PendingDownload>): String =
        json.encodeToString(list, jobs.toList())

    fun decode(raw: String?): List<PendingDownload> =
        runCatching { json.decodeFromString(list, raw ?: return emptyList()) }
            .getOrDefault(emptyList())
}

internal fun recoverableDownloads(
    ids: Collection<String>,
    jobs: Map<String, PendingDownload>,
): List<PendingDownload> = jobs.values.filter { it.videoId in ids }
