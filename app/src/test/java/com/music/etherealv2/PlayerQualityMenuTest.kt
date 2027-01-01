package com.music.etherealv2

import com.music.etherealv2.data.sources.SourceStream
import com.music.etherealv2.playback.AudioCache
import com.music.etherealv2.playback.QualityUpgrade
import com.music.etherealv2.playback.StreamChoice
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerQualityMenuTest {

    private val videoId = "i1o1p_DD6TU"

    @After
    fun tearDown() {
        StreamChoice.forget(videoId)
    }

    @Test
    fun `a track back on YouTube's own stream is offered an upgrade`() {
        StreamChoice.remember(videoId, SourceStream("https://yt/opus"), substituted = false)

        // The revert put the pre-upgrade URI back, so there is no marker on it.
        assertTrue(QualityUpgrade.isKnownToBePlayingYouTubesOwn(videoId, rendition = null))
    }

    /** A track actually playing a substitute is the one the revert row is for. */
    @Test
    fun `a track playing a substituted copy is not offered an upgrade`() {
        StreamChoice.remember(videoId, SourceStream("https://tidal/flac"), substituted = true)

        assertFalse(QualityUpgrade.isKnownToBePlayingYouTubesOwn(videoId, rendition = null))
    }

    /**
     * The half that needs the marker. [StreamChoice] records what the *first*
     * resolve settled on and is not cleared when an upgrade swaps a better copy
     * in, so on a successfully upgraded track it still names YouTube — and that
     * track is exactly the one that should keep the revert row.
     */
    @Test
    fun `an upgraded track keeps its revert row despite the stale YouTube choice`() {
        StreamChoice.remember(videoId, SourceStream("https://yt/opus"), substituted = false)

        assertFalse(QualityUpgrade.isKnownToBePlayingYouTubesOwn(videoId, rendition = "hifi"))
    }

    /**
     * Nothing resolved it in this process and its cache entry carries no
     * origin, so what is in it is genuinely unknown. The revert stays on offer,
     * because it is the escape hatch for a substitution nothing announced.
     */
    @Test
    fun `an unresolved cached track of unknown origin keeps its revert row`() {
        assertFalse(QualityUpgrade.isKnownToBePlayingYouTubesOwn(videoId, rendition = null))
    }

    /**
     * The reported case after a restart: YouTube's Opus replayed straight off
     * disk, so nothing resolved it and [StreamChoice] is empty. The entry's
     * own tag says whose bytes those are, and the menu offers the upgrade.
     */
    @Test
    fun `a track replayed from YouTube's cached copy is offered an upgrade`() {
        assertTrue(
            QualityUpgrade.isKnownToBePlayingYouTubesOwn(
                videoId,
                rendition = null,
                cachedOrigin = AudioCache.Origin.YOUTUBE,
            ),
        )
    }

    @Test
    fun `a track replayed from a substitute's cached copy keeps its revert row`() {
        listOf(AudioCache.Origin.JIOSAAVN, AudioCache.Origin.OTHER).forEach { origin ->
            assertFalse(
                QualityUpgrade.isKnownToBePlayingYouTubesOwn(videoId, rendition = null, cachedOrigin = origin),
            )
        }
    }

    /** What this process resolved outranks the tag a previous one left. */
    @Test
    fun `a substitute resolved this session outranks a YouTube cache tag`() {
        StreamChoice.remember(videoId, SourceStream("https://tidal/flac"), substituted = true)

        assertFalse(
            QualityUpgrade.isKnownToBePlayingYouTubesOwn(
                videoId,
                rendition = null,
                cachedOrigin = AudioCache.Origin.YOUTUBE,
            ),
        )
    }
}
