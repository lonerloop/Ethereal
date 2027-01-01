package com.music.etherealv2.data.settings

import android.content.SharedPreferences

internal object SmartBufferingPreference {

    const val KEY = "smart_track_buffering"

    const val DEFAULT = false

    fun read(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY, DEFAULT)

    fun write(prefs: SharedPreferences, value: Boolean) {
        prefs.edit().putBoolean(KEY, value).apply()
    }
}
