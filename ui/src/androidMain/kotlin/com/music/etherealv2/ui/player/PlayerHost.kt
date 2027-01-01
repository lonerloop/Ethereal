package com.music.etherealv2.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import com.music.etherealv2.data.canvas.CanvasArtwork
import com.music.etherealv2.data.listentogether.PartyMember
import com.music.etherealv2.data.lyrics.LyricLine
import com.music.etherealv2.data.lyrics.LyricsSource
import com.music.etherealv2.data.model.Song
import com.music.etherealv2.data.settings.AudioQuality
import com.music.etherealv2.data.settings.LastPlayerScreen
import com.music.etherealv2.data.settings.NowPlayingLayout
import com.music.etherealv2.data.settings.PlayerTheme
import com.music.etherealv2.data.settings.VinylAppearance
import com.music.etherealv2.data.settings.TopPicksCarouselStyle
import com.music.etherealv2.data.settings.SmartAnalysis
import com.music.etherealv2.data.settings.MixBlend
import com.music.etherealv2.data.settings.MixTransitionView
import com.music.etherealv2.data.settings.TransitionWindow
import com.music.etherealv2.playback.AutoMixVisualState
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

interface PlayerHost {
    val settings: PlayerSettingsSource

    val autoMixVisualState: StateFlow<AutoMixVisualState?>? get() = null

    fun onAutoMixScrubIntent() = Unit

    @Composable
    fun autoMixIncomingReveal(
        eased: () -> Float,
        reducedMotion: () -> Boolean,
        generation: Long,
        blur: Boolean,
    ): Modifier = Modifier.graphicsLayer { alpha = eased() }

    val supportsAutoMixCanvas: Boolean get() = false

    fun cachedCanvas(song: Song): CanvasArtwork?

    suspend fun canvasFor(song: Song): CanvasArtwork?

    suspend fun bestPartMs(song: Song): Long? = null

    @Composable
    fun CanvasVideo(spec: CanvasVideoSpec, modifier: Modifier)

    val musicVideoSupported: Boolean get() = false

    @Composable
    fun MusicVideo(videoId: String, fit: Boolean, onRenderedChanged: (Boolean) -> Unit, modifier: Modifier) = Unit

    fun showsMusicVideoPicture(videoId: String): Boolean = true

    fun readVisualizerSpectrum(out: FloatArray): Boolean = false

    fun setVisualizerActive(active: Boolean) = Unit

    val musicVideoAspect: StateFlow<Float> get() = DefaultVideoAspect

    val musicVideoQuality: StateFlow<MusicVideoQualityUi> get() = NoVideoQuality

    fun setMusicVideoQuality(height: Int?) = Unit

    @Composable
    fun rememberRemoteArtworkUrl(song: Song?): String?

    val volume: SystemVolume

    @Composable
    fun rememberAudioOutputs(): List<AudioOutputDevice>

    @Composable
    fun rememberOutputPicker(onOpen: () -> Unit): () -> Unit

    fun selectAudioOutput(id: Int?)

    val outputFormat: StateFlow<OutputFormatUi>

    val party: StateFlow<PartyUi>

    suspend fun translateLyrics(
        trackId: String,
        lines: List<LyricLine>,
        targetLanguageTag: String,
    ): LyricsTranslationResult

    suspend fun romanizeLyrics(
        trackId: String,
        lines: List<LyricLine>,
        targetLanguageTag: String,
    ): LyricsRomanizationResult

    fun showMessage(message: String)

    @Composable
    fun AudioPipelineDialog(hazeState: HazeState, isPlaying: Boolean, onDismiss: () -> Unit)

    val castState: StateFlow<CastUi> get() = NoCast

    @Composable
    fun CastDialog(hazeState: HazeState, onDismiss: () -> Unit) = Unit

    @Composable
    fun rememberPlayerFrost(): PlayerFrost? = null

    val lyricsShareAvailable: Boolean get() = false

    @Composable
    fun LyricsShareSheet(hazeState: HazeState, request: LyricsShareRequest, onDismiss: () -> Unit) = Unit
}

private val NoCast = MutableStateFlow(CastUi())

private val DefaultVideoAspect = MutableStateFlow(16f / 9f)

