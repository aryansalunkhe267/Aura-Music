package com.example.playback

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.api.JioSaavnApiClient
import com.example.data.MusicRepository
import com.example.data.PersonalizationRepository
import com.example.data.SongEntity
import com.example.engine.AudioMoodClassifier
import com.example.engine.SmartCategorizer
import com.example.widget.PulseMusicWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

enum class RepeatMode {
    OFF, ALL, ONE
}

object PlaybackManager {

    private const val TAG = "PlaybackManager"

    private lateinit var appContext: Context
    private lateinit var repository: MusicRepository
    private var personalizationRepository: PersonalizationRepository? = null

    private val mainScope = CoroutineScope(Dispatchers.Main + Job())
    private val mainHandler = Handler(Looper.getMainLooper())

    // Internal ExoPlayer reference
    private var exoPlayer: ExoPlayer? = null

    fun isPlayerPlaying(): Boolean = exoPlayer?.let { it.playWhenReady && it.playbackState != Player.STATE_ENDED } ?: _isPlaying.value

    private var progressJob: Job? = null
    private var flagSyncJob: Job? = null
    private var pendingPlaySong: SongEntity? = null
    private var pendingPlayQueue: List<SongEntity>? = null

    // Listen tracking for personalization (>= 30 seconds logged)
    private var trackPlayStartTimeMs = 0L
    private var trackAccumulatedPlayMs = 0L
    private var trackedSong: SongEntity? = null

    // Exposed reactive state flows
    private val _currentSong = MutableStateFlow<SongEntity?>(null)
    val currentSong: StateFlow<SongEntity?> = _currentSong.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _queue = MutableStateFlow<List<SongEntity>>(emptyList())
    val queue: StateFlow<List<SongEntity>> = _queue.asStateFlow()

    private val _currentQueueIndex = MutableStateFlow(-1)
    val currentQueueIndex: StateFlow<Int> = _currentQueueIndex.asStateFlow()

    private val _isShuffleEnabled = MutableStateFlow(false)
    val isShuffleEnabled: StateFlow<Boolean> = _isShuffleEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(RepeatMode.ALL)
    val repeatMode: StateFlow<RepeatMode> = _repeatMode.asStateFlow()

    private val _languageLockedQueueEnabled = MutableStateFlow(true)
    val languageLockedQueueEnabled: StateFlow<Boolean> = _languageLockedQueueEnabled.asStateFlow()

    fun initialize(
        context: Context,
        repo: MusicRepository,
        personalizationRepo: PersonalizationRepository? = null
    ) {
        appContext = context.applicationContext
        repository = repo
        personalizationRepository = personalizationRepo
        startFlagSync()
    }

    /**
     * The player screens render their own copy of the current song. Without this the heart
     * (favorite) and eye (hide) icons never changed after tapping, because the database was
     * updated but the copy held by the player was stale.
     */
    private fun startFlagSync() {
        flagSyncJob?.cancel()
        flagSyncJob = mainScope.launch {
            repository.allSongsFlow.collect { dbSongs ->
                val byId = dbSongs.associateBy { it.id }

                fun SongEntity.synced(): SongEntity {
                    val db = byId[id] ?: return this
                    return if (db.isFavorite == isFavorite &&
                        db.isHidden == isHidden &&
                        db.isHiddenFromLibrary == isHiddenFromLibrary
                    ) this else copy(
                        isFavorite = db.isFavorite,
                        isHidden = db.isHidden,
                        isHiddenFromLibrary = db.isHiddenFromLibrary
                    )
                }

                _currentSong.value?.let { cur ->
                    val updated = cur.synced()
                    if (updated !== cur) _currentSong.value = updated
                }
                val oldQueue = _queue.value
                val newQueue = oldQueue.map { it.synced() }
                if (newQueue.indices.any { newQueue[it] !== oldQueue[it] }) {
                    _queue.value = newQueue
                }
            }
        }
    }

