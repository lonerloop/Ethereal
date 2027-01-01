package com.music.etherealv2.ui.lockscreen

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.util.Log
import com.music.etherealv2.data.settings.AppSettings

internal object LockScreenController {

    @Volatile
    var isVisible: Boolean = false

    @Volatile
    var dismissedWhileLocked: Boolean = false

    @Volatile
    var lyricsOpen: Boolean = false

    private fun wanted(context: Context): Boolean =
        AppSettings.lockScreenPlayer.value && LockScreenAccess.granted(context)

    fun onScreenOff(context: Context, playing: Boolean) {
        dismissedWhileLocked = false
        if (!playing || !wanted(context)) return
        launch(context)
    }

    fun onScreenOn(context: Context, playing: Boolean) {
        if (!playing || dismissedWhileLocked || isVisible || !wanted(context)) return
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguard?.isKeyguardLocked != true) return
        launch(context)
    }

    fun onUserPresent() {
        dismissedWhileLocked = false
    }

    private fun launch(context: Context) {
        runCatching {
            context.startActivity(
                Intent(context, LockScreenActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
            )
        }.onFailure { Log.d(TAG, "Lock screen player start refused", it) }
    }

    private const val TAG = "LockScreenPlayer"
}