private val NoVideoQuality = MutableStateFlow(MusicVideoQualityUi())

data class MusicVideoQualityUi(

    val heights: List<Int> = emptyList(),

    val held: Int? = null,

    val activeHeight: Int? = null,
)

internal fun videoQualityLabel(height: Int): String = when {
    height >= 4320 -> "8K"
    height >= 2160 -> "4K"
    height >= 1440 -> "2K"
    height >= 1080 -> "FullHD"
    height >= 720 -> "HD"
    else -> "${height}p"
}

internal fun showsMusicVideo(song: Song): Boolean =
    song.isVideo && PlayerPlatform.host.musicVideoSupported &&
        PlayerPlatform.host.showsMusicVideoPicture(song.videoId)

@Composable
internal fun MusicVideoSurface(
    videoId: String,
    modifier: Modifier = Modifier,
    fit: Boolean = true,
    onRenderedChanged: (Boolean) -> Unit = {},
) = PlayerPlatform.host.MusicVideo(videoId, fit, onRenderedChanged, modifier)

data class CastUi(

    val supported: Boolean = false,

    val connectedName: String? = null,
    val connecting: Boolean = false,
)

object PlayerPlatform {
    @Volatile
    private var installed: PlayerHost? = null

    val host: PlayerHost
        get() = installed ?: error("PlayerPlatform.install() was never called")

    fun install(host: PlayerHost) {
        installed = host
    }
}

interface PlayerSettingsSource {
    val animatedCanvas: StateFlow<Boolean>
    val disableArtistVideo: StateFlow<Boolean>
    val audioQualityCellular: StateFlow<AudioQuality>
    val audioQualityWifi: StateFlow<AudioQuality>
    val canvasOverCellular: StateFlow<Boolean>
    val fullBleedArtwork: StateFlow<Boolean>
    val showTotalDuration: StateFlow<Boolean>
    val hideSongStatus: StateFlow<Boolean>

    val hideLyricsPreview: StateFlow<Boolean>
    val showQueueHistory: StateFlow<Boolean>
    val hideVolumeBar: StateFlow<Boolean>
    fun hideVolumeBarFor(layout: NowPlayingLayout): StateFlow<Boolean> = hideVolumeBar
    val vinylAppearance: StateFlow<VinylAppearance> get() = DefaultVinylAppearance
    val posterVisualizer: StateFlow<Boolean> get() = DefaultPosterVisualizer
    val posterInteractiveLyrics: StateFlow<Boolean> get() = DefaultTrue
    val posterAnimatedArtwork: StateFlow<Boolean> get() = DefaultTrue
    val vinylLandscapeFullDisc: StateFlow<Boolean> get() = DefaultVinylLandscapeFullDisc

    val hidePlayerHandle: StateFlow<Boolean>

    val hideStatusBar: StateFlow<Boolean>
    val lastPlayerScreen: StateFlow<LastPlayerScreen>
    val playerTheme: StateFlow<PlayerTheme>
    fun playerThemeFor(layout: NowPlayingLayout): StateFlow<PlayerTheme> = playerTheme
    val topPicksCarouselStyle: StateFlow<TopPicksCarouselStyle>
    val lyricsBlur: StateFlow<Boolean>
    val lyricsOffsetMs: StateFlow<Int>
    val lyricsSourceOrder: StateFlow<List<LyricsSource>>
    val meteredConnection: StateFlow<Boolean?>
    val preferUsbDac: StateFlow<Boolean>
    val disableSpotifyCanvas: StateFlow<Boolean>
    val prioritizeSpotifyCanvas: StateFlow<Boolean>
    val reduceAnimation: StateFlow<Boolean>
    val reduceDynamicBlur: StateFlow<Boolean>

    val disableBlendEffects: StateFlow<Boolean>
    val showNerdStats: StateFlow<Boolean>

    val showBestPart: StateFlow<Boolean>

    val showListenTogetherButton: StateFlow<Boolean>
    val smartAnalysis: StateFlow<SmartAnalysis>

    val automixDetail: StateFlow<String?>

    val automixCooling: StateFlow<Boolean>
    val smartFadeEnabled: StateFlow<Boolean>
    val autoMixArtwork: StateFlow<AutoMixArtworkPreferences> get() = defaultAutoMixArtwork

