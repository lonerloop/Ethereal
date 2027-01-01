package com.music.etherealv2.playback

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot

@Stable
class PlaybackPosition {

    var positionMs by mutableLongStateOf(0L)
        private set

    var sampledAtNanos by mutableLongStateOf(0L)
        private set

    var isPlaying by mutableStateOf<Boolean?>(null)
        private set

    internal var sampledSeeks by mutableIntStateOf(0)
        private set

    var seeks by mutableIntStateOf(0)

    var advancing by mutableStateOf(true)

    fun report(positionMs: Long, sampledAtNanos: Long = System.nanoTime(), isPlaying: Boolean? = null) {

        Snapshot.withMutableSnapshot {
            this.positionMs = positionMs
            this.sampledAtNanos = sampledAtNanos
            this.isPlaying = isPlaying
            sampledSeeks = seeks
        }
    }
}
