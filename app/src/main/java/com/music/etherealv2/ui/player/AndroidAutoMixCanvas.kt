package com.music.etherealv2.ui.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.exoplayer.ExoPlayer
import com.music.etherealv2.playback.AutoMixVisualFeed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

internal object NowPlayingCanvasDecoders {
    private const val MAX_DECODERS = 2

    private const val DEFERRED_RELEASE_MS = 1_000L
    private val inUse = MutableStateFlow(0)
    private val mainHandler = Handler(Looper.getMainLooper())

    suspend fun awaitCapacity() {
        inUse.first { it < MAX_DECODERS }
    }

    fun open(context: Context): Lease? {
        if (inUse.value >= MAX_DECODERS) return null
        val player = runCatching { newCanvasDecoder(context) }.getOrNull() ?: return null
        inUse.value++
        return Lease(player) { inUse.value-- }
    }

    class Lease(val player: ExoPlayer, private val returnSlot: () -> Unit) {
        var closed = false
            private set

        var released = false
            private set

        fun close(afterRelease: () -> Unit = {}) {
            if (closed) return
            closed = true
            try {
                runCatching { player.stop() }
            } finally {
                returnSlot()
            }
            pendingRelease = afterRelease
            mainHandler.postDelayed(::releaseWhenIdle, DEFERRED_RELEASE_MS)
        }

        private var pendingRelease: () -> Unit = {}

        private fun releaseWhenIdle() {
            if (AutoMixVisualFeed.state.value?.mixActive == true) {
                mainHandler.postDelayed(::releaseWhenIdle, DEFERRED_RELEASE_MS)
                return
            }
            runCatching { player.release() }
            released = true
            pendingRelease()
        }
    }
}