    val smartMixInProgress: StateFlow<Boolean>

    val smartMixBlend: StateFlow<MixBlend?>

    val smartMixView: StateFlow<MixTransitionView?>

    val smartMixProgress: StateFlow<Float>

    val smartMixPreview: StateFlow<MixTransitionView?>
    val smartTransitionWindow: StateFlow<TransitionWindow?>
    val spotifyCanvasAutoHide: StateFlow<Boolean>
    val syncedLyrics: StateFlow<Boolean>
    val translationLanguage: StateFlow<String>
    val versionAlignmentInProgress: StateFlow<Boolean>

    val karaokeFeature: StateFlow<Boolean>

    val karaokeEnabled: StateFlow<Boolean>

    val karaokeMix: StateFlow<KaraokeMix>
    val karaokeStatus: StateFlow<KaraokeStatus>

    val karaokeUnsupported: StateFlow<Boolean>

    val karaokeVocalsOnly: StateFlow<Boolean>

    fun setLastPlayerScreen(value: LastPlayerScreen)
    fun setLyricsOffsetMs(value: Int)
    fun setKaraokeEnabled(on: Boolean)
    fun setKaraokeLevel(stem: KaraokeStem, value: Float)

    fun setMixViewOpen(open: Boolean)
}

enum class KaraokeStatus { Off, Preparing, Singing, NotOnThisOutput, Failed }

internal val PlayerSettings: PlayerSettingsSource
    get() = PlayerPlatform.host.settings

private val defaultAutoMixArtwork: StateFlow<AutoMixArtworkPreferences> = MutableStateFlow(AutoMixArtworkPreferences())
private val DefaultVinylAppearance = MutableStateFlow(VinylAppearance())
private val DefaultPosterVisualizer = MutableStateFlow(false)
private val DefaultVinylLandscapeFullDisc = MutableStateFlow(false)
private val DefaultTrue = MutableStateFlow(true)

const val MIN_LYRICS_OFFSET_MS = -5_000
const val MAX_LYRICS_OFFSET_MS = 5_000

interface SystemVolume {

    val level: StateFlow<Float>
    fun set(level: Float)

    fun refresh()
}

enum class AudioOutputKind { PHONE, WIRED, USB, BLUETOOTH, HDMI, OTHER }

data class AudioOutputDevice(
    val id: Int,

    val name: String,
    val kind: AudioOutputKind,
    val isActive: Boolean = false,

    val form: BluetoothForm = BluetoothForm.UNKNOWN,
)

enum class BluetoothForm { UNKNOWN, BUDS, HEADPHONES, SPEAKER, CAR }

data class OutputFormatUi(

    val summary: String = "",

    val bitPerfect: Boolean = false,

    val dacLimited: Boolean = false,
)

data class PartyUi(
    val inParty: Boolean = false,
    val controlsLocked: Boolean = false,
    val members: List<PartyMember> = emptyList(),
    val you: PartyMember? = null,
    val code: String? = null,
)

sealed interface LyricsTranslationResult {
    data class Translated(val lines: List<LyricLine>) : LyricsTranslationResult
    data class SameLanguage(val language: String) : LyricsTranslationResult
    data object Unavailable : LyricsTranslationResult
}

sealed interface LyricsRomanizationResult {
    data class Romanized(val lines: List<LyricLine>) : LyricsRomanizationResult
    data object AlreadyRomanized : LyricsRomanizationResult
    data object Unavailable : LyricsRomanizationResult
}

enum class CanvasContentMode {
    CROP,
    FIT_PORTRAIT,
}

