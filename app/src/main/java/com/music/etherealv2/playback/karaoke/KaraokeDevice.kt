package com.music.etherealv2.playback.karaoke

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import com.music.etherealv2.BuildConfig
import com.music.etherealv2.playback.smart.AutomixModels
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object KaraokeDevice {
    enum class Verdict { Unknown, Capable, TooSlow }

    enum class Engine { Stems, Vocals }

    private val _verdict = MutableStateFlow(Verdict.Unknown)
    val verdict: StateFlow<Verdict> = _verdict.asStateFlow()

    private val _engine = MutableStateFlow(Engine.Vocals)
    val engine: StateFlow<Engine> = _engine.asStateFlow()

    private val _vocalsOnly = MutableStateFlow(true)
    val vocalsOnly: StateFlow<Boolean> = _vocalsOnly.asStateFlow()

    sealed interface Shortfall {

        data object LowRamDevice : Shortfall

        data class Memory(val bytes: Long) : Shortfall

        data class Cores(val count: Int) : Shortfall

        data object Not64Bit : Shortfall

        data class TooSlow(val speed: Double?, val threads: Int) : Shortfall
    }

    private val _shortfalls = MutableStateFlow<List<Shortfall>>(emptyList())
    val shortfalls: StateFlow<List<Shortfall>> = _shortfalls.asStateFlow()

    private var hardware: List<Shortfall> = emptyList()

    private var bestSpeed: Double? = null
    private var bestThreads = THREADS

    const val REQUIRED_SPEED = 1.8

    const val REQUIRED_MEMORY_GB = 8

    const val REQUIRED_CORES = 8

    private val _unsupported = MutableStateFlow(false)
    val unsupported: StateFlow<Boolean> = _unsupported.asStateFlow()

    @Volatile var mayRun = false
        private set

    @Volatile var stemThreads = THREADS
        private set

    private var prefs: SharedPreferences? = null

    fun install(context: Context) {
        val manager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also { manager?.getMemoryInfo(it) }
        val cores = Runtime.getRuntime().availableProcessors()
        hardware = buildList {

            if (manager == null) add(Shortfall.Memory(0L))
            if (manager?.isLowRamDevice == true) add(Shortfall.LowRamDevice)
            if (manager != null && memory.totalMem < MIN_MEMORY_BYTES) add(Shortfall.Memory(memory.totalMem))
            if (cores < MIN_CORES) add(Shortfall.Cores(cores))
            if (Build.SUPPORTED_64_BIT_ABIS.isEmpty()) add(Shortfall.Not64Bit)
        }
        mayRun = hardware.isEmpty()
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }

        if (stored.getInt(KEY_RULES, 0) < RULES) {
            stored.edit().clear().putInt(KEY_RULES, RULES).apply()
            Log.i(TAG, "verdict from older rules dropped: timing again")
        }

        val timedHere = stored.getInt(KEY_VERSION, -1) == BuildConfig.VERSION_CODE &&
            stored.getString(KEY_MODEL, null) == AutomixModels.STEMS.fileName
        _verdict.value = if (timedHere) {
            Verdict.entries.getOrNull(stored.getInt(KEY_VERDICT, 0)) ?: Verdict.Unknown
        } else {
            Verdict.Unknown
        }
        stemThreads = if (timedHere) stored.getInt(KEY_THREADS, THREADS) else THREADS
        bestSpeed = stored.getFloat(KEY_SPEED, -1f).takeIf { timedHere && it > 0f }?.toDouble()
        bestThreads = if (timedHere) stored.getInt(KEY_SPEED_THREADS, THREADS) else THREADS
        settleEngine()
        Log.i(TAG, "memory ${memory.totalMem / 1_000_000} MB, ${Runtime.getRuntime().availableProcessors()} cores: " +
            "may run $mayRun, verdict ${_verdict.value} on $stemThreads threads, engine ${_engine.value}")
    }

    fun record(audioSeconds: Double, millis: Long, threads: Int): Verdict {
        if (_verdict.value != Verdict.Unknown) return _verdict.value
        val speed = audioSeconds * 1000.0 / millis.coerceAtLeast(1)
        if (speed > (bestSpeed ?: 0.0)) {
            bestSpeed = speed
            bestThreads = threads
        }
        val verdict = when {
            speed >= MIN_SPEED -> Verdict.Capable

            threads < MORE_THREADS && speed >= MIN_SPEED / 2 &&
                Runtime.getRuntime().availableProcessors() >= MIN_CORES -> {
                stemThreads = MORE_THREADS
                Verdict.Unknown
            }
            else -> Verdict.TooSlow
        }
        Log.i(TAG, "separated ${"%.1f".format(audioSeconds)} s in $millis ms on $threads threads " +
            "(${"%.2f".format(speed)}x): $verdict")
        if (verdict == Verdict.Unknown) return verdict

        if (verdict == Verdict.TooSlow) stemThreads = THREADS
        _verdict.value = verdict
        settleEngine()
        prefs?.edit()
            ?.putInt(KEY_VERDICT, verdict.ordinal)
            ?.putInt(KEY_THREADS, stemThreads)
            ?.putFloat(KEY_SPEED, (bestSpeed ?: 0.0).toFloat())
            ?.putInt(KEY_SPEED_THREADS, bestThreads)
            ?.putInt(KEY_VERSION, BuildConfig.VERSION_CODE)
            ?.putString(KEY_MODEL, AutomixModels.STEMS.fileName)
            ?.apply()
        return verdict
    }

    fun markUnsupported() {
        if (_unsupported.value) return
        Log.w(TAG, "the vocal model can't run here: Karaoke unsupported")
        _unsupported.value = true
    }

    private fun settleEngine() {
        val engine = if (mayRun && _verdict.value != Verdict.TooSlow) Engine.Stems else Engine.Vocals
        _engine.value = engine
        _vocalsOnly.value = engine == Engine.Vocals
        _shortfalls.value = when {
            engine == Engine.Stems -> emptyList()
            hardware.isNotEmpty() -> hardware
            else -> listOf(Shortfall.TooSlow(bestSpeed, bestThreads))
        }
    }

    private const val TAG = "KaraokeDevice"
    private const val PREFS = "karaoke_device"
    private const val KEY_VERDICT = "verdict"
    private const val KEY_THREADS = "threads"
    private const val KEY_SPEED = "speed"
    private const val KEY_SPEED_THREADS = "speed_threads"
    private const val KEY_VERSION = "version"
    private const val KEY_MODEL = "model"
    private const val KEY_RULES = "rules"

    private const val RULES = 2

    private const val MIN_MEMORY_BYTES = 7_000_000_000L
    private const val MIN_CORES = 8

    const val THREADS = 2
    const val MORE_THREADS = 4

    private const val MIN_SPEED = REQUIRED_SPEED
}
