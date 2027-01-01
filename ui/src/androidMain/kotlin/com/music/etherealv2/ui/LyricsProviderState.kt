package com.music.etherealv2.ui

enum class LyricsProviderState {
    NOT_FETCHED,
    FETCHING,
    FOUND,
    NOT_FOUND,
}

enum class LyricsSyncType {
    WORD,
    LINE,
    UNSYNCED,
}
