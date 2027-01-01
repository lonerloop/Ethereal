package com.music.etherealv2.playback.karaoke

import android.content.Context
import android.media.MediaDataSource
import android.net.Uri
import android.util.Log
import com.music.etherealv2.playback.AudioCache
import com.music.etherealv2.playback.smart.AudioDecoder
import com.music.etherealv2.playback.smart.AutomixModels
import com.music.etherealv2.playback.smart.LocalAudioSource
import com.music.etherealv2.playback.smart.MelSpectrogram
import com.music.etherealv2.playback.smart.VocalSpectrogram
import com.music.etherealv2.playback.smart.VocalTracker
import com.music.etherealv2.playback.karaoke.TrackMasks.Result
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class KaraokeMasks(context: Context) {
    data class Item(val id: String, val uri: Uri, val durationSeconds: Double)

    private val resolver = context.applicationContext.contentResolver
    private val separator = StemSeparator(
        modelPath = { AutomixModels.path(AutomixModels.STEMS) },
        threads = { KaraokeDevice.stemThreads },
    )

    private val vocals = VocalTracker(
        modelPath = { AutomixModels.path(AutomixModels.VOCALS) },
        inferenceThreads = { 1 },
    )
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var order: List<Pair<String, TrackMasks>> = emptyList()
    private var job: Job? = null

    @Volatile var awaitingModel = false
        private set

    @Synchronized
    fun follow(current: Item?, next: Item?): Pair<TrackMasks?, TrackMasks?> {
        val held = order.toMap()
        order = listOfNotNull(current, next).distinctBy { it.id }.map { item ->
            item.id to (held[item.id] ?: TrackMasks { index -> window(item, index) })
        }
        if (job?.isActive != true) job = scope.launch {
            while (isActive) {
                val tracks = synchronized(this@KaraokeMasks) { order.map { it.second } }
                if (tracks.isEmpty()) break
                if (tracks.none { it.step() }) delay(IDLE_MS)
            }
        }
        val byId = order.toMap()
        return current?.let { byId[it.id] } to next?.let { byId[it.id] }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        order = emptyList()

        scope.launch {
            separator.close()
            vocals.release()
        }
    }

    private fun window(item: Item, index: Int): Result {
        val start = index * TrackMasks.STEP_SECONDS
        if (item.durationSeconds > 0 && start >= item.durationSeconds) return Result.PastEnd
        val engine = KaraokeDevice.engine.value
        if (engine == KaraokeDevice.Engine.Vocals) {

            separator.close()
            if (!VocalSpectrogram.available) {
                KaraokeDevice.markUnsupported()
                return Result.Failed
            }
        }
        val model = if (engine == KaraokeDevice.Engine.Stems) AutomixModels.STEMS else AutomixModels.VOCALS
        if (!AutomixModels.isReady(model)) {

            awaitingModel = true
            AutomixModels.downloadKaraoke()
            return Result.NotYet
        }
        awaitingModel = false
        val copy = copyOf(item.uri) ?: return Result.NotYet
        val began = System.currentTimeMillis()
        val end = start + WINDOW_SECONDS
        val decoded = copy.open()?.use { AudioDecoder.decodeRegionStereo(it, start, end) }

            ?: return if (!copy.complete) Result.NotYet else if (index > 0) Result.PastEnd else Result.Failed
        val (pcm, realStart) = decoded
        val decodedAt = System.currentTimeMillis()
        val left = MelSpectrogram.resample(pcm.left, pcm.sampleRate, TrackMasks.MODEL_RATE) ?: return Result.Failed
        val right = MelSpectrogram.resample(pcm.right, pcm.sampleRate, TrackMasks.MODEL_RATE) ?: return Result.Failed
        Log.i(TAG, "TEMP-TIMING decode ${decodedAt - began} ms, resample ${System.currentTimeMillis() - decodedAt} ms at ${pcm.sampleRate}")
        val wanted = ((minOf(end, item.durationSeconds.takeIf { it > 0 } ?: end) - realStart) *
            TrackMasks.MODEL_RATE).toInt()

        if (!copy.complete && left.size < wanted * 0.98) return Result.NotYet
        val samples = minOf(left.size, StemSeparator.SEGMENT_SAMPLES)
        if (samples == 0) return if (index > 0) Result.PastEnd else Result.Failed
        val frames = (samples - 1) / StemSeparator.HOP + 1
        if (engine == KaraokeDevice.Engine.Vocals) {
            val mask = vocals.mask(left.copyOf(samples), right.copyOf(samples), TrackMasks.MODEL_RATE)
                ?: return Result.Failed.also { Log.w(TAG, "No vocal mask for ${item.id} window $index") }
            return Result.Ready(TrackMasks.Window(realStart, vocalStems(mask, frames)))
        }
        val prepared = System.currentTimeMillis() - began
        val result = separator.separate(left.copyOf(samples), right.copyOf(samples))
            ?: return Result.Failed.also { Log.w(TAG, "No stems for ${item.id} window $index") }

        if (samples >= StemSeparator.SEGMENT_SAMPLES * 0.9 &&
            KaraokeDevice.record(TrackMasks.STEP_SECONDS, prepared + result.millis, result.threads) ==
            KaraokeDevice.Verdict.TooSlow
        ) {
            separator.close()
            AutomixModels.deleteStems()
        }
        return Result.Ready(TrackMasks.Window(realStart, result.stems))
    }

    private class Copy(val complete: Boolean, val open: () -> MediaDataSource?)

    private fun copyOf(uri: Uri): Copy? {
        if (LocalAudioSource.isLocal(uri)) return Copy(complete = true) { LocalAudioSource.open(resolver, uri) }
        val key = AudioCache.cacheKeyOf(uri)
        val rendition = AudioCache.renditionsOf(uri).firstOrNull { it.key == key } ?: return null
        return Copy(rendition.isComplete) { AudioCache.renditionDataSource(uri, rendition) }
    }

    companion object {
        private const val TAG = "KaraokeMasks"
        private const val IDLE_MS = 250L
        private const val WINDOW_SECONDS = StemSeparator.SEGMENT_SECONDS
    }
}
