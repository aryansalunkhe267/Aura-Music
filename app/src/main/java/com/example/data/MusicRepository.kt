package com.example.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.example.engine.AudioMoodClassifier
import com.example.engine.ScriptLanguageDetector
import com.example.engine.SmartCategorizer
import com.example.utils.Id3TagWriter
import com.example.engine.SongClassifier
import com.example.playback.PlaybackManager
import com.example.utils.MetadataSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class MusicRepository(
    private val context: Context,
    private val musicDao: MusicDao
) {
    private val TAG = "MusicRepository"

    val downloadManager = MusicDownloadManager(context, musicDao)
    val enrichmentWorker = com.example.engine.MetadataEnrichmentWorker(context, musicDao)

    // Exposed reactive flows
    val librarySongs: Flow<List<SongEntity>> = musicDao.getLibrarySongs()
    val hiddenVaultSongs: Flow<List<SongEntity>> = musicDao.getHiddenVaultSongs()
    val playlists: Flow<List<PlaylistEntity>> = musicDao.getAllPlaylists()
    val onlineSongs: Flow<List<SongEntity>> = musicDao.getOnlineSongs()
    val favoriteSongs: Flow<List<SongEntity>> = musicDao.getFavoriteSongs()
    val allSongsFlow: Flow<List<SongEntity>> = musicDao.getAllSongsFlow()

    suspend fun toggleFavorite(songId: Long) {
        musicDao.toggleFavorite(songId)
    }

    fun getSongsForPlaylist(playlistId: Long): Flow<List<SongEntity>> =
        musicDao.getSongsForPlaylist(playlistId)

    fun getSongsByScript(script: String): Flow<List<SongEntity>> =
        musicDao.getSongsByScript(script)

    fun getSongsByMood(mood: String): Flow<List<SongEntity>> =
        musicDao.getSongsByMoodFlow(mood)

    suspend fun setSongHidden(songId: Long, isHidden: Boolean) {
        musicDao.setSongHidden(songId, isHidden)
    }

    suspend fun deleteSongPermanently(songId: Long) {
        musicDao.deleteSongById(songId)
    }

    suspend fun updateLyrics(songId: Long, lyrics: String) = withContext(Dispatchers.IO) {
        saveCustomLyrics(songId, lyrics, source = "MANUAL")
    }

    suspend fun createPlaylist(name: String, description: String = "", type: String = "USER"): Long {
        return musicDao.insertPlaylist(
            PlaylistEntity(name = name, description = description, playlistType = type)
        )
    }

    suspend fun getPlaylistById(playlistId: Long): PlaylistEntity? = withContext(Dispatchers.IO) {
        musicDao.getPlaylistById(playlistId)
    }

    suspend fun addSongToPlaylist(playlistId: Long, songId: Long) = withContext(Dispatchers.IO) {
        musicDao.addSongToPlaylist(PlaylistSongCrossRef(playlistId = playlistId, songId = songId))
    }

    /**
     * Scans MediaStore with ZERO CAP (no LIMIT clause) to load the entire offline library.
     * Extracts full UTF-8 metadata and runs offline linguistic & acoustic classifiers.
     */
    suspend fun scanLocalAudioLibrary(): Int = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val audioUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.ALBUM_ID
        )

        // Only query valid music tracks with positive duration
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 5000"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

        val scannedSongs = mutableListOf<SongEntity>()

        try {
            resolver.query(audioUri, projection, selection, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val rawTitle = cursor.getString(titleCol) ?: "Unknown Title"
                    val rawArtist = cursor.getString(artistCol) ?: "Unknown Artist"
                    val rawAlbum = cursor.getString(albumCol) ?: "Unknown Album"
                    val duration = cursor.getLong(durationCol)
                    val dataPath = cursor.getString(dataCol)
                    val dateAdded = cursor.getLong(dateCol)
                    val size = cursor.getLong(sizeCol)
                    val albumId = cursor.getLong(albumIdCol)

                    val cleanTitle = MetadataSanitizer.sanitizeTitle(rawTitle)
                    val cleanArtist = MetadataSanitizer.sanitizeArtist(rawArtist)
                    val cleanAlbum = MetadataSanitizer.sanitizeAlbum(rawAlbum)

                    val contentUri = ContentUris.withAppendedId(audioUri, id).toString()
                    val parsedUri = Uri.parse(contentUri)

                    // 1. Extract embedded picture and ID3 lyrics via MediaMetadataRetriever directly from the local audio file's Uri
                    var extractedArtUri: String? = null
                    var extractedLyrics: String? = null

                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        var sourceLoaded = false
                        try {
                            retriever.setDataSource(context, parsedUri)
                            sourceLoaded = true
                        } catch (_: Exception) {}

                        if (!sourceLoaded) {
                            try {
                                context.contentResolver.openFileDescriptor(parsedUri, "r")?.use { pfd ->
                                    retriever.setDataSource(pfd.fileDescriptor)
                                    sourceLoaded = true
                                }
                            } catch (_: Exception) {}
                        }

                        if (!sourceLoaded && !dataPath.isNullOrBlank()) {
                            try {
                                val f = java.io.File(dataPath)
                                if (f.exists() && f.canRead()) {
                                    retriever.setDataSource(dataPath)
                                    sourceLoaded = true
                                }
                            } catch (_: Exception) {}
                        }

                        if (sourceLoaded) {
                            // Extract embedded picture byte array via MediaMetadataRetriever.embeddedPicture
                            val rawPictureBytes = retriever.embeddedPicture
                            if (rawPictureBytes != null && rawPictureBytes.isNotEmpty()) {
                                val coversDir = java.io.File(context.filesDir, "album_covers").apply { mkdirs() }
                                val coverFile = java.io.File(coversDir, "cover_${id}.jpg")
                                if (!coverFile.exists() || coverFile.length() == 0L) {
                                    coverFile.writeBytes(rawPictureBytes)
                                }
                                extractedArtUri = Uri.fromFile(coverFile).toString()
                            }

                            // Extract embedded ID3 lyrics directly via MediaMetadataRetriever from the audio file's Uri
                            // Key 1000 corresponds to METADATA_KEY_LYRICS in Android's media framework
                            for (key in intArrayOf(1000, 1001, 1002, 1003, 1004, 1005)) {
                                val text = retriever.extractMetadata(key)
                                if (!text.isNullOrBlank()) {
                                    extractedLyrics = text
                                    break
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.d(TAG, "Retriever metadata extraction for $cleanTitle: ${e.message}")
                    } finally {
                        try {
                            retriever.release()
                        } catch (_: Exception) {}
                    }

                    // 2. Fallback to Id3LyricsExtractor for embedded USLT / SYLT frames directly from audio file Uri
                    if (extractedLyrics.isNullOrBlank()) {
                        extractedLyrics = com.example.utils.Id3LyricsExtractor.extractEmbeddedLyrics(context, dataPath, contentUri)
                    }

                    // 3. Fallback to matching local .lrc file in the same directory
                    if (extractedLyrics.isNullOrBlank()) {
                        extractedLyrics = findMatchingLocalLrcFile(dataPath, cleanTitle, cleanArtist)
                    }

                    // 3. Cover art resolution: prefer extracted embedded picture byte array file,
                    // fallback to constructing the correct content://media/external/audio/albumart/{albumId} Uri for Coil
                    val finalAlbumArtUri = if (!extractedArtUri.isNullOrBlank()) {
                        extractedArtUri
                    } else if (albumId > 0) {
                        ContentUris.withAppendedId(
                            Uri.parse("content://media/external/audio/albumart"),
                            albumId
                        ).toString()
                    } else {
                        null
                    }

                    // Script linguistic detection (Devanagari, Gurmukhi, English)
                    val scriptType = ScriptLanguageDetector.detectScript(cleanTitle, cleanArtist, cleanAlbum, "", dataPath)

                    scannedSongs.add(
                        SongEntity(
                            id = id,
                            title = cleanTitle,
                            artist = cleanArtist,
                            album = cleanAlbum,
                            durationMs = duration,
                            contentUri = contentUri,
                            albumArtUri = finalAlbumArtUri,
                            coverArtUrl = finalAlbumArtUri,
                            dataPath = dataPath,
                            dateAdded = dateAdded,
                            size = size,
                            isHiddenFromLibrary = false,
                            languageScript = scriptType.tag,
                            moodProfile = "CHILL",
                            moodScore = 0.5f,
                            lrcLyrics = extractedLyrics,
                            sourceType = "LOCAL",
                            isDownloaded = true,
                            downloadProgress = 100
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error querying MediaStore: ${e.message}", e)
        }

        // Only real songs from phone storage are shown. Remove demo tracks that older
        // versions of the app inserted into the database.
        musicDao.deleteDemoSongs()

        // Fetch existing songs to preserve custom user lyrics and soft-hide states
        val existingSongs = musicDao.getAllSongsUnlimited().associateBy { it.id }
        val overrides = musicDao.getAllSongOverridesDirect().associateBy { it.songId }

        val mergedSongs = scannedSongs.map { scanned ->
            val existing = existingSongs[scanned.id]
            val override = overrides[scanned.id]
            val customLyrics = musicDao.getCustomLyrics(scanned.id)

            val base = if (existing != null) {
                scanned.copy(
                    isHidden = existing.isHidden,
                    isHiddenFromLibrary = existing.isHiddenFromLibrary,
                    isFavorite = existing.isFavorite,
                    coverArtUrl = scanned.coverArtUrl ?: existing.coverArtUrl,
                    albumArtUri = scanned.albumArtUri ?: existing.albumArtUri,
                    syncedLyrics = existing.syncedLyrics ?: scanned.syncedLyrics,
                    lrcLyrics = scanned.lrcLyrics ?: existing.lrcLyrics,
                    verifiedArtist = existing.verifiedArtist ?: scanned.verifiedArtist,
                    genre = existing.genre ?: scanned.genre,
                    moodProfile = existing.moodProfile,
                    moodScore = existing.moodScore
                )
            } else {
                scanned
            }

            // Apply permanent Room DB tag & title metadata overrides and custom lyrics
            base.copy(
                title = override?.customTitle ?: base.title,
                artist = override?.customArtist ?: base.artist,
                album = override?.customAlbum ?: base.album,
                genre = override?.customGenre ?: base.genre,
                lrcLyrics = customLyrics?.lrcLyrics ?: base.lrcLyrics,
                syncedLyrics = customLyrics?.lrcLyrics ?: base.syncedLyrics
            )
        }

        musicDao.insertSongs(mergedSongs)
        ensureAutoGeneratedPlaylists(mergedSongs)

        return@withContext mergedSongs.size
    }

    suspend fun saveSongMetadataOverride(
        songId: Long,
        customTitle: String,
        customArtist: String,
        customAlbum: String,
        customGenre: String? = null
    ) = withContext(Dispatchers.IO) {
        val existing = musicDao.getSongById(songId)
        val audioPath = existing?.dataPath ?: existing?.localPath
        val override = SongOverrideEntity(
            songId = songId,
            audioPath = audioPath,
            customTitle = customTitle.trim(),
            customArtist = customArtist.trim(),
            customAlbum = customAlbum.trim(),
            customGenre = customGenre?.trim()
        )
        musicDao.saveSongOverride(override)

        if (existing != null) {
            val updated = existing.copy(
                title = customTitle.trim(),
                artist = customArtist.trim(),
                album = customAlbum.trim(),
                genre = customGenre?.trim() ?: existing.genre
            )
            musicDao.updateSong(updated)
            PlaybackManager.updateCurrentSongMetadata(updated)
        }
    }

    sealed class TagFileResult {
        /** [embedded] = the tags were written inside the audio file itself (MP3); otherwise only the phone's media index was updated. */
        data class Written(val embedded: Boolean) : TagFileResult()
        data class NeedsAccess(val intentSender: android.content.IntentSender) : TagFileResult()
        object NotSupported : TagFileResult()
        data class Failed(val reason: String) : TagFileResult()
    }

    suspend fun getSong(songId: Long): SongEntity? = withContext(Dispatchers.IO) { musicDao.getSongById(songId) }

    /**
     * Changes the tags of the real file on the phone.
     * - Always updates the phone's media index (title / artist / album / genre) so every music app sees the change.
     * - MP3 files also get the tags written inside the file (existing cover art, track number etc. are kept).
     * Android asks the user once to allow editing files that other apps own.
     */
    suspend fun writeTagsToFile(
        song: SongEntity,
        title: String,
        artist: String,
        album: String,
        genre: String?
    ): TagFileResult = withContext(Dispatchers.IO) {
        val uri = android.net.Uri.parse(song.contentUri)
        if (uri.scheme != "content" || uri.authority != "media") return@withContext TagFileResult.NotSupported
        val resolver = context.contentResolver
        try {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Audio.Media.TITLE, title)
                put(android.provider.MediaStore.Audio.Media.ARTIST, artist)
                put(android.provider.MediaStore.Audio.Media.ALBUM, album)
            }
            resolver.update(uri, values, null, null)
            if (!genre.isNullOrBlank() && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                try {
                    resolver.update(uri, android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Audio.Media.GENRE, genre)
                    }, null, null)
                } catch (e: SecurityException) { throw e }
                catch (_: Exception) {}
            }

            var embedded = false
            if ((resolver.getType(uri) ?: "") == "audio/mpeg") {
                val temp = java.io.File(context.cacheDir, "tagedit_${song.id}.mp3")
                try {
                    resolver.openInputStream(uri)?.use { input -> temp.outputStream().use { input.copyTo(it) } }
                    if (temp.length() > 0 && Id3TagWriter.writeTags(temp, title, artist, album, null, genre)) {
                        resolver.openOutputStream(uri, "wt")?.use { out -> temp.inputStream().use { it.copyTo(out) } }
                        embedded = true
                    }
                } finally {
                    temp.delete()
                }
            }
            TagFileResult.Written(embedded)
        } catch (e: android.app.RecoverableSecurityException) {
            TagFileResult.NeedsAccess(e.userAction.actionIntent.intentSender)
        } catch (e: SecurityException) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                TagFileResult.NeedsAccess(
                    android.provider.MediaStore.createWriteRequest(resolver, listOf(uri)).intentSender
                )
            } else TagFileResult.Failed("No permission to edit this file")
        } catch (e: Exception) {
            TagFileResult.Failed(e.message ?: "Unknown error")
        }
    }

    suspend fun saveCustomLyrics(
        songId: Long,
        lyrics: String,
        source: String = "MANUAL"
    ) = withContext(Dispatchers.IO) {
        val existing = musicDao.getSongById(songId)
        val audioPath = existing?.dataPath ?: existing?.localPath
        val customLyrics = CustomLyricsEntity(
            songId = songId,
            audioPath = audioPath,
            lrcLyrics = lyrics,
            source = source
        )
        musicDao.saveCustomLyrics(customLyrics)
        musicDao.updateLyrics(songId, lyrics)

        if (existing != null) {
            val updated = existing.copy(lrcLyrics = lyrics, syncedLyrics = lyrics)
            musicDao.updateSong(updated)
            PlaybackManager.updateCurrentSongMetadata(updated)
        }
    }

    /**
     * Searches for any matching .lrc file in the same folder as the local audio file.
     * Matches exact filename (song.lrc), appended (song.mp3.lrc), or case-insensitive title match.
     */
    fun findMatchingLocalLrcFile(dataPath: String?, cleanTitle: String? = null, cleanArtist: String? = null): String? {
        if (dataPath.isNullOrBlank()) return null
        try {
            val audioFile = java.io.File(dataPath)
            val parent = audioFile.parentFile
            if (parent != null && parent.exists() && parent.isDirectory) {
                // 1. Exact same file name with .lrc extension (e.g., song.lrc)
                val exactLrc = java.io.File(parent, "${audioFile.nameWithoutExtension}.lrc")
                if (exactLrc.exists() && exactLrc.canRead()) {
                    val content = exactLrc.readText(Charsets.UTF_8).trim()
                    if (content.isNotBlank()) return content
                }
                // 2. Same file with appended .lrc (e.g., song.mp3.lrc)
                val appendedLrc = java.io.File(parent, "${audioFile.name}.lrc")
                if (appendedLrc.exists() && appendedLrc.canRead()) {
                    val content = appendedLrc.readText(Charsets.UTF_8).trim()
                    if (content.isNotBlank()) return content
                }
                // 3. Scan folder for any .lrc file matching song title
                val cleanT = cleanTitle?.lowercase()?.trim() ?: audioFile.nameWithoutExtension.lowercase().trim()
                val files = parent.listFiles() ?: emptyArray()
                for (file in files) {
                    if (file.isFile && file.extension.equals("lrc", ignoreCase = true)) {
                        val nameNoExt = file.nameWithoutExtension.lowercase().trim()
                        if (nameNoExt == cleanT || (cleanT.length >= 3 && nameNoExt.contains(cleanT))) {
                            val content = file.readText(Charsets.UTF_8).trim()
                            if (content.isNotBlank()) return content
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Error looking for local .lrc file: ${e.message}")
        }
        return null
    }

    /**
     * Extracts embedded ID3 USLT / synchronized lyrics from the local audio file
     * using Id3LyricsExtractor or MediaMetadataRetriever.
     */
    fun extractEmbeddedLyricsLocal(song: SongEntity): String? {
        // 1. Direct ID3v2 frame inspection via Id3LyricsExtractor
        val id3Lyrics = com.example.utils.Id3LyricsExtractor.extractEmbeddedLyrics(
            context,
            song.dataPath ?: song.localPath,
            song.contentUri
        )
        if (!id3Lyrics.isNullOrBlank()) return id3Lyrics

        // 2. Direct MediaMetadataRetriever inspection
        try {
            val retriever = android.media.MediaMetadataRetriever()
            try {
                var loaded = false
                val path = song.dataPath ?: song.localPath
                if (!path.isNullOrBlank()) {
                    val file = java.io.File(path)
                    if (file.exists() && file.canRead()) {
                        retriever.setDataSource(path)
                        loaded = true
                    }
                }
                if (!loaded && !song.contentUri.isNullOrBlank() && !song.contentUri.startsWith("android.resource://")) {
                    retriever.setDataSource(context, Uri.parse(song.contentUri))
                    loaded = true
                }
                if (loaded) {
                    for (key in intArrayOf(1000, 1001, 1002, 1003, 1004, 1005)) {
                        val text = retriever.extractMetadata(key)
                        if (!text.isNullOrBlank()) return text
                    }
                }
            } finally {
                retriever.release()
            }
        } catch (_: Exception) {}

        return null
    }

    suspend fun resolveLyricsForSong(song: SongEntity): String? = withContext(Dispatchers.IO) {
        // a) Check the local Room CustomLyricsEntity cache first
        val saved = musicDao.getCustomLyrics(song.id)
            ?: song.dataPath?.let { musicDao.getCustomLyricsByPath(it) }
            ?: song.localPath?.let { musicDao.getCustomLyricsByPath(it) }
        if (!saved?.lrcLyrics.isNullOrBlank()) {
            return@withContext saved!!.lrcLyrics
        }

        // Check pre-existing song entity lyrics
        if (!song.syncedLyrics.isNullOrBlank()) {
            return@withContext song.syncedLyrics
        }
        if (!song.lrcLyrics.isNullOrBlank()) {
            return@withContext song.lrcLyrics
        }

        // b) Check embedded ID3 USLT / synchronized lyric frames within the local audio file
        val embedded = extractEmbeddedLyricsLocal(song)
        if (!embedded.isNullOrBlank()) {
            saveCustomLyrics(song.id, embedded, source = "EMBEDDED")
            return@withContext embedded
        }

        // c) Check any .lrc file residing in the same folder with a matching filename
        val localLrc = findMatchingLocalLrcFile(song.dataPath ?: song.localPath, song.title, song.artist)
        if (!localLrc.isNullOrBlank()) {
            saveCustomLyrics(song.id, localLrc, source = "LOCAL_LRC")
            return@withContext localLrc
        }

        // Only after all local sources are checked, query LRCLIB if available
        try {
            val lrclib = com.example.api.LrclibApiClient.fetchLyrics(
                title = song.title,
                artist = song.artist,
                durationSeconds = (song.durationMs / 1000).takeIf { it > 10 }
            )
            val lrc = lrclib?.syncedLyrics ?: lrclib?.plainLyrics
                ?: com.example.data.OnlineMusicCatalog.fetchSyncedLyrics(song.title, song.artist)
            if (!lrc.isNullOrBlank()) {
                saveCustomLyrics(song.id, lrc, source = "LRCLIB")
                return@withContext lrc
            }
        } catch (_: Exception) {}

        return@withContext null
    }

    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) = withContext(Dispatchers.IO) {
        musicDao.removeSongFromPlaylist(playlistId, songId)
    }

    suspend fun reorderPlaylist(playlistId: Long, songs: List<SongEntity>) = withContext(Dispatchers.IO) {
        songs.forEachIndexed { index, song ->
            musicDao.updatePlaylistSortOrder(playlistId, song.id, index)
        }
    }

    suspend fun deletePlaylist(playlistId: Long) = withContext(Dispatchers.IO) {
        musicDao.clearSongsFromPlaylist(playlistId)
        musicDao.deletePlaylist(playlistId)
    }

    companion object {
        val mockLyrics = listOf(
            "Nit controversy create milugi",
            "Dharma de naam te debate milugi",
            "Sach bolenga taan milu 295",
            "Je karenga tarakki putt hate milugi"
        )
    }


    private suspend fun ensureAutoGeneratedPlaylists(allSongs: List<SongEntity>) {
        val songs = allSongs.filter {
            !it.isHidden && !it.isHiddenFromLibrary && (it.sourceType != "ONLINE" || it.localPath != null)
        }

        val favSongs = songs.filter { it.isFavorite }
        createOrPopulatePlaylist("❤️ Favorites", "Your pinned favorite tracks", "FAVORITES", favSongs, keepIfEmpty = true)

        // One classifier decides language + devotional for every song
        val info = songs.associateWith { SongClassifier.classify(it) }
        val devotional = songs.filter { info[it]!!.isDevotional }
        val punjabi = songs.filter { !info[it]!!.isDevotional && info[it]!!.language == SongClassifier.Language.PUNJABI }
        val hindi = songs.filter { !info[it]!!.isDevotional && info[it]!!.language == SongClassifier.Language.HINDI }
        val marathi = songs.filter { !info[it]!!.isDevotional && info[it]!!.language == SongClassifier.Language.MARATHI }

        val plays = try {
            musicDao.getPlayCounts().associate { it.songId to it.plays }
        } catch (_: Exception) { emptyMap() }

        fun top(list: List<SongEntity>) = list
            .sortedWith(
                compareByDescending<SongEntity> { plays[it.id] ?: 0 }
                    .thenByDescending { it.isFavorite }
                    .thenByDescending { it.dateAdded }
            )
            .take(50)

        fun genreHas(song: SongEntity, vararg words: String): Boolean {
            val g = song.genre?.lowercase() ?: return false
            return words.any { g.contains(it) }
        }
        fun textHas(song: SongEntity, regex: Regex) =
            regex.containsMatchIn("${song.title} ${song.artist} ${song.album}".lowercase())

        val nonDevotional = songs.filter { !info[it]!!.isDevotional }

        val rock = nonDevotional.filter { genreHas(it, "rock", "metal", "grunge", "punk", "alternative") }
        val rapRegex = Regex("(?<![a-z])(badshah|raftaar|emiway|divine|kr\\$?na|honey singh|bohemia|mc stan|seedhe maut|naezy|ikka|fotty seven)(?![a-z])")
        val hiphop = nonDevotional.filter { genreHas(it, "hip hop", "hip-hop", "hiphop", "rap") || textHas(it, rapRegex) }
        val sufiRegex = Regex("(?<![a-z])(nusrat|jagjit singh|ghulam ali|mehdi hassan|rahat fateh|abida parveen|pankaj udhas|wadali)(?![a-z])")
        val sufi = nonDevotional.filter { genreHas(it, "sufi", "ghazal", "qawwali") || textHas(it, sufiRegex) }
        val partyRegex = Regex("(?<![a-z])(remix|dj|club|party|dance|dhol mix|mashup)(?![a-z])")
        val party = nonDevotional.filter { genreHas(it, "dance", "party", "edm", "electronic") || textHas(it, partyRegex) }
        val ninetiesRegex = Regex("(?<![a-z])(kumar sanu|alka yagnik|udit narayan|nadeem shravan|jatin lalit|anu malik|sadhana sargam|abhijeet|bappi lahiri|kavita krishnamurthy)(?![a-z])")
        val nineties = hindi.filter { textHas(it, ninetiesRegex) || genreHas(it, "90s") }

        val energetic = nonDevotional.filter {
            it.moodProfile.equals("ENERGETIC", ignoreCase = true) || it.moodScore >= 0.70f
        }
        val chill = nonDevotional.filter {
            it.moodProfile.equals("CALM", ignoreCase = true) ||
                (it.moodProfile.equals("CHILL", ignoreCase = true) && it.moodScore != 0.5f) ||
                it.moodScore < 0.45f
        }
        val mostPlayed = songs.filter { (plays[it.id] ?: 0) >= 2 }
            .sortedByDescending { plays[it.id] ?: 0 }.take(50)
        val recent = songs.sortedByDescending { it.dateAdded }.take(50)

        createOrPopulatePlaylist("Punjabi", "All your Punjabi songs", "PUNJABI", punjabi)
        createOrPopulatePlaylist("Hindi & Bollywood", "All your Hindi songs", "HINDI", hindi)
        createOrPopulatePlaylist("Marathi", "All your Marathi songs", "MARATHI", marathi)
        createOrPopulatePlaylist("🙏 Devotional & Bhakti", "Bhajans, aartis, gurbani and more", "DEVOTIONAL", devotional)
        createOrPopulatePlaylist("🔥 Your Punjabi Top 50", "Your most played Punjabi songs", "PUNJABI_TOP", top(punjabi))
        createOrPopulatePlaylist("🔥 Your Hindi Top 50", "Your most played Hindi songs", "HINDI_TOP", top(hindi))
        createOrPopulatePlaylist("📈 Most Played", "Songs you keep coming back to", "MOST_PLAYED", mostPlayed)
        createOrPopulatePlaylist("🆕 Recently Added", "Newest songs on your phone", "RECENTLY_ADDED", recent)
        createOrPopulatePlaylist("🎸 Rock", "Rock & metal", "ROCK", rock)
        createOrPopulatePlaylist("🎤 Hip-Hop & Rap", "Rap and hip-hop", "HIPHOP", hiphop)
        createOrPopulatePlaylist("🌙 Sufi & Ghazal", "Sufi, ghazal and qawwali", "SUFI_GHAZAL", sufi)
        createOrPopulatePlaylist("🎉 Party", "Remixes and dance tracks", "PARTY", party)
        createOrPopulatePlaylist("📼 90s Hindi", "Golden-era Hindi hits", "NINETIES", nineties)
        createOrPopulatePlaylist("⚡ Gym & High Energy", "Fast-paced punchy workout tracks", "MOOD_ENERGETIC", energetic)
        createOrPopulatePlaylist("☕ Chill & Acoustic", "Peaceful vibes and soothing melodies", "MOOD_CHILL", chill)

        // Old combined playlist is replaced by separate Hindi / Marathi ones
        musicDao.getPlaylistByType("HINDI_MARATHI")?.let { musicDao.deletePlaylist(it.playlistId) }
    }

    private suspend fun createOrPopulatePlaylist(
        name: String,
        desc: String,
        type: String,
        songs: List<SongEntity>,
        keepIfEmpty: Boolean = false
    ) {
        var playlist = musicDao.getPlaylistByType(type)
        if (!keepIfEmpty && songs.size < 3) {
            playlist?.let { musicDao.deletePlaylist(it.playlistId) }
            return
        }
        val playlistId = if (playlist == null) {
            musicDao.insertPlaylist(
                PlaylistEntity(name = name, description = desc, isAutoGenerated = true, playlistType = type)
            )
        } else {
            musicDao.clearSongsFromPlaylist(playlist.playlistId)
            musicDao.renamePlaylist(playlist.playlistId, name, desc)
            playlist.playlistId
        }

        songs.forEachIndexed { index, song ->
            musicDao.addSongToPlaylist(
                PlaylistSongCrossRef(playlistId = playlistId, songId = song.id, sortOrder = index)
            )
        }
    }

    suspend fun insertOnlineTrack(track: SongEntity) {
        musicDao.insertSong(track)
    }

    suspend fun downloadTrack(
        track: SongEntity,
        onFailed: ((String) -> Unit)? = null,
        onComplete: ((SongEntity) -> Unit)? = null
    ) {
        musicDao.insertSong(track)
        downloadManager.downloadTrack(track, onComplete, onFailed)
    }

    suspend fun importSafUris(uris: List<android.net.Uri>): Int = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var count = 0
        for (uri in uris) {
            try {
                try {
                    resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) {}

                var displayName = "Imported Audio"
                var size = 0L
                resolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIdx != -1) displayName = cursor.getString(nameIdx) ?: displayName
                        if (sizeIdx != -1) size = cursor.getLong(sizeIdx)
                    }
                }

                var cleanTitle = MetadataSanitizer.sanitizeTitle(displayName)
                var cleanArtist = "Imported Track"
                var cleanAlbum = "Imported Audio"
                var duration = 180000L
                var extractedArtUri: String? = null
                var extractedLyrics: String? = null

                val uniqueId = System.currentTimeMillis() + (0..9999).random()

                val retriever = android.media.MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let {
                        cleanTitle = MetadataSanitizer.sanitizeTitle(it)
                    }
                    retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let {
                        cleanArtist = MetadataSanitizer.sanitizeArtist(it)
                    }
                    retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let {
                        cleanAlbum = MetadataSanitizer.sanitizeAlbum(it)
                    }
                    retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let {
                        if (it > 0) duration = it
                    }

                    val rawPictureBytes = retriever.embeddedPicture
                    if (rawPictureBytes != null && rawPictureBytes.isNotEmpty()) {
                        val coversDir = java.io.File(context.filesDir, "album_covers").apply { mkdirs() }
                        val coverFile = java.io.File(coversDir, "cover_${uniqueId}.jpg")
                        coverFile.writeBytes(rawPictureBytes)
                        extractedArtUri = Uri.fromFile(coverFile).toString()
                    }

                    for (key in intArrayOf(1000, 1001, 1002, 1003, 1004, 1005)) {
                        val text = retriever.extractMetadata(key)
                        if (!text.isNullOrBlank()) {
                            extractedLyrics = text
                            break
                        }
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "SAF retriever metadata extraction: ${e.message}")
                } finally {
                    try { retriever.release() } catch (_: Exception) {}
                }

                if (extractedLyrics.isNullOrBlank()) {
                    extractedLyrics = com.example.utils.Id3LyricsExtractor.extractEmbeddedLyrics(context, null, uri.toString())
                }

                val scriptType = ScriptLanguageDetector.detectScript(cleanTitle, cleanArtist, cleanAlbum)

                val importedSong = SongEntity(
                    id = uniqueId,
                    title = cleanTitle,
                    artist = cleanArtist,
                    album = cleanAlbum,
                    durationMs = duration,
                    contentUri = uri.toString(),
                    dataPath = uri.path,
                    albumArtUri = extractedArtUri,
                    coverArtUrl = extractedArtUri,
                    lrcLyrics = extractedLyrics,
                    size = size,
                    dateAdded = System.currentTimeMillis() / 1000L,
                    isHiddenFromLibrary = false,
                    languageScript = scriptType.tag,
                    moodProfile = "CHILL",
                    moodScore = 0.5f,
                    sourceType = "LOCAL",
                    isDownloaded = true,
                    downloadProgress = 100
                )
                musicDao.insertSong(importedSong)
                count++
            } catch (e: Exception) {
                Log.e(TAG, "Error importing SAF URI $uri: ${e.message}", e)
            }
        }
        return@withContext count
    }
}
