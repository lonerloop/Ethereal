package com.music.etherealv2.ui.components

/** Occurrence keys preserve duplicate feed entries in lazy lists. */
fun <T> uniqueKeys(items: List<T>, base: (T) -> String): List<String> {
    val seen = HashMap<String, Int>()
    return items.map {
        val id = base(it)
        val occurrence = seen.getOrDefault(id, 0)
        seen[id] = occurrence + 1
        "${id.length}:$id#$occurrence"
    }
}
