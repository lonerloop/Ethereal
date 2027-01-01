package com.music.etherealv2.playback.audio.bitperfect

import android.os.SystemClock

internal class FailedOpenCache(
    private val ttlMs: Long = 30_000L,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private var scope: String? = null
    private val failedAt = HashMap<String, Long>()

    @Synchronized
    fun contains(scope: String, key: String): Boolean {
        switch(scope)
        val at = failedAt[key] ?: return false
        if (clock() - at < ttlMs) return true
        failedAt.remove(key)
        return false
    }

    @Synchronized
    fun mark(scope: String, key: String) {
        switch(scope)
        failedAt[key] = clock()
    }

    private fun switch(scope: String) {
        if (this.scope != scope) {
            failedAt.clear()
            this.scope = scope
        }
    }
}
