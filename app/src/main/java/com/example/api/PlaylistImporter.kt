package com.example.api

import com.example.data.SongEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

/** Imports a public playlist / album link from another music app. */
object PlaylistImporter {

    enum class Source(val label: String) { YOUTUBE_MUSIC("YouTube Music"), JIOSAAVN("JioSaavn"), SPOTIFY("Spotify") }

    data class Imported(val name: String, val songs: List<SongEntity>)

    suspend fun import(source: Source, link: String): Imported = withContext(Dispatchers.IO) {
        val url = link.trim()
        when (source) {
            Source.SPOTIFY -> importSpotify(url)
            Source.YOUTUBE_MUSIC -> {
                val (name, songs) = StreamingApiClient.playlistSongs(url)
                Imported(name, songs)
            }
            Source.JIOSAAVN -> {
                val api = JioSaavnApiClient.api
                val isAlbum = url.contains("/album/")
                val data = if (isAlbum) api.getAlbumByLink(url).body()?.data
                else api.getPlaylistByLink(url, 0, 100).body()?.data
                val songs = (data?.songs ?: emptyList()).map { JioSaavnApiClient.mapToSongEntity(it) }
                Imported(data?.name ?: "JioSaavn playlist", songs)
            }
        }
    }

    private val http = okhttp3.OkHttpClient()

    private fun findTrackList(o: Any?): org.json.JSONArray? {
        when (o) {
            is org.json.JSONObject -> {
                o.optJSONArray("trackList")?.let { return it }
                val it = o.keys()
                while (it.hasNext()) findTrackList(o.opt(it.next()))?.let { r -> return r }
            }
            is org.json.JSONArray -> for (i in 0 until o.length()) findTrackList(o.opt(i))?.let { return it }
        }
        return null
    }

    private fun words(t: String) = t.lowercase().replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
        .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.toSet()

    /** Reads a public Spotify playlist/album link (no sign-in) and matches every track to a playable online song. */
    private suspend fun importSpotify(link: String): Imported {
        val m = Regex("open\\.spotify\\.com/(?:intl-[a-z]+/)?(playlist|album)/([A-Za-z0-9]+)").find(link)
            ?: throw IllegalArgumentException("not a Spotify playlist/album link")
        val (kind, id) = m.destructured
        val req = okhttp3.Request.Builder().url("https://open.spotify.com/embed/$kind/$id")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/122 Mobile Safari/537.36").build()
        val html = http.newCall(req).execute().use { it.body?.string() ?: "" }
        val json = Regex("<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)
            ?: throw IllegalStateException("Spotify page unreadable")
        val root = org.json.JSONObject(json)
        val list = findTrackList(root) ?: throw IllegalStateException("no tracks found (is the playlist public?)")
        val name = Regex("\"name\":\"([^\"]+)\"").find(json)?.groupValues?.get(1) ?: "Spotify playlist"
        val wanted = (0 until list.length()).mapNotNull {
            val t = list.optJSONObject(it) ?: return@mapNotNull null
            val title = t.optString("title"); if (title.isBlank()) null else title to t.optString("subtitle")
        }
        val out = arrayOfNulls<SongEntity>(wanted.size)
        kotlinx.coroutines.coroutineScope scope@{
            wanted.withIndex().chunked(6).forEach { chunk ->
                chunk.map { (i, ta) ->
                    this@scope.async(Dispatchers.IO) {
                        val (title, artist) = ta
                        val q = "$title $artist".trim()
                        val tw = words(title)
                        val cands = try {
                            JioSaavnApiClient.api.searchSongs(q, page = 1, limit = 6, languages = "punjabi,hindi,marathi,english")
                                .body()?.data?.results?.map { JioSaavnApiClient.mapToSongEntity(it) } ?: emptyList()
                        } catch (e: Exception) { emptyList() }
                        var best = cands.maxByOrNull { c -> words(c.title).intersect(tw).size.toDouble() / (tw.size.coerceAtLeast(1)) }
                        if (best == null || words(best.title).intersect(tw).isEmpty()) {
                            best = try { StreamingApiClient.searchSongs(q).firstOrNull() } catch (e: Exception) { null }
                        }
                        out[i] = best
                    }
                }.forEach { it.await() }
            }
        }
        return Imported(name, out.filterNotNull().distinctBy { it.id })
    }
}
