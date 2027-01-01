package com.music.etherealv2.data.model

import kotlinx.serialization.Serializable

@Serializable
data class HomeSectionPref(
    val key: String,
    val title: String,
    val visible: Boolean = true,
)

@Serializable
data class HomeLayout(
    val sections: List<HomeSectionPref> = emptyList(),
) {
    val isDefault: Boolean get() = sections.isEmpty()

    fun isVisible(key: String): Boolean =
        sections.firstOrNull { it.key == key }?.visible ?: true

    companion object {
        val Default = HomeLayout()

        const val TOP_PICKS = "top_picks"

        const val FIND_YOUR_MOOD = "find_your_mood"

        const val RECENTS = "recents"

        private const val SHELF_PREFIX = "shelf:"

        fun shelfKey(title: String): String = SHELF_PREFIX + title.trim().lowercase()

        fun isShelfKey(key: String): Boolean = key.startsWith(SHELF_PREFIX)

        fun keyForShelf(title: String, recentTitle: String = "Recents"): String =
            if (title.trim().equals(recentTitle.trim(), ignoreCase = true)) RECENTS else shelfKey(title)
    }
}

fun HomeLayout.arrange(natural: List<HomeSectionPref>): List<HomeSectionPref> {
    val rows = natural.distinctBy { it.key }
    if (sections.isEmpty()) return rows.filter { it.visible }
    val byKey = rows.associateBy { it.key }
    val arranged = sections.distinctBy { it.key }.mapNotNull { saved ->
        byKey[saved.key]?.let { naturalPref -> naturalPref.copy(visible = saved.visible) }
    }

    val arrangedKeys = arranged.mapTo(HashSet()) { it.key }
    val unseen = rows.filter { it.key !in arrangedKeys && it.visible }
    return arranged.filter { it.visible } + unseen
}

fun HomeLayout.editableSections(natural: List<HomeSectionPref>): List<HomeSectionPref> {
    if (sections.isEmpty()) return natural.distinctBy { it.key }
    val byKey = natural.associateBy { it.key }
    val saved = sections.distinctBy { it.key }.map { pref ->
        byKey[pref.key]?.copy(visible = pref.visible) ?: pref
    }
    val savedKeys = saved.mapTo(HashSet()) { it.key }
    return saved + natural.filter { it.key !in savedKeys }
}
