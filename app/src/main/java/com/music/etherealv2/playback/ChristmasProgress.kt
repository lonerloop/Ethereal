package com.music.etherealv2.playback

import android.content.Context
import androidx.media3.common.MediaItem
import com.music.etherealv2.data.model.QueueTier

object ChristmasProgress {

    data class Playlist(val browseId: String, val shuffle: Boolean)

    val PLAYLISTS = listOf(
        Playlist("VLPLyORnIW1xT6zGkZuHOleCkyUdTIlSQkS9", shuffle = false),

        Playlist("VLRDCLAK5uy_kOeihDkxwRjMxrIyvzrY3K-iUiWeaxZhY", shuffle = true),
    )

    const val FULL_QUEUE_MAX = 100

    private val ordered = PLAYLISTS.filterNot { it.shuffle }.map { it.browseId }.toSet()

    private const val PREFS = "christmas_progress"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun onTrackBecameCurrent(context: Context, item: MediaItem?) {
        item ?: return
        if (item.queueTier != QueueTier.CONTEXT) return
        val song = item.toSong()
        val playlist = song.playbackSourceId?.takeIf { it in ordered } ?: return
        if (song.videoId.isBlank()) return
        prefs(context).edit().putString(playlist, song.videoId).apply()
    }

    fun lastPlayed(context: Context, browseId: String): String? =
        prefs(context).getString(browseId, null)
}
