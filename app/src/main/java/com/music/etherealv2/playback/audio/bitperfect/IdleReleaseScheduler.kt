package com.music.etherealv2.playback.audio.bitperfect

import android.os.Handler
import android.os.Looper

internal fun interface IdleReleaseScheduler {
    fun schedule(delayMs: Long, task: () -> Unit): () -> Unit

    companion object {

        val NONE = IdleReleaseScheduler { _, _ -> {} }
    }
}

internal class AndroidIdleReleaseScheduler : IdleReleaseScheduler {
    override fun schedule(delayMs: Long, task: () -> Unit): () -> Unit {
        val looper = Looper.myLooper() ?: return {}
        val handler = Handler(looper)
        val runnable = Runnable { task() }
        handler.postDelayed(runnable, delayMs)
        return { handler.removeCallbacks(runnable) }
    }
}
