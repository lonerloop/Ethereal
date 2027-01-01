package com.music.etherealv2.data

import com.music.etherealv2.data.model.HomeShelf
import com.music.etherealv2.data.model.LikeStatus
import com.music.etherealv2.data.model.ShelfItem
import com.music.etherealv2.data.model.Song
import com.music.etherealv2.data.model.normalizedArtistName
import java.util.Locale

/**
 * Cleans and progressively personalizes the Home feed.
 *
 * Two responsibilities live together here so Home's shelves are shaped by one pass:
 * 1. **AI-slop & dislike filtering**: drops clearly AI-generated uploads, known generator
 *    imprints, synthetic noise/frequency dumps, and explicitly disliked tracks from Home
 *    recommendations.
 * 2. **Progressive taste curation**: starts neutral when the listener has little history, then
 *    increasingly promotes artists, genres, and releases matching their listening stats, likes,
 *    and searches—both inside multi-artist shelves (such as New Releases or Quick Picks) and
 *    in shelf ordering below Recently Played.
 */
object HomeCurator {

    data class WeightedArtist(
        val name: String,
        val browseId: String? = null,
        val weight: Double,
    )

    data class TasteProfile(
        val artistWeights: Map<String, Double> = emptyMap(),
        val artistBrowseIds: Set<String> = emptySet(),
        val genreKeywords: Set<String> = emptySet(),
        val searchTerms: Set<String> = emptySet(),
        val likedVideoIds: Set<String> = emptySet(),
        val dislikedVideoIds: Set<String> = emptySet(),
        val recentVideoIds: Set<String> = emptySet(),
        val signalCount: Int = 0,
    ) {
        /** Scales from 0 (fresh user) to 1 (established listener at ~40+ signals). */
        val maturity: Float
            get() = (signalCount / MATURITY_TARGET).coerceIn(0f, 1f)
    }

    /** Builds a combined [TasteProfile] from local Replay stats, library, likes, history, and searches. */
    fun buildTasteProfile(
        monthArtists: List<WeightedArtist> = emptyList(),
        allTimeArtists: List<WeightedArtist> = emptyList(),
        historySongs: List<Song> = emptyList(),
        likedSongs: List<Song> = emptyList(),
        libraryItems: List<ShelfItem> = emptyList(),
        likeOverrides: Map<String, LikeStatus> = emptyMap(),
        genres: List<String> = emptyList(),
        searchTerms: List<String> = emptyList(),
    ): TasteProfile {
        val weights = LinkedHashMap<String, Double>()
        val browseIds = LinkedHashSet<String>()
        var signals = 0

        fun addArtist(rawName: String, weight: Double, browseId: String? = null) {
            if (isAiSlopText(rawName)) return
            val key = normalizedArtistName(rawName)
            if (key.length < 2) return
            weights[key] = (weights[key] ?: 0.0) + weight
            if (!browseId.isNullOrBlank()) browseIds += browseId
        }

        // Split multi-artist credit strings cleanly while preserving single names too.
        fun addCreditLine(rawLine: String, totalWeight: Double, browseId: String? = null) {
            addArtist(rawLine, totalWeight, browseId)
            val parts = splitArtists(rawLine)
            if (parts.size > 1) {
                parts.forEach { part -> addArtist(part, totalWeight * 0.75) }
            }
        }

        monthArtists.forEachIndexed { index, artist ->
            val recencyFactor = (1.0 - index * 0.05).coerceAtLeast(0.35)
            addArtist(artist.name, artist.weight * 2.2 * recencyFactor, artist.browseId)
            signals += 2
        }
        allTimeArtists.forEachIndexed { index, artist ->
            val rankFactor = (1.0 - index * 0.04).coerceAtLeast(0.3)
            addArtist(artist.name, artist.weight * 1.2 * rankFactor, artist.browseId)
            signals += 1
        }
        historySongs.take(HISTORY_WINDOW).forEachIndexed { index, song ->
            val decay = (1.0 - index.toDouble() / HISTORY_WINDOW).coerceAtLeast(0.2)
            if (song.artist.isNotBlank()) addCreditLine(song.artist, 1.4 * decay)
            signals += 1
        }
        likedSongs.forEach { song ->
            if (song.artist.isNotBlank()) addCreditLine(song.artist, 2.0)
            signals += 1
        }
        libraryItems.forEach { item ->
            if (item.browseId?.startsWith("UC") == true) {
                addArtist(item.title, 2.2, item.browseId)
            } else if (item.subtitle.isNotBlank()) {
                addCreditLine(item.subtitle, 1.4)
            }
            signals += 1
        }

        val likedIds = LinkedHashSet<String>()
        val dislikedIds = LinkedHashSet<String>()
        likedSongs.mapTo(likedIds) { it.videoId }
        likeOverrides.forEach { (videoId, status) ->
            when (status) {
                LikeStatus.LIKE -> {
                    likedIds += videoId
                    dislikedIds -= videoId
                }
                LikeStatus.DISLIKE -> {
                    dislikedIds += videoId
                    likedIds -= videoId
                }
                LikeStatus.INDIFFERENT -> {
                    likedIds -= videoId
                }
            }
        }

        val normalizedGenres = genres
            .map { normalizedArtistName(it) }
            .filter { it.length >= 3 }
            .toSet()

        val normalizedSearches = searchTerms
            .asSequence()
            .map { normalizedArtistName(it) }
            .filter { it.length >= 3 && !isAiSlopText(it) }
            .take(15)
            .toSet()
        signals += normalizedSearches.size.coerceAtMost(8)

        return TasteProfile(
            artistWeights = weights,
            artistBrowseIds = browseIds,
            genreKeywords = normalizedGenres,
            searchTerms = normalizedSearches,
            likedVideoIds = likedIds,
            dislikedVideoIds = dislikedIds,
            recentVideoIds = historySongs.mapTo(HashSet()) { it.videoId },
            signalCount = signals,
        )
    }

