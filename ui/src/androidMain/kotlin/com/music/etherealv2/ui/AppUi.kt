package com.music.etherealv2.ui

import androidx.compose.runtime.Composable
import com.music.etherealv2.data.canvas.CanvasArtwork
import com.music.etherealv2.data.settings.LibrarySort
import kotlinx.coroutines.flow.StateFlow

interface AppUiHost {

    val swipeToPlayNext: StateFlow<Boolean>

    val pinnedPlaylists: StateFlow<List<String>>

    val librarySort: StateFlow<LibrarySort>

    @Composable
    fun downloadedIds(): Set<String>

    suspend fun releaseMotion(album: String, artist: String): CanvasArtwork? = null

    suspend fun artistMotion(browseId: String, artistName: String): CanvasArtwork? = null
}

object AppUi {
    @Volatile
    private var installed: AppUiHost? = null

    fun install(host: AppUiHost) {
        installed = host
    }

    val host: AppUiHost
        get() = checkNotNull(installed) { "AppUi.install was not called" }
}
