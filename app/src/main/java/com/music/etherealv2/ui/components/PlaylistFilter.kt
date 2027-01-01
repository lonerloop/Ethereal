package com.music.etherealv2.ui.components

import java.text.Normalizer
import java.util.Locale

private fun folded(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKD).replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)

fun <T> filterPlaylists(playlists: List<T>, query: String, name: (T) -> String): List<T> {
    val words = folded(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return playlists
    return playlists.filter { playlist ->
        val title = folded(name(playlist))
        words.all { it in title }
    }
}