    /** Returns true when [item] looks like AI-generated music slop or synthetic noise spam. */
    fun isAiSlop(item: ShelfItem): Boolean =
        isAiSlopText(item.title) || isAiSlopText(item.subtitle)

    /** Returns true when [song] looks like AI-generated music slop or synthetic noise spam. */
    fun isAiSlop(song: Song): Boolean =
        isAiSlopText(song.title) || isAiSlopText(song.artist) || (!song.albumName.isNullOrBlank() && isAiSlopText(song.albumName))

    /** Checks arbitrary track/artist/album text for AI music slop signatures without matching normal words. */
    fun isAiSlopText(raw: String): Boolean {
        if (raw.isBlank()) return false
        val text = raw.lowercase(Locale.ROOT)
        return AI_PATTERNS.any { it.containsMatchIn(text) }
    }

    /**
     * Filters out AI slop and disliked items, then progressively tailors item order and
     * shelf placement to [taste].
     */
    fun curateShelves(
        shelves: List<HomeShelf>,
        taste: TasteProfile,
    ): List<HomeShelf> {
        if (shelves.isEmpty()) return emptyList()

        val curated = shelves.mapNotNull { shelf ->
            val titleKey = shelf.title.trim().lowercase(Locale.ROOT)
            if (titleKey == RECENT_TITLE_LOWER) {
                // Keep playback history faithful so the user always sees what actually played.
                return@mapNotNull shelf
            }
            val cleanItems = shelf.items.filterNot { item ->
                isAiSlop(item) || (item.videoId != null && item.videoId in taste.dislikedVideoIds)
            }
            if (cleanItems.isEmpty()) return@mapNotNull null

            val rankedItems = if (taste.maturity <= 0f || isPersonalHistoryShelf(titleKey)) {
                cleanItems
            } else {
                rankItemsByTaste(cleanItems, shelf.title, taste)
            }
            shelf.copy(items = rankedItems)
        }

        if (taste.maturity < PROGRESSIVE_SHELF_REORDER_THRESHOLD || curated.size <= 2) {
            return curated
        }

        val recent = curated.filter { it.title.trim().lowercase(Locale.ROOT) == RECENT_TITLE_LOWER }
        val rest = curated.filterNot { it.title.trim().lowercase(Locale.ROOT) == RECENT_TITLE_LOWER }

        val reordered = rest.withIndex()
            .sortedByDescending { (idx, shelf) ->
                shelfPriority(shelf, originalIndex = idx, taste = taste)
            }
            .map { it.value }

        return recent + reordered
    }

    private fun rankItemsByTaste(
        items: List<ShelfItem>,
        shelfTitle: String,
        taste: TasteProfile,
    ): List<ShelfItem> {
        val shelfBonus = if (matchesGenreOrSearch(shelfTitle, taste)) 0.6 else 0.0
        val discoveryShelf = isDiscoveryShelf(shelfTitle)
        return items.withIndex()
            .sortedByDescending { (idx, item) ->
                val tasteScore = scoreItem(item, taste, discoveryShelf, shelfBonus) * taste.maturity
                // Blend taste score with original server rank so clean recommendations still surface progressively.
                tasteScore - (idx * 0.015 * (1.0 - 0.35 * taste.maturity))
            }
            .map { it.value }
    }

    private fun scoreItem(
        item: ShelfItem,
        taste: TasteProfile,
        discoveryShelf: Boolean,
        shelfBonus: Double,
    ): Double {
        var score = shelfBonus
        if (item.browseId != null && item.browseId in taste.artistBrowseIds) {
            score += 3.0
        }
        val artistMatch = bestArtistWeight(item.subtitle, taste)
            .coerceAtLeast(bestArtistWeight(item.title, taste) * 0.7)
        score += artistMatch.coerceAtMost(8.0) * 1.8

        if (item.videoId != null && item.videoId in taste.likedVideoIds) {
            score += 1.6
        }
        if (matchesGenreOrSearch(item.title, taste) || matchesGenreOrSearch(item.subtitle, taste)) {
            score += 1.3
        }
        // On discovery shelves (e.g. New releases / Explore), slightly prefer tracks not just re-played.
        if (discoveryShelf && artistMatch > 0.0 && item.videoId != null && item.videoId !in taste.recentVideoIds) {
            score += 0.9
        }
        return score
    }