class CanvasVideoSpec(
    val canvas: CanvasArtwork,
    val isPlaying: Boolean,
    val contentMode: CanvasContentMode,
    val alignPortraitTop: Boolean,
    val onAspectRatioChanged: (Float) -> Unit,
    val portraitRevealBounds: IntSize,
    val presentationAlpha: () -> Float,
    val onRenderedChanged: (Boolean) -> Unit,
    val onFrameCaptured: (ImageBitmap) -> Unit,
    val refreshFrameEveryMs: Long?,
    val frameCapturePx: Int,
    val onCoverChanged: (Float) -> Unit,
    val bottomFade: Float,
    val bottomFadeEndPx: Float?,

    val endFade: Float = 0f,
    val pausedForTransition: Boolean,
    val resumeDelayMs: Long,
    val startPositionMs: Long,
    val revealInstantly: Boolean,
    val captureStill: Boolean,
    val onStillCaptured: (ImageBitmap?, Long) -> Unit,
    val onResumed: () -> Unit,
    val nowPlaying: Boolean = false,
    val organicReveal: CanvasOrganicReveal? = null,
)

class CanvasOrganicReveal(
    val generation: Long,
    val progress: () -> Float,
    val allowSpatialMask: Boolean,
    val outgoingStill: CanvasStillRevealTarget? = null,
)

class CanvasStillRevealTarget(
    val bounds: IntSize,
    val bottomFade: Float,
    val presentationAlpha: () -> Float,
)

@Composable
fun CanvasArtworkPlayer(
    canvas: CanvasArtwork,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    contentMode: CanvasContentMode = CanvasContentMode.CROP,
    alignPortraitTop: Boolean = false,
    onAspectRatioChanged: (Float) -> Unit = {},
    portraitRevealBounds: IntSize = IntSize.Zero,
    presentationAlpha: () -> Float = { 1f },
    onRenderedChanged: (Boolean) -> Unit = {},
    onFrameCaptured: (ImageBitmap) -> Unit = {},
    refreshFrameEveryMs: Long? = null,

    frameCapturePx: Int = 0,
    onCoverChanged: (Float) -> Unit = {},
    bottomFade: Float = 0f,
    bottomFadeEndPx: Float? = null,

    endFade: Float = 0f,
    pausedForTransition: Boolean = false,

    resumeDelayMs: Long = 0L,

    startPositionMs: Long = 0L,

    revealInstantly: Boolean = false,

    captureStill: Boolean = false,
    onStillCaptured: (ImageBitmap?, Long) -> Unit = { _, _ -> },

    onResumed: () -> Unit = {},
    nowPlaying: Boolean = false,

    organicReveal: CanvasOrganicReveal? = null,
) {
    PlayerPlatform.host.CanvasVideo(
        CanvasVideoSpec(
            canvas = canvas,
            isPlaying = isPlaying,
            contentMode = contentMode,
            alignPortraitTop = alignPortraitTop,
            onAspectRatioChanged = onAspectRatioChanged,
            portraitRevealBounds = portraitRevealBounds,
            presentationAlpha = presentationAlpha,
            onRenderedChanged = onRenderedChanged,
            onFrameCaptured = onFrameCaptured,
            refreshFrameEveryMs = refreshFrameEveryMs,
            frameCapturePx = frameCapturePx,
            onCoverChanged = onCoverChanged,
            bottomFade = bottomFade,
            bottomFadeEndPx = bottomFadeEndPx,
            endFade = endFade,
            pausedForTransition = pausedForTransition,
            resumeDelayMs = resumeDelayMs,
            startPositionMs = startPositionMs,
            revealInstantly = revealInstantly,
            captureStill = captureStill,
            onStillCaptured = onStillCaptured,
            onResumed = onResumed,
            nowPlaying = nowPlaying,
            organicReveal = organicReveal,
        ),
        modifier,
    )
}

const val CANVAS_FRAME_CAPTURE_PX = 128

object RepeatModes {
    const val OFF = 0
    const val ONE = 1
    const val ALL = 2
}

@Composable
internal fun rememberAudioOutputs(): List<AudioOutputDevice> = PlayerPlatform.host.rememberAudioOutputs()

@Composable
internal fun rememberOutputPicker(onOpen: () -> Unit): () -> Unit =
    PlayerPlatform.host.rememberOutputPicker(onOpen)

@Composable
internal fun rememberRemoteArtworkUrl(song: Song?): String? =
    PlayerPlatform.host.rememberRemoteArtworkUrl(song)

@Composable
internal fun AudioPipelineDialog(hazeState: HazeState, isPlaying: Boolean, onDismiss: () -> Unit) =
    PlayerPlatform.host.AudioPipelineDialog(hazeState, isPlaying, onDismiss)
