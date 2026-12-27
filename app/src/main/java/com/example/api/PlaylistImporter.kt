package com.example.api

import com.example.data.SongEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Imports a public playlist / album link from another music app. */
object PlaylistImporter {

    enum class Source(val label: String) { YOUTUBE_MUSIC("YouTube Music"), JIOSAAVN("JioSaavn") }

    data class Imported(val name: String, val songs: List<SongEntity>)

    suspend fun import(source: Source, link: String): Imported = withContext(Dispatchers.IO) {
        val url = link.trim()
        when (source) {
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
}
