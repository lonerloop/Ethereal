package com.music.etherealv2

import android.app.Application
import android.content.ComponentCallbacks2
import java.util.concurrent.FutureTask
import androidx.annotation.OptIn
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okhttp3.OkHttpClient
import com.music.etherealv2.auth.AuthStore
import com.music.etherealv2.data.DebugLog
import com.music.etherealv2.data.YouTubeThumbnailFallback
import com.music.etherealv2.data.lyrics.LyricsTranslation
import androidx.appcompat.app.AppCompatDelegate
import com.music.etherealv2.ui.player.AndroidPlayerHost
import com.music.etherealv2.ui.player.PlayerPlatform
import com.music.etherealv2.data.canvas.CanvasCache
import com.music.etherealv2.data.smb.SmbCoverFetcher
import com.music.etherealv2.data.webdav.WebDavCoilAuth
import com.music.etherealv2.data.canvas.SpotifyToken
import com.music.etherealv2.data.spotify.SpotifyLibrary
import com.music.etherealv2.playback.AudioCache
import com.music.etherealv2.playback.LastPlayed
import com.music.etherealv2.playback.BoundedContextPersistence
import com.music.etherealv2.playback.OriginalVersion
import com.music.etherealv2.data.innertube.Innertube
import com.music.etherealv2.data.innertube.AndroidStreamHooks
import com.music.etherealv2.data.listentogether.ListenTogether
import com.music.etherealv2.data.scrobbling.LastFM
import com.music.etherealv2.data.scrobbling.ScrobbleRetry
import com.music.etherealv2.data.settings.AppSettings
import com.music.etherealv2.data.settings.SearchHistory
import com.music.etherealv2.data.sources.SourceRegistry
import com.music.etherealv2.data.stats.ArtistFacts
import com.music.etherealv2.data.stats.ListeningStats
import com.music.etherealv2.download.Downloads
import com.music.etherealv2.download.PlaylistSync
import androidx.work.Configuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.concurrent.thread

class EtherealApplication : Application(), SingletonImageLoader.Factory, Configuration.Provider {

    init {

        if (!BuildConfig.DEBUG) System.setProperty("slf4j.internal.verbosity", "ERROR")
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    @OptIn(UnstableApi::class)
    @kotlin.OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate() {
        super.onCreate()
        listOf(
            "ethereal_auth", "ethereal_auth_plain", "ethereal_settings",
            "ethereal_last_played", "ethereal_bounded_context", "ethereal_listen_together",
            "ethereal_original_versions", "audio_cache_state",
        ).forEach {
            getSharedPreferences(it, MODE_PRIVATE)
        }
        val authOpen = FutureTask { AuthStore(this) }
        thread(name = "startup-auth") { authOpen.run() }

        AndroidStreamHooks.installEarly()
        PlayerPlatform.install(AndroidPlayerHost(this))
        com.music.etherealv2.playback.karaoke.KaraokeDevice.install(this)
        com.music.etherealv2.ui.screens.SpeedDialSetting.enabled = AppSettings.homeSpeedDial
        com.music.etherealv2.ui.AppUi.install(com.music.etherealv2.ui.AndroidAppUiHost)

        if (BuildConfig.DEBUG) {
            DebugLog.sink = DebugLog.Sink { level, tag, message, error ->
                when (level) {
                    'D' -> android.util.Log.d(tag, message, error)
                    'I' -> android.util.Log.i(tag, message, error)
                    'W' -> android.util.Log.w(tag, message, error)
                    else -> android.util.Log.e(tag, message, error)
                }
            }
        } else {

            androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF)

            java.util.logging.LogManager.getLogManager().reset()
            java.util.logging.Logger.getLogger("").level = java.util.logging.Level.OFF
        }

        ComposeUiFlags.isAdaptiveRefreshRateEnabled = false

        SpotifyLibrary.auth = SpotifyLibrary.Auth {
            SpotifyToken.accessToken()?.let { SpotifyLibrary.Tokens(it, SpotifyToken.clientToken()) }
        }

        Innertube.appLanguage = { AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag() }
        migrateScriptOnlyAppLocale()
        LyricsTranslation.cacheDir = cacheDir

        authStore = authOpen.get()
        com.music.etherealv2.ui.components.backdrop.GlassShaderWarmup.warmUp()
        com.music.etherealv2.data.discord.SuperProperties.init(this)

        val backgroundInit = thread(name = "startup-init") {
            SourceRegistry.init(this)
            AndroidStreamHooks.initInnerTubeX(this)

            CanvasCache.init(this)
        }

        val restoredSession = authStore.activeSession
        if (restoredSession != null && authStore.activeAccountId == null) {
            authStore.select(restoredSession.accountId, restoredSession.activeProfileId)
        }
        authStore.cookie = restoredSession?.cookie
        Innertube.cookie = restoredSession?.cookie

        if (restoredSession != null) {

            restoredSession.profiles.firstOrNull { it.profileId == restoredSession.activeProfileId }
                ?.let { Innertube.selectChannel(it.pageId, it.dataSyncId, it.authUser) }
            CoroutineScope(Dispatchers.IO).launch { Innertube.ensureSessionScope() }
        }
        AppSettings.init(this, authStore)

        ScrobbleRetry.install(this)

        com.music.etherealv2.playback.smart.AutomixModels.install(this)

        com.music.etherealv2.data.sources.addon.AddonAuth.init(this)

        com.music.etherealv2.playback.audio.LosslessOutput.init(this)

        ListenTogether.init(this)
        SearchHistory.init(this)
        LastPlayed.init(this)
        BoundedContextPersistence.init(this)
        com.music.etherealv2.playback.PartyPersonalQueueStash.init(this)

        OriginalVersion.init(this)

        val recordInit = thread(name = "startup-records") {
            Downloads.init(this)
        }

        ListeningStats.init(this)

        ArtistFacts.init(this)

        AudioCache.init(this)

        SpotifyToken.init(this)

        if (AppSettings.consumeVersionUpdate(BuildConfig.VERSION_CODE)) {
            SingletonImageLoader.get(this).let { loader ->
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
            }
        }
        recordInit.join()

        PlaylistSync.init(this)

        com.music.etherealv2.data.backup.DriveBackup.init(this)

        initLastfm()
        backgroundInit.join()

        CoroutineScope(Dispatchers.IO).launch {
            Downloads.reclaimOrphanedPackages(this@EtherealApplication)
            Downloads.reclaimOrphanedArtwork(this@EtherealApplication)
        }

        ScrobbleRetry.flushAsync()
    }

