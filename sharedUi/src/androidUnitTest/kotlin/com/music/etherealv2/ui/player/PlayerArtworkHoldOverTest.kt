package com.music.etherealv2.ui.player

import android.content.Context
import android.content.ContextWrapper
import coil3.PlatformContext
import coil3.memory.MemoryCache
import com.music.etherealv2.data.model.PLAYER_ART_MEMORY_CACHE_KEY_EXTRA
import com.music.etherealv2.data.model.PLAYER_ART_PX
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerArtworkHoldOverTest {
    private val context: PlatformContext = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }
    private val previous = MemoryCache.Key("content://media/external/audio/albumart/1")

    @Test
    fun theNextCoverLoadsOverTheLastOne() {
        val art = PlayerArtwork("content://media/external/audio/albumart/2", context, previous)
        assertEquals(previous, art.request.placeholderMemoryCacheKey)
    }

    @Test
    fun playerArtworkUsesAResolutionSpecificMemoryCacheIdentity() {
        val art = PlayerArtwork("content://media/external/audio/albumart/2", context)
        assertEquals(PLAYER_ART_PX.toString(), art.request.memoryCacheKeyExtras[PLAYER_ART_MEMORY_CACHE_KEY_EXTRA])
        // The AutoMix prepared cover builds on the same request, so the player reads its decode.
        val prepared = playerCoverRequest(context, art.url).build()
        assertEquals(prepared.memoryCacheKeyExtras, art.request.memoryCacheKeyExtras)
    }

    @Test
    fun aCoverSkippedBeforeItLoadedPassesTheLastOneOn() {
        val skipped = PlayerArtwork("content://media/external/audio/albumart/2", context, previous)
        assertEquals(previous, skipped.lastCover)
    }

    @Test
    fun theFirstCoverHasNothingToStandOn() {
        val art = PlayerArtwork("content://media/external/audio/albumart/1", context)
        assertNull(art.request.placeholderMemoryCacheKey)
        assertNull(art.lastCover)
    }
}
