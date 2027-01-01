package com.music.etherealv2.ui

/** What the current track's provider picker already knows without another request. */
enum class LyricsProviderState {
    NOT_FETCHED,
    FETCHING,
    FOUND,
    NOT_FOUND,
}

/** Detected sync granularity of the lyrics returned by a provider for the current track. */
enum class LyricsSyncType {
    WORD,
    LINE,
    UNSYNCED,
}