    private val coilHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header(
                            "User-Agent",
                            "Ethereal/${BuildConfig.VERSION_NAME} (Android; +https://github.com/lonerloop/Ethereal)",
                        )
                        .build(),
                )
            }
            .build()
    }

    private val artworkMemoryCache by lazy {
        MemoryCache.Builder()
            .maxSizePercent(this, 0.20)
            .build()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            artworkMemoryCache.clear()
            com.music.etherealv2.ui.theme.clearArtworkAnalysisCache()
        } else if (level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            artworkMemoryCache.trimToSize(artworkMemoryCache.maxSize / 2)
        }
    }

    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        artworkMemoryCache.clear()
        com.music.etherealv2.ui.theme.clearArtworkAnalysisCache()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)

            .components {
                add(WebDavCoilAuth())

                add(YouTubeThumbnailFallback())

                add(SmbCoverFetcher.Factory())

                add(SvgDecoder.Factory())

                add(OkHttpNetworkFetcherFactory(callFactory = { coilHttpClient }))
            }
            .memoryCache { artworkMemoryCache }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(100L * 1024 * 1024)
                    .build()
            }

            .crossfade(200)
            .allowHardware(!emulatedGpu)
            .build()

    private val emulatedGpu: Boolean by lazy {
        listOf("/vendor/lib64", "/vendor/lib", "/system/lib64", "/system/lib")
            .any { java.io.File("$it/egl/libEGL_emulation.so").exists() }
    }

    private fun initLastfm() {
        val sessionKey = AppSettings.lastfmSessionKey.value
        if (sessionKey.isBlank()) return
        val endpoint = AppSettings.lastfmEndpoint.value.ifBlank { LastFM.DEFAULT_API_ENDPOINT }
        val apiKey = AppSettings.lastfmApiKey.value.trim()
        val secret = AppSettings.lastfmSecret.value.trim()
        if (apiKey.isBlank() || secret.isBlank()) return
        LastFM.configure(
            endpoint = endpoint,
            apiKey = apiKey,
            secret = secret,
            sessionKey = sessionKey,
        )
    }

    companion object {
        lateinit var authStore: AuthStore
            private set

        private fun migrateScriptOnlyAppLocale() {
            val current = AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag()
            val replacement = when (current) {
                "zh-Hant" -> "zh-TW"
                "zh-Hans" -> "zh-CN"
                else -> return
            }
            AppCompatDelegate.setApplicationLocales(
                androidx.core.os.LocaleListCompat.forLanguageTags(replacement),
            )
        }
    }
}
