package com.example.engine

/**
 * Thin wrapper kept for existing call sites. All real logic lives in [SongClassifier]
 * so the whole app agrees on a song's language.
 */
object ScriptLanguageDetector {

    enum class ScriptType(val displayName: String, val tag: String) {
        PUNJABI("Punjabi", "PUNJABI"),
        HINDI("Hindi", "HINDI"),
        MARATHI("Marathi", "MARATHI"),
        DEVOTIONAL("Devotional", "DEVOTIONAL"),
        ENGLISH_OTHER("English / Other", "ENGLISH_OTHER")
    }

    fun detectScript(
        title: String,
        artist: String,
        album: String = "",
        genre: String = "",
        path: String? = null
    ): ScriptType {
        val r = SongClassifier.classify(title, artist, album, genre, path)
        if (r.isDevotional) return ScriptType.DEVOTIONAL
        return when (r.language) {
            SongClassifier.Language.PUNJABI -> ScriptType.PUNJABI
            SongClassifier.Language.HINDI -> ScriptType.HINDI
            SongClassifier.Language.MARATHI -> ScriptType.MARATHI
            SongClassifier.Language.OTHER -> ScriptType.ENGLISH_OTHER
        }
    }
}
