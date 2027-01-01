package com.music.etherealv2.data.innertube

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.music.etherealv2.BuildConfig
import com.music.etherealv2.data.MonotonicClock
import com.music.etherealv2.data.TrackLog
import com.music.etherealv2.data.YouTubeAddressFamily
import android.webkit.CookieManager
import com.music.etherealv2.data.innertube.potoken.PoTokenGenerator
import com.music.etherealv2.data.innertube.potoken.PoTokenWebView
import com.music.etherealv2.data.settings.AppSettings
import com.music.etherealv2.data.sources.SourceResolver

object AndroidStreamHooks {

    fun installEarly() {
        MonotonicClock.nowMs = SystemClock::elapsedRealtime

        if (BuildConfig.DEBUG) {
            TrackLog.echo = { level, tag, message, error ->
                when (level) {
                    'D' -> Log.d(tag, message, error)
                    'I' -> Log.i(tag, message, error)
                    'W' -> Log.w(tag, message, error)
                    else -> Log.e(tag, message, error)
                }
            }
        }
        TrackLog.sourcesLine = {
            "sources: substitution=${SourceResolver.canSubstituteForYouTube()} " +
                "request=${SourceResolver.requestForNow()}"
        }
        TrackLog.headerLines = {
            listOf(
                "build: ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})",
                "device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
            )
        }
        StreamResolver.maxKbps = { AppSettings.effectiveAudioQuality.maxKbps }
        StreamResolver.premiumAudio = { AppSettings.youtubePremiumAudio.value }
        InnerTubeXResolver.debugLogging = BuildConfig.DEBUG
    }

    fun initInnerTubeX(context: Context) {
        val app = context.applicationContext

        val networkPrefs = app.getSharedPreferences("youtube_network", Context.MODE_PRIVATE)
        YouTubeAddressFamily.install(object : YouTubeAddressFamily.Store {
            override fun read(): String? = networkPrefs.getString("ipv4_networks", null)
            override fun write(value: String) = networkPrefs.edit().putString("ipv4_networks", value).apply()
        })
        AndroidNetworkKey.install(app)
        val prefs = app.getSharedPreferences("innertubex_player_config", Context.MODE_PRIVATE)

        val webViewSupported by lazy { runCatching { CookieManager.getInstance() }.isSuccess }
        val poTokens = PoTokenGenerator(
            createMinter = { PoTokenWebView.getNewPoTokenGenerator(app) },
            available = { webViewSupported },
        )
        InnerTubeXResolver.init(
            filesDir = app.filesDir,
            store = object : InnerTubeXResolver.ConfigStore {
                override fun getString(key: String): String? = prefs.getString(key, null)
                override fun getLong(key: String): Long? = if (prefs.contains(key)) prefs.getLong(key, 0L) else null
                override fun putString(key: String, value: String) = prefs.edit().putString(key, value).apply()
                override fun putLong(key: String, value: Long) = prefs.edit().putLong(key, value).apply()
            },
            poTokenProvider = poTokens.asTokenProvider(),
        )
    }
}