    /**
     * Attaches the persistent ExoPlayer instance from MusicService.
     */
    fun attachPlayer(player: ExoPlayer) {
        exoPlayer = player

        // Keep the home-screen widget in sync with EVERY song / play-state change (title, art, play/pause)
        mainScope.launch {
            kotlinx.coroutines.flow.combine(_currentSong, _isPlaying) { song, playing -> Pair(song?.id, playing) }
                .collect {
                    delay(120)
                    PulseMusicWidget.notifyWidgetUpdate(appContext, isPlayingOverride = player.playWhenReady || _isPlaying.value)
                }
        }

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlayingNow: Boolean) {
                if (resolvingStream && !isPlayingNow) return
                _isPlaying.value = isPlayingNow
                if (isPlayingNow) {
                    trackPlayStartTimeMs = System.currentTimeMillis()
                    startProgressTracker()
                } else {
                    recordCurrentTrackListenTime()
                    stopProgressTracker()
                }
                PulseMusicWidget.notifyWidgetUpdate(appContext, isPlayingOverride = player.playWhenReady || isPlayingNow)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> _isBuffering.value = true
                    Player.STATE_READY -> {
                        _isBuffering.value = false
                        val dur = player.duration
                        if (dur > 0) {
                            _durationMs.value = dur
                        }
                    }
                    Player.STATE_ENDED -> {
                        _isBuffering.value = false
                        recordCurrentTrackListenTime()
                        handleSongCompletion()
                    }
                    Player.STATE_IDLE -> {
                        _isBuffering.value = false
                    }
                }
                PulseMusicWidget.notifyWidgetUpdate(appContext, isPlayingOverride = player.playWhenReady && playbackState != Player.STATE_ENDED && playbackState != Player.STATE_IDLE || player.isPlaying)
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "ExoPlayer playback error: [${error.errorCodeName}] ${error.message}", error)
                // An online song that fails to play gets one retry from the second source
                val failed = _currentSong.value
                if (failed != null && failed.sourceType == "ONLINE" && failed.contentUri.startsWith("youtube://") &&
                    fallbackTriedFor != failed.id
                ) {
                    fallbackTriedFor = failed.id
                    streamCache.remove(failed.contentUri)
                    mainScope.launch {
                        val alt = com.example.api.StreamingApiClient.findAlternativeStream(failed.title, failed.artist)
                        if (alt != null && _currentSong.value?.id == failed.id) {
                            executePlayback(failed.copy(streamUrl = alt.streamUrl))
                        } else {
                            _isBuffering.value = false
                            _isPlaying.value = false
                            android.widget.Toast.makeText(appContext, "Couldn't play \"${failed.title}\". Try another song.", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                    return
                }
                _isBuffering.value = false
                _isPlaying.value = false
                stopProgressTracker()
                val cur = _currentSong.value
                if (cur != null && cur.artist.startsWith("Live Radio")) {
                    android.widget.Toast.makeText(appContext, "\"${cur.title}\" is offline right now. Try another station.", android.widget.Toast.LENGTH_LONG).show()
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                _currentPositionMs.value = newPosition.positionMs
            }
        })

        // If there was a track clicked while service was binding, execute playback now
        pendingPlaySong?.let { song ->
            val q = pendingPlayQueue ?: listOf(song)
            pendingPlaySong = null
            pendingPlayQueue = null
            playSong(song, q)
        }
    }

    fun detachPlayer() {
        recordCurrentTrackListenTime()
        stopProgressTracker()
        exoPlayer = null
    }

    fun getPlayer(): ExoPlayer? = exoPlayer

    val audioSessionId: Int
        get() = exoPlayer?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET

    private fun recordCurrentTrackListenTime() {
        if (trackPlayStartTimeMs > 0) {
            val delta = System.currentTimeMillis() - trackPlayStartTimeMs
            trackAccumulatedPlayMs += delta
            trackPlayStartTimeMs = 0L
        }

        val song = trackedSong
        if (song != null && trackAccumulatedPlayMs >= 30_000L) {
            val totalPlayed = trackAccumulatedPlayMs
            mainScope.launch(Dispatchers.IO) {
                personalizationRepository?.logTrackPlayback(song, totalPlayed)
            }
        }
    }

    private fun ensureServiceRunning() {
        try {
            val intent = Intent(appContext, MusicService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appContext.startForegroundService(intent)
            } else {
                appContext.startService(intent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed starting MusicService: ${e.message}")
        }
    }

    /**
     * Centralized play method for track clicks.
     * Guaranteed main-thread execution with fallback queue expansion.
     */
    fun playSong(song: SongEntity, initialQueue: List<SongEntity> = listOf(song)) {
        ensureServiceRunning()

        if (exoPlayer == null) {
            // Buffer request until service finishes attaching ExoPlayer
            pendingPlaySong = song
            pendingPlayQueue = initialQueue
            return
        }

        // Flush listen log of previous track if listened >= 30s
        recordCurrentTrackListenTime()
        trackedSong = song
        trackAccumulatedPlayMs = 0L
        trackPlayStartTimeMs = System.currentTimeMillis()

        mainScope.launch {
            var fullQueue = initialQueue
            // Language-Locked Auto-Queue: if single song selected or auto-queue enabled,
            // query matching category songs to create a cohesive linguistic & mood stream
            if (_languageLockedQueueEnabled.value && initialQueue.size <= 1 && !song.artist.startsWith("Live Radio")) {
                val allSongs = repository.librarySongs.firstOrNull() ?: emptyList()
                val matchingSongs = allSongs.filter { candidate ->
                    candidate.id != song.id && SmartCategorizer.isSameCategory(song, candidate)
                }
                fullQueue = listOf(song) + matchingSongs
            }

            val index = fullQueue.indexOfFirst { it.id == song.id }.let { if (it >= 0) it else 0 }
            _queue.value = fullQueue
            _currentQueueIndex.value = index
            _currentSong.value = song
            _durationMs.value = song.durationMs
            _currentPositionMs.value = 0L

            executePlayback(song)
            PulseMusicWidget.notifyWidgetUpdate(appContext)
        }
    }

    private var lastControlTimestamp = 0L

    /** Plays an endless-style mix of online songs for an artist or search (used when no radio station matches). */
    /** Mood queue: builds a shuffled online queue for a mood, leaning on the language you listen to most. */
    fun startMoodQueue(moodQuery: String, label: String) {
        mainScope.launch {
            android.widget.Toast.makeText(appContext, "Starting $label mix…", android.widget.Toast.LENGTH_SHORT).show()
            val lang = try {
                personalizationRepository?.computeTasteVector()?.dominantLanguage
                    ?.lowercase()?.takeIf { it in listOf("punjabi", "hindi", "marathi", "english") }
            } catch (e: Exception) { null }
            val q = listOfNotNull(lang, moodQuery, "songs").joinToString(" ")
            val songs = withContext(Dispatchers.IO) {
                try { com.example.api.ExploreSearch.songs(q) } catch (_: Exception) { emptyList() }
            }.shuffled().take(60)
            if (songs.isNotEmpty()) playSong(songs.first(), songs)
            else android.widget.Toast.makeText(appContext, "Couldn't build a $label mix right now", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun playChart(query: String, label: String) {
        mainScope.launch {
            android.widget.Toast.makeText(appContext, "Loading $label…", android.widget.Toast.LENGTH_SHORT).show()
            val songs = withContext(Dispatchers.IO) {
                try {
                    val api = com.example.api.JioSaavnApiClient.api
                    val pls = api.searchPlaylists(query, limit = 8).body()?.data?.results ?: emptyList()
                    var found: List<SongEntity> = emptyList()
                    for (pl in pls.take(4)) {
                        val list = api.getPlaylistById(pl.id).body()?.data?.songs
                            ?.map { com.example.api.JioSaavnApiClient.mapToSongEntity(it) } ?: emptyList()
                        if (list.size >= 10) { found = list; break }
                        if (list.size > found.size) found = list
                    }
                    found
                } catch (_: Exception) { emptyList() }
            }.ifEmpty {
                try { com.example.api.ExploreSearch.songs("$query songs").take(50) } catch (_: Exception) { emptyList() }
            }
            if (songs.isNotEmpty()) playSong(songs.first(), songs)
            else android.widget.Toast.makeText(appContext, "Couldn't load $label right now", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun playOnlineMix(query: String) {
        mainScope.launch {
            val songs = withContext(Dispatchers.IO) {
                try { com.example.api.StreamingApiClient.searchSongs(query) } catch (_: Exception) { emptyList() }
            }
            if (songs.isNotEmpty()) {
                playSong(songs.first(), songs)
            } else {
                android.widget.Toast.makeText(appContext, "No songs found for \"$query\"", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun playRadioStation(station: com.example.api.RadioStationItem) {
        mainScope.launch {
            // Many stations are .pls / .m3u playlist links: find the real stream address inside first
            val resolved = withContext(Dispatchers.IO) { resolveRadioUrl(station.streamUrl) }
            playRadioResolved(station.copy(streamUrl = resolved))
        }
    }

    private fun resolveRadioUrl(url: String): String {
        return try {
            val lower = url.substringBefore('?').lowercase()
            val looksPlaylist = lower.endsWith(".pls") || (lower.endsWith(".m3u") && !lower.endsWith(".m3u8")) || lower.endsWith(".asx")
            val client = okhttp3.OkHttpClient.Builder()
                .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .followRedirects(true).followSslRedirects(true).build()
            val req = okhttp3.Request.Builder().url(url).header("User-Agent", "PulseMusic/2.0 (Android)").build()
            client.newCall(req).execute().use { resp ->
                val ctype = resp.header("Content-Type")?.lowercase() ?: ""
                val isPlaylist = looksPlaylist || ctype.contains("mpegurl") && !ctype.contains("apple") || ctype.contains("scpls") || ctype.contains("x-scpls")
                if (!resp.isSuccessful || !isPlaylist) return url
                val text = resp.body?.source()?.let { src -> src.request(16 * 1024); src.buffer.snapshot().utf8() } ?: return url
                val line = text.lines().map { it.trim() }.firstOrNull {
                    (it.startsWith("http://", true) || it.startsWith("https://", true)) ||
                        it.startsWith("File1=", true)
                }?.removePrefix("File1=")?.removePrefix("file1=")?.trim()
                line?.takeIf { it.startsWith("http", true) } ?: url
            }
        } catch (e: Exception) {
            url
        }
    }

    private fun playRadioResolved(station: com.example.api.RadioStationItem) {
        val radioSong = SongEntity(
            id = 8_000_000L + (station.id.hashCode().toLong() and 0x7FFFFFFF),
            title = station.name,
            artist = "Live Radio • ${station.language?.uppercase() ?: "GLOBAL"}",
            album = station.country ?: "Internet Radio",
            durationMs = 0L,
            contentUri = station.streamUrl,
            streamUrl = station.streamUrl,
            albumArtUri = station.favicon?.takeIf { it.isNotBlank() },
            coverArtUrl = station.favicon?.takeIf { it.isNotBlank() },
            sourceType = "ONLINE",
            isDownloaded = false,
            genre = "Radio • ${station.tags?.take(20) ?: "Live"}"
        )
        playSong(radioSong, listOf(radioSong))
    }

    fun updateCurrentSongMetadata(updatedSong: SongEntity) {
        if (_currentSong.value?.id == updatedSong.id) {
            _currentSong.value = updatedSong
            PulseMusicWidget.notifyWidgetUpdate(appContext)
        }
    }

    fun playPause() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastControlTimestamp < 300L) return
        lastControlTimestamp = now

        if (resolvingStream) return
        mainHandler.post {
            val player = exoPlayer ?: return@post
            // Use "wants to play" (not "audible right now"): while buffering a stream isPlaying is false,
            // which used to make a pause tap start playback again instead of pausing.
            val wantsPlay = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            val willPlay = !wantsPlay
            _isPlaying.value = willPlay
            if (wantsPlay) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0)
                }
                player.play()
            }
            PulseMusicWidget.notifyWidgetUpdate(appContext, isPlayingOverride = willPlay)
        }
    }

    fun playNext() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastControlTimestamp < 300L) return
        lastControlTimestamp = now

        mainHandler.post {
            val currentIdx = _currentQueueIndex.value
            val currentList = _queue.value
            if (currentList.isEmpty()) return@post

            if (_isShuffleEnabled.value) {
                val nextIdx = currentList.indices.filter { it != currentIdx }.randomOrNull() ?: 0
                playAtIndex(nextIdx)
                return@post
            }

            if (currentIdx + 1 < currentList.size) {
                playAtIndex(currentIdx + 1)
            } else if (_repeatMode.value == RepeatMode.ALL) {
                playAtIndex(0)
            } else {
                // Adaptive Auto-Queue triggered when queue runs dry
                checkAndExpandSmartQueue(forceAdaptive = true)
            }
        }
    }

    fun playPrevious() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastControlTimestamp < 300L) return
        lastControlTimestamp = now

        mainHandler.post {
            val player = exoPlayer
            if (player != null && player.currentPosition > 3000L) {
                // Rewinds to 0 if played > 3 seconds
                player.seekTo(0)
                _currentPositionMs.value = 0L
                return@post
            }

            val currentIdx = _currentQueueIndex.value
            val currentList = _queue.value
            if (currentList.isEmpty()) return@post

            if (currentIdx > 0) {
                playAtIndex(currentIdx - 1)
            } else {
                playAtIndex(0)
            }
        }
    }

    fun playAtIndex(index: Int) {
        val list = _queue.value
        if (index in list.indices) {
            val song = list[index]
            _currentQueueIndex.value = index
            _currentSong.value = song
            _durationMs.value = song.durationMs
            _currentPositionMs.value = 0L

            recordCurrentTrackListenTime()
            trackedSong = song
            trackAccumulatedPlayMs = 0L
            trackPlayStartTimeMs = System.currentTimeMillis()

            executePlayback(song)
            PulseMusicWidget.notifyWidgetUpdate(appContext)

            checkAndExpandSmartQueue()
        }
    }

    fun seekTo(positionMs: Long) {
        mainHandler.post {
            exoPlayer?.seekTo(positionMs)
            _currentPositionMs.value = positionMs
        }
    }

    fun toggleShuffle() {
        _isShuffleEnabled.value = !_isShuffleEnabled.value
    }

    fun toggleRepeat() {
        _repeatMode.value = when (_repeatMode.value) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
    }

    fun toggleLanguageLockedQueue() {
        _languageLockedQueueEnabled.value = !_languageLockedQueueEnabled.value
    }

    fun reorderQueue(fromIndex: Int, toIndex: Int) {
        val list = _queue.value.toMutableList()
        if (fromIndex in list.indices && toIndex in list.indices) {
            val moved = list.removeAt(fromIndex)
            list.add(toIndex, moved)
            _queue.value = list

            val currentIdx = _currentQueueIndex.value
            if (currentIdx == fromIndex) {
                _currentQueueIndex.value = toIndex
            } else if (fromIndex < currentIdx && toIndex >= currentIdx) {
                _currentQueueIndex.value = currentIdx - 1
            } else if (fromIndex > currentIdx && toIndex <= currentIdx) {
                _currentQueueIndex.value = currentIdx + 1
            }
        }
    }

    fun playNext(songs: List<SongEntity>) {
        if (songs.isEmpty()) return
        val currentList = _queue.value.toMutableList()
        val currentIdx = _currentQueueIndex.value
        if (currentList.isEmpty() || currentIdx !in currentList.indices) {
            _queue.value = songs
            _currentQueueIndex.value = 0
            playSong(songs.first(), songs)
        } else {
            val insertIndex = currentIdx + 1
            currentList.addAll(insertIndex, songs)
            _queue.value = currentList
        }
    }

    fun playNext(song: SongEntity) {
        playNext(listOf(song))
    }

    fun removeFromQueue(index: Int) {
        val list = _queue.value.toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            _queue.value = list

            val currentIdx = _currentQueueIndex.value
            if (index < currentIdx) {
                _currentQueueIndex.value = currentIdx - 1
            } else if (index == currentIdx) {
                if (list.isNotEmpty()) {
                    val nextIdx = index.coerceAtMost(list.size - 1)
                    playAtIndex(nextIdx)
                } else {
                    _currentSong.value = null
                    _currentQueueIndex.value = -1
                    exoPlayer?.stop()
                }
            }
        }
    }

    /**
     * Prepares and plays media item reliably using MediaItem.fromUri().
     * Resolves Spotify imported tracks to JioSaavn streams on the fly.
     */
    private var playbackGeneration = 0
    private var fallbackTriedFor: Long = -1L

    // True while an online song's stream is being looked up; the UI shows "playing" and taps on play/pause are ignored
    @Volatile private var resolvingStream = false

    // Resolved stream URLs, so the next song can start instantly
    private val streamCache = java.util.concurrent.ConcurrentHashMap<String, Pair<com.example.api.DirectStreamResult, Long>>()

    private suspend fun resolveYoutubeStream(song: SongEntity): com.example.api.DirectStreamResult? {
        val cached = streamCache[song.contentUri]
        if (cached != null && System.currentTimeMillis() - cached.second < 30 * 60 * 1000L) return cached.first
        // YouTube lookup runs the whole time (it can be slow the first time). If it hasn't answered after 6s,
        // the second source (JioSaavn) is tried in parallel and whichever answers first wins.
        val scope = CoroutineScope(Dispatchers.IO)
        val yt = scope.async {
            try {
                com.example.api.StreamingApiClient.extractDirectStream(
                    songOrUrl = song.contentUri,
                    fallbackTitle = song.title,
                    fallbackArtist = song.artist
                )
            } catch (_: Exception) { null }
        }
        var result = withTimeoutOrNull(6_000L) { yt.await() }
        if (result == null) {
            val alt = scope.async { com.example.api.StreamingApiClient.findAlternativeStream(song.title, song.artist) }
            val deadline = System.currentTimeMillis() + 30_000L
            while (result == null && System.currentTimeMillis() < deadline) {
                if (yt.isCompleted) result = try { yt.await() } catch (_: Exception) { null }
                if (result == null && alt.isCompleted) result = try { alt.await() } catch (_: Exception) { null }
                if (result == null && yt.isCompleted && alt.isCompleted) break
                if (result == null) delay(150)
            }
        }
        if (result != null) streamCache[song.contentUri] = result to System.currentTimeMillis()
        return result
    }

    /** Warms up the stream of the next online song while the current one plays. */
    private fun prefetchNextStream() {
        val next = _queue.value.getOrNull(_currentQueueIndex.value + 1) ?: return
        if (!next.contentUri.startsWith("youtube://") || !next.streamUrl.isNullOrBlank()) return
        mainScope.launch(Dispatchers.IO) {
            try { resolveYoutubeStream(next) } catch (_: Exception) {}
        }
    }

    private fun executePlayback(song: SongEntity) {
        val player = exoPlayer ?: return
        // A newer request replaces older ones, so a slow earlier song can never override the one you picked last
        val generation = ++playbackGeneration
        if (song.sourceType == "ONLINE" && song.streamUrl.isNullOrBlank()) {
            resolvingStream = true
            _isBuffering.value = true
            _isPlaying.value = true
        } else {
            resolvingStream = false
        }

        mainScope.launch {
            try {
                // Background Preparation: Resolve lyrics, bridge online streams, and construct MediaItem strictly on Dispatchers.IO
                val (playSong, mediaItem) = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    var current = song

                    // Offline Lyrics Display: resolve local lyrics immediately (Room CustomLyrics, embedded ID3 USLT, matching .lrc)
                    if (current.lrcLyrics.isNullOrBlank() && current.syncedLyrics.isNullOrBlank()) {
                        val localLyrics = repository.resolveLyricsForSong(current)
                        if (!localLyrics.isNullOrBlank()) {
                            current = current.copy(
                                lrcLyrics = localLyrics,
                                syncedLyrics = localLyrics
                            )
                        }
                    }

                    // Bridge YouTube / Spotify imported tracks or Online streams to direct high-quality m4a audio stream
                    if ((current.contentUri.startsWith("youtube://") || current.contentUri.startsWith("piped://")) && current.streamUrl.isNullOrBlank()) {
                        try {
                            val result = resolveYoutubeStream(current)
                            if (result != null) {
                                current = current.copy(
                                    streamUrl = result.streamUrl,
                                    albumArtUri = current.albumArtUri ?: result.coverArtUrl,
                                    coverArtUrl = current.coverArtUrl ?: result.coverArtUrl,
                                    syncedLyrics = current.syncedLyrics ?: result.lrcLyrics,
                                    lrcLyrics = current.lrcLyrics ?: result.lrcLyrics,
                                    durationMs = if (current.durationMs > 0) current.durationMs else (result.durationMs ?: current.durationMs)
                                )
                                repository.insertOnlineTrack(current)
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Direct stream resolution failed for ${current.title}: ${e.message}")
                        }
                    } else if (current.contentUri.startsWith("spotify://") || (current.sourceType == "ONLINE" && current.streamUrl.isNullOrBlank())) {
                        Log.d(TAG, "Bridging track '${current.title}' to direct audio stream...")
                        var resolved = false
                        try {
                            val searchResults = com.example.api.StreamingApiClient.searchSongs("${current.title} ${current.artist}")
                            val firstResult = searchResults.firstOrNull()
                            if (firstResult != null) {
                                val directResult = com.example.api.StreamingApiClient.extractDirectStream(
                                    songOrUrl = firstResult.contentUri,
                                    fallbackTitle = current.title,
                                    fallbackArtist = current.artist
                                )
                                if (directResult != null) {
                                    current = current.copy(
                                        contentUri = firstResult.contentUri,
                                        streamUrl = directResult.streamUrl,
                                        albumArtUri = current.albumArtUri ?: directResult.coverArtUrl ?: firstResult.coverArtUrl,
                                        coverArtUrl = current.coverArtUrl ?: directResult.coverArtUrl ?: firstResult.coverArtUrl,
                                        syncedLyrics = current.syncedLyrics ?: directResult.lrcLyrics,
                                        lrcLyrics = current.lrcLyrics ?: directResult.lrcLyrics,
                                        durationMs = if (current.durationMs > 0) current.durationMs else (directResult.durationMs ?: firstResult.durationMs)
                                    )
                                    repository.insertOnlineTrack(current)
                                    resolved = true
                                }
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Direct stream bridge failed for ${current.title}: ${e.message}")
                        }

                        if (!resolved) {
                            try {
                                val searchResp = JioSaavnApiClient.api.searchSongs("${current.title} ${current.artist}", limit = 1)
                                val best = searchResp.body()?.data?.results?.firstOrNull()
                                if (best != null) {
                                    val mapped = JioSaavnApiClient.mapToSongEntity(best)
                                    current = current.copy(
                                        streamUrl = mapped.streamUrl,
                                        contentUri = mapped.contentUri,
                                        albumArtUri = current.albumArtUri ?: mapped.albumArtUri,
                                        coverArtUrl = current.coverArtUrl ?: mapped.coverArtUrl
                                    )
                                    repository.insertOnlineTrack(current)
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "JioSaavn fallback bridge failed for ${current.title}: ${e.message}")
                            }
                        }
                    }

                    // Enrich online lyrics asynchronously if missing
                    if (current.lrcLyrics.isNullOrBlank() && (current.sourceType == "ONLINE" || !current.streamUrl.isNullOrBlank())) {
                        mainScope.launch(Dispatchers.IO) {
                            try {
                                val onlineLrc = com.example.data.OnlineMusicCatalog.fetchSyncedLyrics(current.title, current.artist)
                                if (!onlineLrc.isNullOrBlank()) {
                                    val enrichedSong = current.copy(
                                        lrcLyrics = onlineLrc,
                                        syncedLyrics = onlineLrc
                                    )
                                    repository.insertOnlineTrack(enrichedSong)
                                    if (_currentSong.value?.id == current.id) {
                                        _currentSong.value = enrichedSong
                                    }
                                    Log.i(TAG, "Enriched online synchronized lyrics for '${current.title}'")
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed enriching online lyrics for ${current.title}: ${e.message}")
                            }
                        }
                    }

                    val playUri = resolvePlayableUri(current)

                    val metadata = MediaMetadata.Builder()
                        .setTitle(current.title)
                        .setArtist(current.artist)
                        .setAlbumTitle(current.album)
                        .setArtworkUri(current.albumArtUri?.let { Uri.parse(it) } ?: current.coverArtUrl?.let { Uri.parse(it) })
                        .build()

                    val mediaItemBuilder = MediaItem.Builder()
                        .setMediaId(current.id.toString())
                        .setUri(playUri)
                        .setMediaMetadata(metadata)

                    val uriStr = playUri.toString().lowercase()
                    if (uriStr.contains(".m4a") || uriStr.contains("mime=audio%2fmp4") || uriStr.contains("mime=audio/mp4") || current.sourceType == "ONLINE") {
                        mediaItemBuilder.setMimeType(androidx.media3.common.MimeTypes.AUDIO_MP4)
                    }

                    Pair(current, mediaItemBuilder.build())
                }

                if (generation != playbackGeneration) return@launch // user already moved on
                resolvingStream = false

                if (playSong.contentUri.startsWith("youtube://") && playSong.streamUrl.isNullOrBlank()) {
                    _isBuffering.value = false
                    _isPlaying.value = false
                    android.widget.Toast.makeText(appContext, "Couldn't load \"${playSong.title}\". Try another song.", android.widget.Toast.LENGTH_SHORT).show()
                    return@launch
                }

                // Update UI state and command player on the Main thread
                _currentSong.value = playSong
                player.setMediaItem(mediaItem)
                player.prepare()
                player.play()
                PulseMusicWidget.notifyWidgetUpdate(appContext, isPlayingOverride = true)
                Log.d(TAG, "Playing track ${playSong.id} via background-prepared media item")
                prefetchNextStream()
            } catch (e: Exception) {
                Log.e(TAG, "Failed executing playback for ${song.title}: ${e.message}", e)
                if (generation == playbackGeneration) {
                    resolvingStream = false
                    _isBuffering.value = false
                    _isPlaying.value = false
                }
            }
        }
    }

    private fun resolvePlayableUri(song: SongEntity): Uri {
        return when {
            song.isDownloaded && !song.localPath.isNullOrBlank() && File(song.localPath).exists() -> {
                Uri.fromFile(File(song.localPath))
            }
            !song.dataPath.isNullOrBlank() && File(song.dataPath).exists() -> {
                Uri.fromFile(File(song.dataPath))
            }
            !song.streamUrl.isNullOrBlank() -> Uri.parse(song.streamUrl)
            song.contentUri.startsWith("android.resource://") -> {
                resolveRawResourceUri(song.contentUri)
            }
            else -> Uri.parse(song.contentUri)
        }
    }

    private fun resolveRawResourceUri(rawUriString: String): Uri {
        return try {
            val uri = Uri.parse(rawUriString)
            val segment = uri.lastPathSegment ?: ""
            val resId = segment.toIntOrNull() ?: appContext.resources.getIdentifier(segment, "raw", appContext.packageName)
            if (resId != 0) {
                androidx.media3.datasource.RawResourceDataSource.buildRawResourceUri(resId)
            } else {
                uri
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving resource URI: $rawUriString", e)
            Uri.parse(rawUriString)
        }
    }

    private fun handleSongCompletion() {
        if (_repeatMode.value == RepeatMode.ONE) {
            seekTo(0)
            exoPlayer?.play()
            return
        }
        playNext()
    }

    /**
     * Dual-Engine Adaptive Auto-Queue:
     * When manual queue reaches the end or has <= 2 songs, dynamically enqueues tracks matching
     * the dominant language and mood profile of the user's hybrid taste vector.
     */
    private fun checkAndExpandSmartQueue(forceAdaptive: Boolean = false) {
        val current = _currentSong.value ?: return
        val currentQueue = _queue.value
        val currentIndex = _currentQueueIndex.value

        val remaining = (currentQueue.size - 1) - currentIndex
        if (remaining <= 2 || forceAdaptive) {
            mainScope.launch(Dispatchers.IO) {
                val adaptiveList = personalizationRepository?.getAdaptiveAutoQueue(current, currentQueue)
                    ?: emptyList()

                var toAppend = if (adaptiveList.isNotEmpty()) {
                    adaptiveList.take(6)
                } else {
                    val allSongs = repository.librarySongs.firstOrNull() ?: emptyList()
                    val existingIds = currentQueue.map { it.id }.toSet()
                    val matching = allSongs.filter { candidate ->
                        !existingIds.contains(candidate.id) && SmartCategorizer.isSameCategory(current, candidate)
                    }
                    if (matching.isNotEmpty()) matching.take(4) else AudioMoodClassifier.findMatchingMoodSongs(current, allSongs, existingIds, 4)
                }

                // Streaming song with nothing local to suggest: keep the music going with more from the same artist
                if (toAppend.isEmpty() && current.sourceType.equals("ONLINE", true) && !current.artist.startsWith("Live Radio")) {
                    val ids = currentQueue.map { it.id }.toSet()
                    val first = current.artist.split(",", "&").first().trim()
                    toAppend = try {
                        com.example.api.ExploreSearch.songs("$first songs").filter { it.id !in ids }.take(8)
                    } catch (e: Exception) { emptyList() }
                }

                if (toAppend.isNotEmpty()) {
                    mainHandler.post {
                        val updated = _queue.value.toMutableList()
                        val previousSize = updated.size
                        updated.addAll(toAppend)
                        _queue.value = updated
                        Log.d(TAG, "Adaptive Auto-Queue appended ${toAppend.size} tracks from hybrid taste vector")

                        if (forceAdaptive && previousSize > 0) {
                            playAtIndex(previousSize)
                        }
                    }
                }
            }
        }
    }

    private fun startProgressTracker() {
        progressJob?.cancel()
        progressJob = mainScope.launch {
            while (isActive) {
                exoPlayer?.let { player ->
                    _currentPositionMs.value = player.currentPosition
                    if (player.duration > 0) {
                        _durationMs.value = player.duration
                    }
                    applyCrossfadeVolume(player)
                }
                delay(100L) // 100ms ultra-smooth scrub and synced lyrics updates
            }
        }
    }

    /**
     * Smooth fade transition between tracks: fades the end of the current track out and the
     * start of the next track in, over the number of seconds chosen in Settings (0 = off).
     * Skipped for live radio / unknown duration, very short tracks and repeat-one.
     */
    private fun applyCrossfadeVolume(player: ExoPlayer) {
        val fadeMs = try {
            com.example.PulseMusicApp.instance.settingsManager.crossfadeSeconds.value * 1000L
        } catch (e: Exception) {
            0L
        }
        val duration = player.duration
        val eligible = fadeMs > 0L &&
            duration > fadeMs * 2 &&
            _repeatMode.value != RepeatMode.ONE
        if (!eligible) {
            if (player.volume != 1f) player.volume = 1f
            return
        }
        val position = player.currentPosition.coerceAtLeast(0L)
        val remaining = (duration - position).coerceAtLeast(0L)
        val fadeIn = (position.toFloat() / fadeMs).coerceIn(0f, 1f)
        val fadeOut = (remaining.toFloat() / fadeMs).coerceIn(0f, 1f)
        val target = minOf(fadeIn, fadeOut)
        if (kotlin.math.abs(player.volume - target) > 0.01f) player.volume = target
    }

    private fun stopProgressTracker() {
        progressJob?.cancel()
        progressJob = null
    }
}
