package com.music.etherealv2.ui.player

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

internal val LocalPlayerAccent = compositionLocalOf { Color.White }

internal object PlayerAccentMemory {
    var lastResolved by mutableStateOf(Color.White)
}