    private fun shelfPriority(
        shelf: HomeShelf,
        originalIndex: Int,
        taste: TasteProfile,
    ): Double {
        val key = shelf.title.trim().lowercase(Locale.ROOT)
        val topScores = shelf.items.take(8).map { scoreItem(it, taste, isDiscoveryShelf(shelf.title), 0.0) }
        val avgAffinity = if (topScores.isEmpty()) 0.0 else topScores.average()
        val hasPersonalTitle = PERSONAL_SHELF_KEYWORDS.any { key.contains(it) }
        val isGenericGlobal = GENERIC_GLOBAL_SHELF_KEYWORDS.any { key.contains(it) }

        val editorialWeight = when {
            hasPersonalTitle -> 3.0
            isGenericGlobal -> -2.2
            else -> 0.4
        }
        val orderPreserve = -originalIndex * 0.12
        return orderPreserve + (avgAffinity * 2.2 + editorialWeight) * taste.maturity
    }

    private fun bestArtistWeight(rawText: String, taste: TasteProfile): Double {
        if (rawText.isBlank() || taste.artistWeights.isEmpty()) return 0.0
        var best = taste.artistWeights[normalizedArtistName(rawText)] ?: 0.0
        for (part in splitArtists(rawText)) {
            val w = taste.artistWeights[normalizedArtistName(part)] ?: 0.0
            if (w > best) best = w
        }
        return best
    }

    private fun matchesGenreOrSearch(rawText: String, taste: TasteProfile): Boolean {
        if (rawText.isBlank()) return false
        val norm = normalizedArtistName(rawText)
        if (norm.isEmpty()) return false
        return taste.genreKeywords.any { norm.contains(it) } ||
            taste.searchTerms.any { term -> norm.contains(term) }
    }

    private fun splitArtists(raw: String): List<String> =
        raw.split(ARTIST_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.length >= 2 }

    private fun isPersonalHistoryShelf(titleKey: String): Boolean =
        titleKey == RECENT_TITLE_LOWER || titleKey.contains("listen again")

    private fun isDiscoveryShelf(title: String): Boolean {
        val key = title.lowercase(Locale.ROOT)
        return key.contains("new release") ||
            key.contains("discover") ||
            key.contains("explore") ||
            key.contains("trending")
    }

    private const val RECENT_TITLE_LOWER = "recently played"
    private const val HISTORY_WINDOW = 45
    private const val MATURITY_TARGET = 40f
    private const val PROGRESSIVE_SHELF_REORDER_THRESHOLD = 0.15f

    private val ARTIST_SPLIT_REGEX = Regex("""\s*(?:·|•|,|&|\bfeat\.?\b|\bft\.?\b|\bwith\b|\bx\b)\s*""", RegexOption.IGNORE_CASE)

    private val PERSONAL_SHELF_KEYWORDS = listOf(
        "listen again",
        "quick picks",
        "mixed for you",
        "forgotten",
        "from your library",
        "because you",
        "recommended for you",
        "your shows",
    )

    private val GENERIC_GLOBAL_SHELF_KEYWORDS = listOf(
        "trending",
        "top charts",
        "charts",
        "viral",
        "moods and genres",
    )

    /** Word-boundary rules matching AI-slop music and utility dumps without hitting normal titles. */
    private val AI_PATTERNS = listOf(
        // Bracketed or parenthetical AI markers: "(AI)", "[AI Cover]", "(AI Generated)"
        Regex("""[\(\[\{][^\)\]\}]*\bai\b[^\)\]\}]*[\)\]\}]"""),
        // Direct AI music terms with boundaries
        Regex("""\bai[- ]+(generated|cover|covers|version|music|song|songs|track|tracks|artist|artists|singer|voice|vocal|vocals|remix|mashup|soundtrack|lofi|beats?)\b"""),
        Regex("""\b(made|created|generated|powered|written|composed|sung)\s+(by|with|via|using)\s+ai\b"""),
        Regex("""\b(100%|fully|all)\s+ai\b"""),
        Regex("""\broyalty[- ]free\s+ai\b"""),
        // Known AI music generation platforms / generator credits
        Regex("""\b(suno(\s+ai|\.com)?|udio(\s+ai|\.com)?|riffusion|boomy|mubert|soundraw|beatoven(\.ai)?|musicgen|audiocraft|stable\s+audio|voicify|kits\.ai|loudly\s+ai|aiva\s+ai)\b"""),
        // Synthetic / ambient clickbait spam farms
        Regex("""\b(10\s*hours?|8\s*hours?|12\s*hours?)\b"""),
        Regex("""\b(binaural\s+beats|solfeggio(\s+frequenc(y|ies))?|(deep\s+)?(sleep|healing|manifestation|meditation|focus)\s+frequenc(y|ies)|brainwave\s+(music|beats)|white\s+noise|brown\s+noise|pink\s+noise)\b"""),
    )
}
