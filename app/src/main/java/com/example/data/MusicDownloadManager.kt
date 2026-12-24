package com.example.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.utils.ArtworkHelper
import com.example.utils.Id3TagWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Native offline music downloader that downloads online audio streams (320kbps MP3) directly into
 * the device's public Music directory, embeds physical ID3 tags & APIC cover art,
 * inserts the track into MediaStore.Audio.Media, and updates the local Room database for instant offline access.
 */
class MusicDownloadManager(
    private val context: Context,
    private val musicDao: MusicDao
) {
    private val TAG = "MusicDownloadManager"
    private val scope = CoroutineScope(Dispatchers.IO + Job())

    // Tracks download progress per songId: 0 to 100
    private val _downloadProgressMap = MutableStateFlow<Map<Long, Int>>(emptyMap())
    val downloadProgressMap: StateFlow<Map<Long, Int>> = _downloadProgressMap.asStateFlow()

    // Active downloading jobs
    private val activeJobs = mutableMapOf<Long, Job>()

    /**
     * Downloads an online track into the phone's public Music/PulseMusic folder.
     *
     * - Works for every online source: YouTube-based songs are resolved to a real audio stream first.
     * - Saved through MediaStore, so it works on Android 10+ without any storage permission and the
     *   song shows up in every music app (Samsung Music included).
     * - The real file type is kept (m4a / mp3); MP3 files also get embedded ID3 tags and cover art.
     */
    fun downloadTrack(
        song: SongEntity,
        onCompleted: ((SongEntity) -> Unit)? = null,
        onFailed: ((String) -> Unit)? = null
    ) {
        if (song.isDownloaded && !song.localPath.isNullOrBlank() && File(song.localPath).exists()) {
            onCompleted?.invoke(song)
            return
        }
        if (activeJobs.containsKey(song.id)) return

        val job = scope.launch {
            var cacheFile: File? = null
            try {
                updateProgress(song.id, 3)

                // 1. Find a real audio URL
                var streamUrl = song.streamUrl?.takeIf { it.startsWith("http") }
                    ?: song.contentUri.takeIf { it.startsWith("http") }
                var art = song.coverArtUrl ?: song.albumArtUri
                if (streamUrl == null) {
                    val resolved = com.example.api.StreamingApiClient.extractDirectStream(
                        songOrUrl = song.contentUri,
                        fallbackTitle = song.title,
                        fallbackArtist = song.artist
                    ) ?: com.example.api.StreamingApiClient.findAlternativeStream(song.title, song.artist)
                        ?: throw IllegalStateException("Could not find an audio stream for this song")
                    streamUrl = resolved.streamUrl
                    if (art.isNullOrBlank()) art = resolved.coverArtUrl
                }
                updateProgress(song.id, 8)

                // 2. Download into the app cache first (in small range requests, which YouTube servers accept)
                val tmpName = "dl_${song.id}"
                val info: DownloadInfo = try {
                    fetchToFile(streamUrl!!, File(context.cacheDir, tmpName)) { p -> updateProgress(song.id, p) }
                } catch (e: Exception) {
                    // Blocked (e.g. HTTP 403) or failed: try the second source for the same song
                    Log.w(TAG, "First source failed (${e.message}), trying alternative source")
                    val alt = com.example.api.StreamingApiClient.findAlternativeStream(song.title, song.artist)
                        ?: throw e
                    fetchToFile(alt.streamUrl, File(context.cacheDir, tmpName)) { p -> updateProgress(song.id, p) }
                }

                val contentType = info.contentType.lowercase()
                val (extension, mime) = when {
                    contentType.contains("mpeg") || streamUrl!!.contains(".mp3", true) -> "mp3" to "audio/mpeg"
                    contentType.contains("webm") -> "webm" to "audio/webm"
                    contentType.contains("ogg") -> "ogg" to "audio/ogg"
                    else -> "m4a" to "audio/mp4" // YouTube / JioSaavn AAC
                }
                val safeName = "${song.title} - ${song.artist}"
                    .replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(120)
                val fileName = "$safeName.$extension"
                cacheFile = File(context.cacheDir, "$tmpName.$extension")
                if (!info.file.renameTo(cacheFile)) { info.file.copyTo(cacheFile, overwrite = true); info.file.delete() }
                if (cacheFile.length() < 10_000) throw IllegalStateException("Downloaded file was empty")
                updateProgress(song.id, 90)

                // 3. MP3 files get real embedded tags + cover art
                if (extension == "mp3") {
                    val artBytes = downloadBytes(art)
                    Id3TagWriter.writeTags(cacheFile, song.title, song.artist, song.album, artBytes)
                }

                // 4. Save into Music/PulseMusic
                val saved = saveToMusicFolder(cacheFile, fileName, mime, song)
                    ?: throw IllegalStateException("Could not save the file to your Music folder")
                updateProgress(song.id, 97)

                // 5. The saved file becomes a normal library song (same id as a MediaStore scan would give it)
                val newId = saved.mediaId ?: song.id
                val localSong = song.copy(
                    id = newId,
                    contentUri = saved.contentUri,
                    dataPath = saved.path,
                    localPath = saved.path,
                    coverArtUrl = art ?: song.coverArtUrl,
                    albumArtUri = art ?: song.albumArtUri,
                    streamUrl = null,
                    sourceType = "LOCAL",
                    isDownloaded = true,
                    downloadProgress = 100,
                    size = cacheFile.length()
                )
                if (newId != song.id) musicDao.deleteSongById(song.id)
                musicDao.insertSong(localSong)

                updateProgress(song.id, 100)
                withContext(Dispatchers.Main) { onCompleted?.invoke(localSong) }
            } catch (e: Exception) {
                Log.e(TAG, "Error downloading ${song.title}: ${e.message}", e)
                updateProgress(song.id, 0)
                withContext(Dispatchers.Main) { onFailed?.invoke(e.message ?: "Download failed") }
            } finally {
                cacheFile?.delete()
                activeJobs.remove(song.id)
            }
        }
        activeJobs[song.id] = job
    }

    private class DownloadInfo(val file: File, val contentType: String)

    /** Downloads [url] into [target] using 1 MB range requests; falls back to one plain request if ranges are ignored. */
    private suspend fun fetchToFile(url: String, target: File, onProgress: suspend (Int) -> Unit): DownloadInfo {
        val chunk = 1_000_000L
        var start = 0L
        var total = -1L
        var contentType = ""
        target.delete()
        FileOutputStream(target).use { out ->
            while (true) {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.instanceFollowRedirects = true
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
                c.setRequestProperty("Range", "bytes=$start-${start + chunk - 1}")
                try {
                    c.connect()
                    val code = c.responseCode
                    if (contentType.isEmpty()) contentType = c.contentType ?: ""
                    if (code == 200) {
                        // Server ignored the range: take the whole file in one go
                        if (start > 0) throw IllegalStateException("Server does not support resuming")
                        val len = c.contentLength.toLong()
                        var done = 0L
                        c.inputStream.use { input ->
                            val buf = ByteArray(16 * 1024)
                            var n: Int
                            while (input.read(buf).also { n = it } != -1) {
                                out.write(buf, 0, n); done += n
                                if (len > 0) onProgress((8 + done * 80 / len).toInt().coerceIn(8, 88))
                            }
                        }
                        return DownloadInfo(target, contentType)
                    }
                    if (code != 206) throw IllegalStateException("Server returned HTTP $code")
                    c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()?.let { total = it }
                    var got = 0L
                    c.inputStream.use { input ->
                        val buf = ByteArray(16 * 1024)
                        var n: Int
                        while (input.read(buf).also { n = it } != -1) { out.write(buf, 0, n); got += n }
                    }
                    start += got
                    if (total > 0) onProgress((8 + start * 80 / total).toInt().coerceIn(8, 88))
                    if (got == 0L || (total > 0 && start >= total) || got < chunk && total <= 0) break
                } finally {
                    c.disconnect()
                }
            }
        }
        return DownloadInfo(target, contentType)
    }

    private class SavedFile(val contentUri: String, val path: String?, val mediaId: Long?)

    private fun downloadBytes(url: String?): ByteArray? {
        if (url.isNullOrBlank() || !url.startsWith("http")) return null
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 10000; c.readTimeout = 10000
            if (c.responseCode in 200..299) c.inputStream.use { it.readBytes() } else null
        } catch (_: Exception) { null }
    }

    private fun saveToMusicFolder(source: File, fileName: String, mime: String, song: SongEntity): SavedFile? {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.TITLE, song.title)
                put(MediaStore.Audio.Media.ARTIST, song.artist)
                put(MediaStore.Audio.Media.ALBUM, song.album)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/PulseMusic")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: return null
            try {
                resolver.openOutputStream(uri)?.use { out -> source.inputStream().use { it.copyTo(out) } }
                    ?: throw IllegalStateException("No output stream")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            var path: String? = null
            resolver.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use {
                if (it.moveToFirst()) path = it.getString(0)
            }
            return SavedFile(uri.toString(), path, android.content.ContentUris.parseId(uri))
        }

        // Android 9 and older: plain file in the public Music folder
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "PulseMusic")
        dir.mkdirs()
        val dest = File(dir, fileName)
        source.copyTo(dest, overwrite = true)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.TITLE, song.title)
            put(MediaStore.Audio.Media.ARTIST, song.artist)
            put(MediaStore.Audio.Media.ALBUM, song.album)
            put(MediaStore.Audio.Media.MIME_TYPE, mime)
            put(MediaStore.Audio.Media.DATA, dest.absolutePath)
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
        }
        val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
        MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mime), null)
        return SavedFile(uri?.toString() ?: Uri.fromFile(dest).toString(), dest.absolutePath, uri?.let { android.content.ContentUris.parseId(it) })
    }

    private suspend fun updateProgress(songId: Long, progress: Int) {
        val current = _downloadProgressMap.value.toMutableMap()
        current[songId] = progress
        _downloadProgressMap.value = current
    }

    fun isDownloading(songId: Long): Boolean {
        return activeJobs.containsKey(songId)
    }

    fun getProgress(songId: Long): Int {
        return _downloadProgressMap.value[songId] ?: 0
    }
}
