package com.example.api

import android.content.Context
import android.util.Log
import com.example.data.OnlineMusicCatalog
import com.example.data.SongEntity
import com.example.network.NewPipeDownloader
import com.example.utils.CaptionToLrcConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class DirectStreamResult(
    val streamUrl: String,
    val coverArtUrl: String? = null,
    val lrcLyrics: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val durationMs: Long? = null
)

/**
 * Direct In-App Media Extractor powered by NewPipeExtractor.
 * Entirely eliminates external Piped API dependencies. Performs local,
 * high-performance extraction of YouTube m4a/AAC audio streams and synchronized captions.
 */
object StreamingApiClient {

    private const val TAG = "StreamingApiClient"
    private val isInitialized = AtomicBoolean(false)

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun init(context: Context? = null) {
        if (isInitialized.compareAndSet(false, true)) {
            try {
                NewPipe.init(NewPipeDownloader(okHttpClient))
                Log.i(TAG, "NewPipeExtractor initialized successfully with native downloader")
            } catch (e: Exception) {
                Log.e(TAG, "Failed initializing NewPipe: ${e.message}", e)
            }
        }
    }

    private fun ensureInit() {
        if (!isInitialized.get()) {
            init(null)
        }
    }

    /**
     * Extracts YouTube video ID from a URL or URI (e.g. piped://id, youtube://id, https://youtube.com/watch?v=id).
     */
    fun extractStreamId(urlOrId: String): String {
        return when {
            urlOrId.contains("v=") -> urlOrId.substringAfter("v=").substringBefore("&")
            urlOrId.contains("/watch/") -> urlOrId.substringAfter("/watch/").substringBefore("?")
            urlOrId.startsWith("/watch?v=") -> urlOrId.removePrefix("/watch?v=")
            urlOrId.startsWith("piped://") -> urlOrId.removePrefix("piped://")
            urlOrId.startsWith("youtube://") -> urlOrId.removePrefix("youtube://")
            urlOrId.startsWith("https://youtu.be/") -> urlOrId.removePrefix("https://youtu.be/").substringBefore("?")
            urlOrId.startsWith("/") -> urlOrId.removePrefix("/")
            else -> urlOrId
        }
    }

    fun toFullWatchUrl(urlOrId: String): String {
        val id = extractStreamId(urlOrId)
        return "https://www.youtube.com/watch?v=$id"
    }

