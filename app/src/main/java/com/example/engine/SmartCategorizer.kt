package com.example.engine

import java.util.regex.Pattern

/**
 * Intelligent classifier for Indic and Indian music genres.
 * Categorizes tracks into:
 * - Punjabi
 * - Hindi
 * - Marathi
 * - Bollywood
 * - 90s Hindi
 * - Devotional
 *
 * Utilizes Unicode codepoint ranges (Gurmukhi \u0A00-\u0A7F, Devanagari \u0900-\u097F)
 * and comprehensive tag/artist/title keyword regex matching.
 */
object SmartCategorizer {

    enum class Category(val displayName: String, val tag: String) {
        ALL("All", "ALL"),
        PUNJABI("Punjabi", "PUNJABI"),
        HINDI("Hindi", "HINDI"),
        MARATHI("Marathi", "MARATHI"),
        BOLLYWOOD("Bollywood", "BOLLYWOOD"),
        NINETIES_HINDI("90s Hindi", "NINETIES_HINDI"),
        DEVOTIONAL("Devotional", "DEVOTIONAL")
    }

    // 90s Hindi golden-era artists (only used once a song is known to be Hindi)
    private val NINETIES_KEYWORDS = Regex(
        """(?i)\b(90s|1990s|nineties|kumar sanu|alka yagnik|udit narayan|anu malik|nadeem shravan|jatin lalit|kavita krishnamurthy|sadhana sargam|abhijeet|bappi lahiri|lata mangeshkar|kishore kumar|mohd rafi|mohammed rafi|mukesh)\b"""
    )

    private val BOLLYWOOD_KEYWORDS = Regex(
        """(?i)\b(bollywood|soundtrack|filmi|original motion picture|ost)\b"""
    )

    fun classify(song: com.example.data.SongEntity): Category =
        classify(song.title, song.artist, song.album, song.genre ?: "", song.dataPath ?: song.localPath)

    /**
     * Maps the single [SongClassifier] result onto a library category.
     * Devotional songs are their own category and never appear in language lists.
     */
    fun classify(
        title: String,
        artist: String,
        album: String,
        genre: String = "",
        path: String? = null
    ): Category {
        val r = SongClassifier.classify(title, artist, album, genre, path)
        if (r.isDevotional) return Category.DEVOTIONAL
        return when (r.language) {
            SongClassifier.Language.PUNJABI -> Category.PUNJABI
            SongClassifier.Language.MARATHI -> Category.MARATHI
            SongClassifier.Language.HINDI -> {
                val text = "$title $artist $album $genre"
                when {
                    NINETIES_KEYWORDS.containsMatchIn(text) -> Category.NINETIES_HINDI
                    BOLLYWOOD_KEYWORDS.containsMatchIn(text) -> Category.BOLLYWOOD
                    else -> Category.HINDI
                }
            }
            SongClassifier.Language.OTHER -> Category.ALL
        }
    }

    /**
     * Two songs match when they have the same language (devotional is its own group).
     * Unknown-language songs match anything so the auto-queue never runs dry.
     */
    fun isSameCategory(songA: com.example.data.SongEntity, songB: com.example.data.SongEntity): Boolean {
        val a = SongClassifier.classify(songA)
        val b = SongClassifier.classify(songB)
        if (a.isDevotional != b.isDevotional) return false
        if (a.isDevotional) return true
        if (a.language == SongClassifier.Language.OTHER || b.language == SongClassifier.Language.OTHER) return true
        return a.language == b.language
    }
}
