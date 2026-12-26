package com.example.api

import com.example.data.SongEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class ArtistInfo(val name: String, val imageUrl: String?)

/** Long, merged search results (JioSaavn first - clean metadata - then YouTube) plus artist lookups. */
object ExploreSearch {

    private val artistCache = ConcurrentHashMap<String, ArtistInfo>()

    private fun norm(t: String) = t.lowercase().filter { it.isLetterOrDigit() }

    suspend fun songs(query: String): List<SongEntity> = coroutineScope {
        val yt = async(Dispatchers.IO) { try { StreamingApiClient.searchSongs(query) } catch (e: Exception) { emptyList() } }
        val js = async(Dispatchers.IO) {
            val out = mutableListOf<SongEntity>()
            for (page in 1..3) {
                try {
                    val r = JioSaavnApiClient.api.searchSongs(query, page = page, limit = 40, languages = "punjabi,hindi,marathi,english")
                    val items = r.body()?.data?.results ?: emptyList()
                    if (items.isEmpty()) break
                    out += items.map { JioSaavnApiClient.mapToSongEntity(it) }
                } catch (e: Exception) { break }
            }
            out
        }
        val seen = HashSet<String>()
        val merged = mutableListOf<SongEntity>()
        for (song in js.await() + yt.await()) {
            if (song.streamUrl.isNullOrBlank() && song.contentUri.isBlank()) continue
            if (seen.add(norm(song.title) + "|" + norm(song.artist).take(6))) merged += song
        }
        merged
    }

    suspend fun artist(name: String): ArtistInfo? = withContext(Dispatchers.IO) {
        val key = name.lowercase().trim()
        artistCache[key]?.let { return@withContext it }
        try {
            val list = JioSaavnApiClient.api.searchArtists(name, limit = 5).body()?.data?.results ?: emptyList()
            val hit = list.firstOrNull { norm(it.name ?: "") == norm(name) }
                ?: list.firstOrNull { norm(it.name ?: "").contains(norm(name)) || norm(name).contains(norm(it.name ?: "x")) }
            if (hit?.name != null) {
                val img = hit.image?.firstOrNull { it.quality == "500x500" }?.url ?: hit.image?.lastOrNull()?.url
                val info = ArtistInfo(hit.name, img)
                artistCache[key] = info
                info
            } else null
        } catch (e: Exception) { null }
    }

    suspend fun artistSongs(name: String): List<SongEntity> = coroutineScope {
        val a = async { songs(name) }
        val b = async { songs("$name top songs") }
        val all = (a.await() + b.await())
        val n = norm(name)
        val mine = all.filter { norm(it.artist).contains(n) || norm(it.title).contains(n) }
        val chosen = if (mine.size >= 5) mine else all
        val seen = HashSet<Long>()
        chosen.filter { seen.add(it.id) }
    }
}
