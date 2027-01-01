package com.music.etherealv2.ui.components

class GlassMotionClock(
    private val freezeWindowNs: Long = 500_000_000L,
    private val now: () -> Long = System::nanoTime,
) {
    @Volatile private var lastMotionAtNs: Long = Long.MIN_VALUE

    fun moved() {
        lastMotionAtNs = now()
    }

    fun settled() {
        lastMotionAtNs = Long.MIN_VALUE
    }

    fun frozen(): Boolean {
        val stamped = lastMotionAtNs
        val elapsed = now() - stamped
        return stamped != Long.MIN_VALUE && elapsed >= 0L && elapsed < freezeWindowNs
    }
}

object GlassMotion {
    val nav = GlassMotionClock()
    val scroll = GlassMotionClock()
}
