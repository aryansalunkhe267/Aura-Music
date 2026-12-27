package com.example.api

import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class LrcResult(
    val syncedLyrics: String?,
    val plainLyrics: String?,
    val trackName: String? = null,
    val artistName: String? = null
)

/**
 * Client for LRCLIB (https://lrclib.net) - free, open-source, community-driven
 * synchronized lyrics database. Eliminates flawed YouTube ASR captions ([sangeet]/[hansi]).
 */
object LrclibApiClient {

    private const val TAG = "LrclibApiClient"
    private const val BASE_URL = "https://lrclib.net/api"

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun fetchLyrics(
        title: String,
        artist: String,
        durationSeconds: Long? = null
    ): LrcResult? = withContext(Dispatchers.IO) {
        val cleanTitle = cleanSearchTitle(title)
        val cleanArtist = cleanSearchArtist(artist)

        if (cleanTitle.isBlank()) return@withContext null

        // Which script should the lyrics be in? Hindi -> Devanagari, Punjabi -> Gurmukhi (like Apple Music)
        val lang = try {
            com.example.engine.SongClassifier.classify(title, cleanArtist, "", "", null).language
        } catch (e: Exception) { null }
        val wantDevanagari = lang == com.example.engine.SongClassifier.Language.HINDI ||
            lang == com.example.engine.SongClassifier.Language.MARATHI
        val wantGurmukhi = lang == com.example.engine.SongClassifier.Language.PUNJABI

        fun scriptScore(text: String): Int {
            val sample = text.take(600)
            val letters = sample.count { it.isLetter() }.coerceAtLeast(1)
            val dev = sample.count { it.code in 0x0900..0x097F }
            val gur = sample.count { it.code in 0x0A00..0x0A7F }
            val arabic = sample.count { it.code in 0x0600..0x06FF }
            return when {
                wantDevanagari -> (dev * 100 / letters) - (arabic * 100 / letters) / 2
                wantGurmukhi -> (gur * 100 / letters) - (arabic * 100 / letters) / 2
                else -> 0
            }
        }

        val candidates = mutableListOf<LrcResult>()
        val headers = "PulseMusic/2.0 (Android; OpenSource Music Player)"
        fun readArray(url: String): JSONArray? = try {
            httpClient.newCall(Request.Builder().url(url).header("User-Agent", headers).build()).execute().use { r ->
                if (r.isSuccessful) r.body?.string()?.takeIf { it.isNotBlank() }?.let { JSONArray(it) } else null
            }
        } catch (e: Exception) { null }

        fun add(o: JSONObject) {
            val synced = o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
            val plain = o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
            if (synced == null && plain == null) return
            if (durationSeconds != null && durationSeconds > 10) {
                val d = o.optDouble("duration", 0.0)
                if (d > 0 && kotlin.math.abs(d - durationSeconds) > 8) return // different version of the song
            }
            candidates += LrcResult(synced, plain, o.optString("trackName"), o.optString("artistName"))
        }

        // 1. Exact lookup
        try {
            var url = "$BASE_URL/get?artist_name=${Uri.encode(cleanArtist)}&track_name=${Uri.encode(cleanTitle)}"
            if (durationSeconds != null && durationSeconds > 10) url += "&duration=$durationSeconds"
            httpClient.newCall(Request.Builder().url(url).header("User-Agent", headers).build()).execute().use { r ->
                if (r.isSuccessful) r.body?.string()?.takeIf { it.isNotBlank() }?.let { add(JSONObject(it)) }
            }
        } catch (e: Exception) { Log.d(TAG, "Direct get failed: ${e.message}") }

        // 2. Search - collect several versions, then pick the best script / best synced one
        val q1 = if (cleanArtist.isNotBlank() && !cleanArtist.equals("Unknown Artist", true)) "$cleanTitle $cleanArtist" else cleanTitle
        readArray("$BASE_URL/search?q=${Uri.encode(q1)}")?.let { arr -> for (i in 0 until minOf(arr.length(), 15)) add(arr.getJSONObject(i)) }
        if (candidates.none { scriptScore((it.syncedLyrics ?: it.plainLyrics) ?: "") > 20 } && (wantDevanagari || wantGurmukhi)) {
            readArray("$BASE_URL/search?track_name=${Uri.encode(cleanTitle)}")?.let { arr -> for (i in 0 until minOf(arr.length(), 15)) add(arr.getJSONObject(i)) }
        }

        val best = candidates.maxWithOrNull(compareBy<LrcResult>(
            { scriptScore((it.syncedLyrics ?: it.plainLyrics) ?: "") },
            { if (it.syncedLyrics != null) 1 else 0 }
        ))
        if (best != null) {
            return@withContext if (wantDevanagari || wantGurmukhi || lang == com.example.engine.SongClassifier.Language.OTHER && false) {
                // Some uploads interleave an English translation under every line - keep only the original
                best.copy(
                    syncedLyrics = best.syncedLyrics?.let { dropEnglishTranslations(it) },
                    plainLyrics = best.plainLyrics?.let { dropEnglishTranslations(it) }
                )
            } else best
        }

        return@withContext null
    }

    private val ENGLISH_WORDS = setOf(
        "the","a","an","and","or","but","is","are","was","were","be","been","i","you","he","she","it","we","they","me","my","your",
        "his","her","our","their","this","that","these","those","of","to","in","on","at","for","with","from","by","as","not","no",
        "do","does","did","will","would","can","could","have","has","had","what","who","whom","whose","why","how","when","where",
        "all","every","one","only","just","like","love","heart","eyes","night","day","say","says","tell","see","sees","whoever",
        "asks","this","there","here","if","so","then","than","too","very","my","mine","us","them","him","its","into","up","down",
        "out","over","again","never","always","still","even","more","most","some","any","many","much","let","come","go","take","give"
    )

    /** Removes lines that are plain English (translation lines) from a Hindi / Punjabi lyric file. */
    private fun dropEnglishTranslations(lrc: String): String {
        val tsPrefix = Regex("^(\\[[0-9:.]+\\]\\s*)+")
        val kept = lrc.lines().filter { raw ->
            val text = raw.replace(tsPrefix, "").trim()
            if (text.isBlank()) return@filter true
            val tokens = text.lowercase().split(Regex("[^a-z']+")).filter { it.isNotBlank() }
            if (tokens.size < 3 || text.any { it.code > 0x024F }) return@filter true
            val hits = tokens.count { it in ENGLISH_WORDS }
            hits.toDouble() / tokens.size < 0.45
        }
        return kept.joinToString("\n")
    }

    private fun cleanSearchTitle(title: String): String {
        return title
            .replace(Regex("\\[.*?\\]"), "")
            .replace(Regex("\\(Official.*?\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\(Music Video.*?\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\(Audio.*?\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\(Lyric Video.*?\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\(Visualizer.*?\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\(Full Song.*?\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\(Remastered.*?\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("ft\\..*|feat\\..*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\|.*"), "")
            .replace(Regex(" - .*"), "")
            .trim()
    }

    private fun cleanSearchArtist(artist: String): String {
        return artist
            .replace(Regex(" - Topic$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("VEVO$", RegexOption.IGNORE_CASE), "")
            .trim()
    }
}
