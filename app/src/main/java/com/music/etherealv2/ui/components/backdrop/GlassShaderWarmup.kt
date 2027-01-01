package com.music.etherealv2.ui.components.backdrop

import android.os.Build
import android.os.Process
import com.music.etherealv2.ui.components.backdrop.internal.AmbientHighlightShaderString
import com.music.etherealv2.ui.components.backdrop.internal.DefaultHighlightShaderString
import com.music.etherealv2.ui.components.backdrop.internal.RoundedRectRefractionShaderString
import com.music.etherealv2.ui.components.backdrop.internal.RoundedRectRefractionWithDispersionShaderString
import kotlin.concurrent.thread

object GlassShaderWarmup {
    @Volatile
    private var started = false

    fun warmUp() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (started) return
        started = true
        thread(name = "glass-shader-warmup", isDaemon = true) {
            runCatching {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                android.graphics.RuntimeShader(RoundedRectRefractionShaderString)
                android.graphics.RuntimeShader(RoundedRectRefractionWithDispersionShaderString)
                android.graphics.RuntimeShader(DefaultHighlightShaderString)
                android.graphics.RuntimeShader(AmbientHighlightShaderString)
            }
        }
    }
}
