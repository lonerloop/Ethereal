package com.music.etherealv2.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.etherealv2.data.AppleCatalogue
import com.music.etherealv2.data.YtMusicRepository
import com.music.etherealv2.data.canvas.AppleArtistArtRepository
import com.music.etherealv2.data.canvas.CanvasArtwork
import com.music.etherealv2.data.canvas.CanvasRepository
import com.music.etherealv2.data.settings.AppSettings
import com.music.etherealv2.download.Downloads

object AndroidAppUiHost : AppUiHost {
    override val swipeToPlayNext = AppSettings.swipeToPlayNext
    override val pinnedPlaylists = AppSettings.pinnedPlaylists
    override val librarySort = AppSettings.librarySort

    @Composable
    override fun downloadedIds(): Set<String> {
        val saved by Downloads.saved.collectAsStateWithLifecycle()
        return saved.keys
    }

    override suspend fun releaseMotion(album: String, artist: String): CanvasArtwork? {
        if (!AppSettings.animatedCanvas.value || album.isBlank() || artist.isBlank()) return null
        return CanvasRepository.canvasForAlbum(album, artist)
    }

    override suspend fun artistMotion(browseId: String, artistName: String): CanvasArtwork? {
        if (!AppSettings.animatedCanvas.value || AppSettings.disableArtistVideo.value) return null
        val art = AppleArtistArtRepository.artFor(browseId, artistName) {
            YtMusicRepository.artistLanding(browseId).getOrNull()?.let(AppleCatalogue::titlesOf).orEmpty()
        }
        return art?.videoUrl?.takeUnless { AppSettings.disableArtistVideo.value }?.let { CanvasArtwork(url = it) }
    }
}