    /**
     * Searches YouTube natively using NewPipeExtractor without any external Piped instances.
     * Enhances search relevance by appending "song" or "audio" under the hood and
     * explicitly filtering out results longer than 10 minutes (600s).
     */
    suspend fun searchSongs(query: String): List<SongEntity> = withContext(Dispatchers.IO) {
        ensureInit()
        val results = mutableListOf<SongEntity>()
        try {
            val qLower = query.lowercase().trim()
            val sanitizedQuery = if (
                !qLower.contains("song") && !qLower.contains("audio") &&
                !qLower.contains("music") && !qLower.contains("track")
            ) {
                "${query.trim()} song"
            } else {
                query.trim()
            }

            val searchExtractor = ServiceList.YouTube.getSearchExtractor(sanitizedQuery)
            searchExtractor.fetchPage()

            val items = mutableListOf<org.schabi.newpipe.extractor.InfoItem>()
            var page: org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage<org.schabi.newpipe.extractor.InfoItem>? = searchExtractor.initialPage
            items.addAll(page?.items ?: emptyList())
            var extra = 0
            while (extra < 4 && page != null && page.hasNextPage()) {
                page = try { searchExtractor.getPage(page.nextPage) } catch (e: Exception) { null }
                if (page != null) items.addAll(page.items)
                extra++
            }
            for (item in items) {
                if (item is StreamInfoItem) {
                    val durSec = if (item.duration > 0) item.duration else 180L
                    // Explicitly filter out raw podcasts/videos longer than 10 minutes (600s) or shorter than 20s
                    if (durSec > 600L || (item.duration > 0 && durSec < 20L)) {
                        continue
                    }

                    val rawName = item.name ?: ""
                    if (isNonOfficialUpload(rawName)) continue

                    val videoId = extractStreamId(item.url)
                    val numericId = (videoId.hashCode().toLong() and 0x7FFFFFFF) + 6_000_000L
                    val bestThumb = item.thumbnails.maxByOrNull { it.width }?.url
                        ?: item.thumbnails.firstOrNull()?.url

                    results.add(
                        SongEntity(
                            id = numericId,
                            title = cleanOnlineTitle(rawName).ifBlank { "Unknown Track" },
                            artist = (item.uploaderName ?: "Unknown Artist").replace(Regex("(?i)\\s*-\\s*topic$"), ""),
                            album = "Online Stream",
                            durationMs = durSec * 1000L,
                            contentUri = "youtube://$videoId",
                            streamUrl = null, // Extracted on demand
                            albumArtUri = bestThumb,
                            coverArtUrl = bestThumb,
                            sourceType = "ONLINE",
                            isDownloaded = false,
                            downloadProgress = 0,
                            languageScript = inferLanguage(item.name ?: "", item.uploaderName ?: ""),
                            genre = "Direct Stream"
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "NewPipeExtractor native search failed for '$query': ${e.message}", e)
        }
        return@withContext results
    }

    /** Reads a public YouTube / YouTube Music playlist link. Returns (playlist name, songs). */
    suspend fun playlistSongs(url: String): Pair<String, List<SongEntity>> = withContext(Dispatchers.IO) {
        ensureInit()
        val out = mutableListOf<SongEntity>()
        val clean = url.trim().replace("music.youtube.com", "www.youtube.com")
        val extractor = ServiceList.YouTube.getPlaylistExtractor(clean)
        extractor.fetchPage()
        val name = extractor.name ?: "YouTube playlist"
        val items = mutableListOf<org.schabi.newpipe.extractor.InfoItem>()
        var page: org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage<StreamInfoItem>? = extractor.initialPage
        items.addAll(page?.items ?: emptyList())
        var extra = 0
        while (extra < 8 && page != null && page.hasNextPage()) {
            page = try { extractor.getPage(page.nextPage) } catch (e: Exception) { null }
            if (page != null) items.addAll(page.items)
            extra++
        }
        for (item in items) {
            if (item !is StreamInfoItem) continue
            val durSec = if (item.duration > 0) item.duration else 180L
            if (durSec > 900L) continue
            val videoId = extractStreamId(item.url)
            val numericId = (videoId.hashCode().toLong() and 0x7FFFFFFF) + 6_000_000L
            val thumb = item.thumbnails.maxByOrNull { it.width }?.url ?: item.thumbnails.firstOrNull()?.url
            out.add(
                SongEntity(
                    id = numericId,
                    title = cleanOnlineTitle(item.name ?: "").ifBlank { "Unknown Track" },
                    artist = (item.uploaderName ?: "Unknown Artist").replace(Regex("(?i)\\s*-\\s*topic$"), ""),
                    album = "Online Stream",
                    durationMs = durSec * 1000L,
                    contentUri = "youtube://$videoId",
                    streamUrl = null,
                    albumArtUri = thumb,
                    coverArtUrl = thumb,
                    sourceType = "ONLINE",
                    isDownloaded = false,
                    downloadProgress = 0,
                    languageScript = inferLanguage(item.name ?: "", item.uploaderName ?: ""),
                    genre = "Direct Stream"
                )
            )
        }
        Pair(name, out)
    }

    /** Playlists, mashups, jukeboxes, "1 hour" loops and similar uploads are not real single songs. */
    private val NON_OFFICIAL = Regex(
        "(?i)(playlist|mashup|jukebox|non[- ]?stop|nonstop|compilation|full album|\\b\\d+\\s*(hours?|hrs?)\\b|" +
            "best of|top \\d+|mix\\b|lofi mix|slowed|sped up|8d audio|reaction|status video|whatsapp status|" +
            "ringtone|karaoke|cover by|tutorial|how to)"
    )

    private fun isNonOfficialUpload(title: String): Boolean = NON_OFFICIAL.containsMatchIn(title)

    /** "Ashke (Official Music Video)" -> "Ashke", "Tera Fitoor Lyrical Video" -> "Tera Fitoor". */
    private val TITLE_NOISE = Regex(
        "(?i)\\s*[\\(\\[]\\s*(official\\s*)?(music\\s*)?(lyrical\\s*|lyric\\s*)?(video|audio|visualizer|full\\s*video|full\\s*song|hd|4k|8k)[^\\)\\]]*[\\)\\]]" +
            "|\\s*\\|.*$|\\s*[-–]\\s*(official|lyrical|lyric)\\s*(music\\s*)?(video|audio)?.*$" +
            "|\\s+(official|lyrical|lyric)\\s+(music\\s+)?(video|audio)\\b.*$"
    )

    private fun cleanOnlineTitle(raw: String): String = raw.replace(TITLE_NOISE, "").trim()

    suspend fun fetchTrendingPunjabiCharts(): List<SongEntity> = searchSongs("trending punjabi songs")
    suspend fun fetchTrendingHindiCharts(): List<SongEntity> = searchSongs("trending hindi bollywood songs")
    suspend fun fetchTrendingMarathiCharts(): List<SongEntity> = searchSongs("trending marathi songs")

    private fun inferLanguage(title: String, artist: String): String {
        val r = com.example.engine.SongClassifier.classify(title, artist)
        if (r.isDevotional) return "DEVOTIONAL"
        return when (r.language) {
            com.example.engine.SongClassifier.Language.PUNJABI -> "PUNJABI"
            com.example.engine.SongClassifier.Language.MARATHI -> "MARATHI"
            else -> "HINDI"
        }
    }

    private fun norm(t: String) = t.lowercase().filter { it.isLetterOrDigit() }

    /**
     * A second source for the same song (JioSaavn). Used when the YouTube stream is slow, blocked (HTTP 403)
     * or does not play, so a song rarely fails completely.
     */
    suspend fun findAlternativeStream(title: String, artist: String): DirectStreamResult? = withContext(Dispatchers.IO) {
        try {
            val want = norm(title)
            if (want.length < 2) return@withContext null
            val results = JioSaavnApiClient.api.searchSongs("$title $artist".trim(), limit = 6)
                .body()?.data?.results ?: return@withContext null
            val match = results.map { JioSaavnApiClient.mapToSongEntity(it) }.firstOrNull {
                val n = norm(it.title)
                !it.streamUrl.isNullOrBlank() && n.length >= 2 && (n.contains(want) || want.contains(n))
            } ?: return@withContext null
            DirectStreamResult(
                streamUrl = match.streamUrl!!,
                coverArtUrl = match.coverArtUrl,
                title = match.title,
                artist = match.artist,
                durationMs = match.durationMs
            )
        } catch (e: Exception) {
            Log.w(TAG, "Alternative stream lookup failed: ${e.message}")
            null
        }
    }

    /**
     * Extracts direct playable high-quality M4A/AAC audio stream and synchronized .lrc lyrics.
     */
    suspend fun extractDirectStream(songOrUrl: String, fallbackTitle: String = "", fallbackArtist: String = ""): DirectStreamResult? = withContext(Dispatchers.IO) {
        ensureInit()
        try {
            val watchUrl = toFullWatchUrl(songOrUrl)
            val streamInfo = StreamInfo.getInfo(ServiceList.YouTube, watchUrl)

            // Strictly filter and prioritize high-quality audio/mp4 (M4A) streams
            val audioStreams = streamInfo.audioStreams ?: emptyList()
            val m4aStream = audioStreams.filter { audio ->
                audio.format == MediaFormat.M4A ||
                        audio.format?.name.equals("M4A", ignoreCase = true) ||
                        audio.codec?.contains("mp4a", ignoreCase = true) == true ||
                        audio.codec?.contains("aac", ignoreCase = true) == true
            }.maxByOrNull { it.averageBitrate } ?: audioStreams.maxByOrNull { it.averageBitrate }

            val directUrl = m4aStream?.content
            if (directUrl.isNullOrBlank()) {
                Log.w(TAG, "No valid audio stream extracted for $watchUrl")
                return@withContext null
            }

            val bestThumb = streamInfo.thumbnails.maxByOrNull { it.width }?.url
                ?: streamInfo.thumbnails.firstOrNull()?.url

            // Lyrics are fetched later in the background so playback starts as soon as the stream is known
            val extractedLrc: String? = null

            return@withContext DirectStreamResult(
                streamUrl = directUrl,
                coverArtUrl = bestThumb,
                lrcLyrics = extractedLrc,
                title = streamInfo.name,
                artist = streamInfo.uploaderName,
                durationMs = (streamInfo.duration * 1000L).takeIf { it > 0 }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Direct audio extraction failed for '$songOrUrl': ${e.message}", e)
            return@withContext null
        }
    }
}
