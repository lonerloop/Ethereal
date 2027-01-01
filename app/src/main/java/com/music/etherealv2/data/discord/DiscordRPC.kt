package com.music.etherealv2.data.discord

import android.content.Context
import com.music.etherealv2.R
import com.music.etherealv2.data.model.Song
import com.music.etherealv2.data.model.artworkAt
import com.music.etherealv2.data.model.youTubeThumbnailFallback
import com.my.kizzy.rpc.KizzyRPC
import com.my.kizzy.rpc.RpcImage
import java.util.Locale

class DiscordRPC(
    val context: Context,
    token: String,
) : KizzyRPC(
    token = token,
    os = SuperProperties.OS,
    browser = SuperProperties.BROWSER,
    device = "",
    userAgent = SuperProperties.userAgent,
    superPropertiesBase64 = SuperProperties.superPropertiesBase64,
) {

    suspend fun updateSong(
        song: Song,
        currentPlaybackTimeMillis: Long,
        durationMillis: Long,
        playbackSpeed: Float = 1.0f,
        useDetails: Boolean = false,
        status: String = "online",
        button1Text: String = "",
        button1Visible: Boolean = true,
        button2Text: String = "",
        button2Visible: Boolean = true,
        activityType: String = "listening",
        audioQuality: String? = null,
        artistLogoMain: Boolean = false,
        artistImageUrl: String? = null,
    ) = runCatching {
        val currentTime = System.currentTimeMillis()

        val safePositionMs = if (durationMillis > 0L) {
            currentPlaybackTimeMillis.coerceIn(0L, durationMillis)
        } else {
            currentPlaybackTimeMillis.coerceAtLeast(0L)
        }
        val adjustedPlaybackTime = (safePositionMs / playbackSpeed).toLong()
        val calculatedStartTime = currentTime - adjustedPlaybackTime

        val songTitleWithRate = if (playbackSpeed != 1.0f) {
            "${song.title} [${String.format(Locale.ROOT, "%.2fx", playbackSpeed)}]"
        } else {
            song.title
        }

        val remainingDuration = (durationMillis - safePositionMs).coerceAtLeast(0L)
        val adjustedRemainingDuration = (remainingDuration / playbackSpeed).toLong()

        val buttonsList = mutableListOf<Pair<String, String>>()
        if (button1Visible) {
            val resolvedText = buttonLabel(button1Text, DEFAULT_BUTTON_1, song)
            buttonsList.add(resolvedText to watchUrl(song))
        }
        if (button2Visible) {
            val resolvedText = buttonLabel(button2Text, DEFAULT_BUTTON_2, song)
            buttonsList.add(resolvedText to PROJECT_URL)
        }

        val type = when (activityType) {
            "playing" -> Type.PLAYING
            "watching" -> Type.WATCHING
            "competing" -> Type.COMPETING
            else -> Type.LISTENING
        }

        val name = appName()

        val songArtUrl = song.artworkAt(ART_PX)
            ?.let { youTubeThumbnailFallback(it) ?: it }
            ?.takeIf { it.startsWith("http") }
        val artistArtUrl = artistImageUrl?.takeIf { it.startsWith("http") }

        val mainImageUrl = if (artistLogoMain && artistArtUrl != null) artistArtUrl else songArtUrl
        val smallImageUrl = if (artistLogoMain) songArtUrl else null
        val largeBadgeText = audioQuality
        val smallBadgeText = if (artistLogoMain) {
            song.albumName?.takeIf { it.isNotBlank() && it != song.title }
        } else {
            null
        }

        setActivity(
            name = name,
            details = songTitleWithRate,
            state = song.artist,
            detailsUrl = watchUrl(song),

            largeImage = mainImageUrl?.let(RpcImage::ExternalImage),
            smallImage = smallImageUrl?.let(RpcImage::ExternalImage),

            largeText = largeBadgeText,
            smallText = smallBadgeText,
            buttons = if (buttonsList.isNotEmpty()) buttonsList else null,
            type = type,
            statusDisplayType = if (useDetails) StatusDisplayType.DETAILS else StatusDisplayType.STATE,
            since = currentTime,
            startTime = calculatedStartTime,
            endTime = if (durationMillis > 0L) currentTime + adjustedRemainingDuration else null,
            applicationId = DiscordApplication.ID,
            status = status,
        )
    }

    private fun appName(): String =
        context.getString(R.string.app_name).removeSuffix(" Dev")

    companion object {
        const val PROJECT_URL = "https://discord.com/users/1172174931564445708"

        const val DEFAULT_BUTTON_1 = "Listen On Ethereal"
        const val DEFAULT_BUTTON_2 = "Check the Developer"

        private const val ART_PX = 480

        fun watchUrl(song: Song): String =
            com.music.etherealv2.playback.MusicLink.trackUrl(song.videoId)

        fun resolveVariables(text: String, song: Song): String {
            return text
                .replace("{song_name}", song.title)
                .replace("{artist_name}", song.artist)
                .replace("{album_name}", song.albumName ?: "")
        }

        const val BUTTON_LABEL_MAX = 32

        fun buttonLabel(text: String, fallback: String, song: Song): String {
            val label = resolveVariables(text.ifEmpty { fallback }, song).trim()
            if (label.isEmpty()) return fallback
            if (label.codePointCount(0, label.length) <= BUTTON_LABEL_MAX) return label

            val end = label.offsetByCodePoints(0, BUTTON_LABEL_MAX - 1)
            return label.substring(0, end).trimEnd() + "…"
        }
    }
}
