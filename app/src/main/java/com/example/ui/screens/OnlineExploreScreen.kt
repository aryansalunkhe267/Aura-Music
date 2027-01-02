package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import com.example.playback.PlaybackManager
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.api.JioSaavnApiClient
import com.example.data.OnlineMusicCatalog
import androidx.compose.material.icons.filled.Dns
import com.example.api.StreamingApiClient
import com.example.data.PersonalizationRepository
import com.example.data.SongEntity
import com.example.ui.theme.OneUICardElevated
import com.example.ui.theme.OneUIDarkBackground
import com.example.ui.theme.OneUISurfaceDark
import com.example.ui.theme.OneUITextPrimary
import com.example.ui.theme.OneUITextSecondary
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * Online Explore Screen designed to match Spotify & open-source streaming standards.
 * Features:
 * - Zero-Config Spotify Import Quick-Sync action.
 * - Open-Source Piped/Invidious streaming integration with custom instance routing.
 * - Dynamic Personalized Rails ("Made For You", "Based on Recent Listens", "Rediscover Offline Favorites").
 * - Curated Regional Rails ("Punjabi Top 50", "Hindi Trending", "Marathi Top Charts").
 * - Direct lossless downloading into Android's public Music storage.
 */
private data class MoodMix(val id: String, val title: String, val subtitle: String, val query: String)

private data class FeaturedMix(
    val id: String,
    val title: String,
    val subtitle: String,
    val coverUrl: String?,
    val songs: List<SongEntity>
)

private val MOOD_CHIPS = listOf(
    Triple("Chill", "chill relaxing", Color(0xFF2196F3)),
    Triple("Party", "party dance", Color(0xFFE91E63)),
    Triple("Workout", "gym workout energy", Color(0xFFFF5722)),
    Triple("Romantic", "romantic love", Color(0xFFD81B60)),
    Triple("Focus", "lofi focus", Color(0xFF009688)),
    Triple("Sad", "sad heartbreak", Color(0xFF5C6BC0)),
    Triple("Road trip", "road trip drive", Color(0xFFFFA000)),
    Triple("Devotional", "bhajan devotional", Color(0xFF8E24AA))
)

private val CHART_CHIPS = listOf(
    Triple("Top 50 India", "top 50 india", Color(0xFFE53935)),
    Triple("Trending now", "trending today", Color(0xFFFB8C00)),
    Triple("Top Punjabi", "top punjabi", Color(0xFF43A047)),
    Triple("Top Hindi", "top hindi", Color(0xFF1E88E5)),
    Triple("Top Marathi", "top marathi", Color(0xFF8E24AA)),
    Triple("Viral hits", "viral hits", Color(0xFF00ACC1))
)

private val MOOD_MIXES = listOf(
    MoodMix("punjabi_power", "Punjabi Power Hits", "Sidhu, AP Dhillon, Diljit & Karan Aujla", "latest punjabi hit songs"),
    MoodMix("bollywood_romance", "Bollywood Romance", "Arijit Singh, Shreya Ghoshal, Atif Aslam", "bollywood romantic songs arijit singh"),
    MoodMix("marathi_beats", "Dhol Tasha & Marathi Beats", "Ajay-Atul, Zingaat, Malhari", "marathi dhol tasha songs"),
    MoodMix("lofi_chill", "Late Night Lo-Fi", "Calm beats and soothing focus music", "hindi lofi chill songs"),
    MoodMix("gym_energy", "Gym & High Energy", "Punchy Punjabi and rap workout tracks", "punjabi gym workout songs"),
    MoodMix("sufi_ghazal", "Sufi & Ghazal", "Nusrat, Rahat, Jagjit Singh", "sufi ghazal songs"),
    MoodMix("devotional", "Devotional & Aarti", "Bhajans, kirtan and aarti", "bhajan aarti devotional songs")
)

/** Tries the YouTube-based source first, then JioSaavn, so a chart is rarely empty. */
private suspend fun fetchChart(primary: suspend () -> List<SongEntity>, fallbackQuery: String): List<SongEntity> {
    try {
        val r = primary()
        if (r.isNotEmpty()) return r
    } catch (_: Exception) {}
    return try {
        JioSaavnApiClient.api.searchSongs(fallbackQuery, limit = 25).body()?.data?.results
            ?.map { JioSaavnApiClient.mapToSongEntity(it) } ?: emptyList()
    } catch (_: Exception) { emptyList() }
}

@Composable
fun OnlineExploreScreen(
    personalizationRepository: PersonalizationRepository,
    currentPlayingSongId: Long?,
    onPlayTrack: (SongEntity, List<SongEntity>) -> Unit,
    onDownloadTrack: (SongEntity) -> Unit,
    downloadProgressMap: Map<Long, Int>,
    onOpenSpotifySync: () -> Unit,
    onOpenServerSettings: () -> Unit = {},
    refreshTrigger: Long = 0L,
    focusSearchTrigger: Int = 0,
    homeTrigger: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(focusSearchTrigger) { if (focusSearchTrigger > 0) { delay(150); try { searchFocus.requestFocus() } catch (_: Exception) {} } }
    var showStats by remember { mutableStateOf(false) }
    var showWrapped by remember { mutableStateOf(false) }
    val chartCovers = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    LaunchedEffect(Unit) {
        CHART_CHIPS.forEach { (_, q, _) ->
            launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val r = com.example.api.JioSaavnApiClient.api.searchPlaylists(q, limit = 3).body()?.data?.results?.firstOrNull()
                    val u = r?.image?.lastOrNull()?.url
                    if (u != null) chartCovers[q] = u
                } catch (_: Exception) {}
            }
        }
    }
    var openArtist by remember { mutableStateOf<com.example.api.ArtistInfo?>(null) }
    var searchArtistCard by remember { mutableStateOf<com.example.api.ArtistInfo?>(null) }
    val homeArtists = remember { mutableStateOf<List<com.example.api.ArtistInfo>>(emptyList()) }
    val myArtists = remember { mutableStateOf<List<com.example.api.ArtistInfo>>(emptyList()) }
    LaunchedEffect(refreshTrigger) {
        try {
            val names = personalizationRepository.computeTasteVector().topArtists.map { it.artist }
                .flatMap { it.split(",", "&") }.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(8)
            myArtists.value = kotlinx.coroutines.coroutineScope {
                names.map { n -> async { com.example.api.ExploreSearch.artist(n) } }.map { it.await() }
            }.filterNotNull()
        } catch (_: Exception) {}
    }
    LaunchedEffect(Unit) {
        val names = listOf("Arjan Dhillon", "Sidhu Moose Wala", "Diljit Dosanjh", "Karan Aujla", "AP Dhillon", "Shubh",
            "Arijit Singh", "Yo Yo Honey Singh", "Badshah", "Atif Aslam", "Shreya Ghoshal", "Jubin Nautiyal", "Neha Kakkar", "Guru Randhawa")
        val found = kotlinx.coroutines.coroutineScope {
            names.map { n -> async { com.example.api.ExploreSearch.artist(n) } }.map { it.await() }
        }
        homeArtists.value = found.filterNotNull()
    }
    LaunchedEffect(homeTrigger) { if (homeTrigger > 0) { searchQuery = ""; openArtist = null; focusManager.clearFocus() } }
    LaunchedEffect(searchQuery) {
        searchArtistCard = null
        val q = searchQuery.trim()
        if (q.length >= 3) {
            delay(500)
            searchArtistCard = com.example.api.ExploreSearch.artist(q)
        }
    }

    var isSearchingOnline by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<SongEntity>>(emptyList()) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    // Dynamic Personalized Rails state
    var madeForYouTracks by remember { mutableStateOf<List<SongEntity>>(emptyList()) }
    var recentListensTracks by remember { mutableStateOf<List<SongEntity>>(emptyList()) }
    var rediscoverOfflineTracks by remember { mutableStateOf<List<SongEntity>>(emptyList()) }

    // Real trending charts state dynamically wired to NewPipeExtractor
    var punjabiTop50 by remember { mutableStateOf<List<SongEntity>>(emptyList()) }
    var hindiTrending by remember { mutableStateOf<List<SongEntity>>(emptyList()) }
    var marathiTopCharts by remember { mutableStateOf<List<SongEntity>>(emptyList()) }
    var featuredMixes by remember { mutableStateOf<List<FeaturedMix>>(emptyList()) }
    var isLoadingRails by remember { mutableStateOf(true) }
    var retryTick by remember { mutableStateOf(0) }

    // Load personalized rails from taste vector and fetch real NewPipeExtractor trending charts
    LaunchedEffect(refreshTrigger, retryTick) {
        isLoadingRails = true
        val rails = personalizationRepository.getPersonalizedRails()
        madeForYouTracks = rails.madeForYou
        recentListensTracks = rails.basedOnRecentListens
        rediscoverOfflineTracks = rails.rediscoverOffline

        val jobs = mutableListOf<Job>()
        jobs += coroutineScope.launch {
            val r = fetchChart({ StreamingApiClient.fetchTrendingPunjabiCharts() }, "top punjabi songs")
            if (r.isNotEmpty()) punjabiTop50 = r
        }
        jobs += coroutineScope.launch {
            val r = fetchChart({ StreamingApiClient.fetchTrendingHindiCharts() }, "top bollywood hindi songs")
            if (r.isNotEmpty()) hindiTrending = r
        }
        jobs += coroutineScope.launch {
            val r = fetchChart({ StreamingApiClient.fetchTrendingMarathiCharts() }, "top marathi songs")
            if (r.isNotEmpty()) marathiTopCharts = r
        }
        // Featured mixes are real searches, so every card holds real, playable songs
        for (mix in MOOD_MIXES) {
            jobs += coroutineScope.launch {
                val songs = fetchChart({ StreamingApiClient.searchSongs(mix.query) }, mix.query)
                if (songs.isNotEmpty()) {
                    val loaded = FeaturedMix(
                        id = mix.id,
                        title = mix.title,
                        subtitle = mix.subtitle,
                        coverUrl = songs.firstNotNullOfOrNull { it.coverArtUrl ?: it.albumArtUri },
                        songs = songs.take(40)
                    )
                    val order = MOOD_MIXES.map { it.id }
                    featuredMixes = (featuredMixes.filter { it.id != mix.id } + loaded)
                        .sortedBy { order.indexOf(it.id) }
                }
            }
        }
        jobs.forEach { it.join() }
        isLoadingRails = false
    }

    // Dynamic multi-source search with debounce
    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) {
            searchResults = emptyList()
            isSearchingOnline = false
            return@LaunchedEffect
        }

        searchJob?.cancel()
        searchJob = coroutineScope.launch {
            delay(350L) // Debounce
            isSearchingOnline = true
            var foundItems = emptyList<SongEntity>()
            try {
                // 1. Direct native in-app search via NewPipeExtractor
                val directResults = com.example.api.ExploreSearch.songs(q)
                if (directResults.isNotEmpty()) {
                    foundItems = directResults
                }
            } catch (_: Exception) {}

            if (foundItems.isEmpty()) {
                try {
                    // 2. Fallback to regional API
                    val response = JioSaavnApiClient.api.searchSongs(q, limit = 25, languages = "punjabi,hindi,marathi")
                    val items = response.body()?.data?.results ?: emptyList()
                    if (items.isNotEmpty()) {
                        foundItems = items.map { JioSaavnApiClient.mapToSongEntity(it) }
                    }
                } catch (_: Exception) {}
            }

            searchResults = foundItems
            isSearchingOnline = false
        }
    }

    Box(modifier = modifier.fillMaxSize().background(OneUIDarkBackground)) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OneUIDarkBackground)
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onOpenSpotifySync,
                modifier = Modifier
                    .padding(end = 12.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), shape = CircleShape)
                    .size(42.dp)
                    .testTag("profile_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = "Profile / Sign in",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Explore & Stream",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = OneUITextPrimary
                )
                Text(
                    text = "Discover and stream",
                    fontSize = 12.sp,
                    color = OneUITextSecondary
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onOpenServerSettings,
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), shape = CircleShape)
                        .size(40.dp)
                        .testTag("server_settings_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Dns,
                        contentDescription = "Server Settings",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }

            }
        }

        // Search Input Field
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search songs, artists, Punjabi, Bollywood, Marathi...", fontSize = 13.sp) },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear", tint = OneUITextSecondary)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = OneUISurfaceDark,
                unfocusedContainerColor = OneUISurfaceDark,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = Color.Transparent,
                focusedTextColor = OneUITextPrimary,
                unfocusedTextColor = OneUITextPrimary
            ),
            modifier = Modifier
                .focusRequester(searchFocus)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("online_search_field")
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Main Body: Search Results OR Categorized & Personalized Rails
        if (searchQuery.isNotBlank()) {
            // Search Mode View
            if (isSearchingOnline) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        com.example.ui.components.HeartbeatLoader()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Searching…", color = OneUITextSecondary, fontSize = 13.sp)
                    }
                }
            } else if (searchResults.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No tracks found for \"$searchQuery\"", color = OneUITextSecondary, fontSize = 14.sp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 140.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Text(
                            text = "${searchResults.size} Songs Found",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                    searchArtistCard?.let { a ->
                        item { ArtistRowCard(a) { openArtist = a } }
                    }
                    items(searchResults, key = { it.id }) { song ->
                        OnlineTrackRowItem(
                            song = song,
                            isCurrentPlaying = song.id == currentPlayingSongId,
                            downloadProgress = downloadProgressMap[song.id],
                            onPlay = { onPlayTrack(song, searchResults) },
                            onDownload = { onDownloadTrack(song) }
                        )
                    }
                }
            }
        } else {
            // Standard Explore Rails View
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 150.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                if (myArtists.value.isNotEmpty()) {
                    item {
                        ExploreRailHeader(title = "Your top artists", subtitle = "Based on what you play")
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(myArtists.value, key = { "mine_${it.name}" }) { a -> ArtistCircle(a) { openArtist = a } }
                        }
                        Spacer(modifier = Modifier.height(18.dp))
                    }
                }
                item {
                    ExploreRailHeader(title = "Charts", subtitle = "Playlists that are popular right now")
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(CHART_CHIPS, key = { it.first }) { (label, query, color) ->
                            Column(Modifier.width(150.dp).clickable { PlaybackManager.playChart(query, label) }) {
                                Box(
                                    Modifier.size(150.dp).clip(RoundedCornerShape(10.dp))
                                        .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.45f))))
                                ) {
                                    val cover = chartCovers[query]
                                    if (cover != null) AsyncImage(
                                        model = cover, contentDescription = label,
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Text(
                                        label.uppercase(), fontSize = 17.sp, fontWeight = FontWeight.Black, color = Color.White,
                                        modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
                                Text("Playlist", fontSize = 11.sp, color = Color(0xFFB0B0B6))
                            }
                        }
                        item {
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(Color(0xFF5B2EFF), Color(0xFFBF5AF2))))
                                    .clickable { showWrapped = true }.padding(horizontal = 22.dp, vertical = 62.dp)
                            ) { Text("Your Wrapped", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                        }
                        item {
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xFF2A2A2E))
                                    .clickable { showStats = true }.padding(horizontal = 22.dp, vertical = 62.dp)
                            ) { Text("Your stats", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                }
                item {
                    ExploreRailHeader(title = "Moods", subtitle = "Tap for an endless mix")
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(MOOD_CHIPS, key = { it.first }) { (label, query, color) ->
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(16.dp))
                                    .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.55f))))
                                    .clickable { PlaybackManager.startMoodQueue(query, label) }
                                    .padding(horizontal = 22.dp, vertical = 18.dp)
                            ) { Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                }
                if (homeArtists.value.isNotEmpty()) {
                    item {
                        ExploreRailHeader(title = "Artists", subtitle = "Tap an artist for all their songs")
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(homeArtists.value, key = { "artist_${it.name}" }) { a ->
                                ArtistCircle(a) { openArtist = a }
                            }
                        }
                    }
                }
                // Spotify Zero-Config Sync Banner Card
                // Rail 1: ✨ Made For You (Dynamic Personalization)
                if (madeForYouTracks.isNotEmpty()) {
                    item {
                        ExploreRailHeader(
                            title = "✨ Made For You",
                            subtitle = "Personalized from your Spotify & listening taste profile"
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(madeForYouTracks, key = { "mfy_${it.id}" }) { song ->
                                OnlineTrackCard(
                                    song = song,
                                    isCurrentPlaying = song.id == currentPlayingSongId,
                                    downloadProgress = downloadProgressMap[song.id],
                                    onPlay = { onPlayTrack(song, madeForYouTracks) },
                                    onDownload = { onDownloadTrack(song) }
                                )
                            }
                        }
                    }
                }

                // Rail 2: 🎧 Based on Recent Listens (Rolling 14-Day History)
                if (recentListensTracks.isNotEmpty()) {
                    item {
                        ExploreRailHeader(
                            title = "🎧 Based on Recent Listens",
                            subtitle = "Dynamic recommendations based on your recent 14-day history"
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(recentListensTracks, key = { "rec_${it.id}" }) { song ->
                                OnlineTrackCard(
                                    song = song,
                                    isCurrentPlaying = song.id == currentPlayingSongId,
                                    downloadProgress = downloadProgressMap[song.id],
                                    onPlay = { onPlayTrack(song, recentListensTracks) },
                                    onDownload = { onDownloadTrack(song) }
                                )
                            }
                        }
                    }
                }

                // Rail 3: 🔁 Rediscover Offline Favorites
                if (rediscoverOfflineTracks.isNotEmpty()) {
                    item {
                        ExploreRailHeader(
                            title = "🔁 Rediscover Offline Favorites",
                            subtitle = "Top tracks from your local device storage"
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(rediscoverOfflineTracks, key = { "off_${it.id}" }) { song ->
                                OnlineTrackCard(
                                    song = song,
                                    isCurrentPlaying = song.id == currentPlayingSongId,
                                    downloadProgress = downloadProgressMap[song.id],
                                    onPlay = { onPlayTrack(song, rediscoverOfflineTracks) },
                                    onDownload = { onDownloadTrack(song) }
                                )
                            }
                        }
                    }
                }

                // Loading / offline state so empty section titles never hang around with nothing under them
                val chartsEmpty = punjabiTop50.isEmpty() && hindiTrending.isEmpty() &&
                    marathiTopCharts.isEmpty() && featuredMixes.isEmpty()
                if (chartsEmpty) item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillParentMaxHeight(0.7f)
                            .padding(horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (isLoadingRails) {
                            com.example.ui.components.HeartbeatLoader()
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Loading…", color = OneUITextSecondary, fontSize = 13.sp)
                        } else {
                            Text("Couldn't load online songs", color = OneUITextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Check your internet connection and try again.", color = OneUITextSecondary, fontSize = 12.sp)
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(onClick = { retryTick++ }) { Text("Retry") }
                        }
                    }
                }

                // Rail 4: 🔥 Punjabi Top 50 (Regional Prioritization)
                if (punjabiTop50.isNotEmpty()) item {
                    ExploreRailHeader(
                        title = "🔥 Punjabi Top 50",
                        subtitle = "Trending Punjabi hits, Sidhu Moose Wala, AP Dhillon, Karan Aujla"
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(punjabiTop50, key = { "pun_${it.id}" }) { song ->
                            OnlineTrackCard(
                                song = song,
                                isCurrentPlaying = song.id == currentPlayingSongId,
                                downloadProgress = downloadProgressMap[song.id],
                                onPlay = { onPlayTrack(song, punjabiTop50) },
                                onDownload = { onDownloadTrack(song) }
                            )
                        }
                    }
                }

                // Rail 5: 🏆 Hindi Trending
                if (hindiTrending.isNotEmpty()) item {
                    ExploreRailHeader(
                        title = "🏆 Hindi Trending",
                        subtitle = "Top Bollywood hits & romantic soundtracks"
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(hindiTrending, key = { _, s -> "hin_${s.id}" }) { index, song ->
                            OnlineTrackCard(
                                song = song,
                                isCurrentPlaying = song.id == currentPlayingSongId,
                                downloadProgress = downloadProgressMap[song.id],
                                rankBadge = "#${index + 1}",
                                onPlay = { onPlayTrack(song, hindiTrending) },
                                onDownload = { onDownloadTrack(song) }
                            )
                        }
                    }
                }

                // Rail 6: ⚡ Marathi Top Charts
                if (marathiTopCharts.isNotEmpty()) item {
                    ExploreRailHeader(
                        title = "⚡ Marathi Top Charts",
                        subtitle = "Dhol Tasha, Ajay-Atul classics & modern energy"
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(marathiTopCharts, key = { "mar_${it.id}" }) { song ->
                            OnlineTrackCard(
                                song = song,
                                isCurrentPlaying = song.id == currentPlayingSongId,
                                downloadProgress = downloadProgressMap[song.id],
                                isNew = true,
                                onPlay = { onPlayTrack(song, marathiTopCharts) },
                                onDownload = { onDownloadTrack(song) }
                            )
                        }
                    }
                }

                // Rail 7: 🎧 Featured Playlists
                if (featuredMixes.isNotEmpty()) item {
                    ExploreRailHeader(
                        title = "🎧 Featured Playlists",
                        subtitle = "Curated mood mixes & regional collections"
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(featuredMixes, key = { it.id }) { playlist ->
                            FeaturedPlaylistCard(
                                playlist = playlist,
                                onClick = {
                                    if (playlist.songs.isNotEmpty()) {
                                        onPlayTrack(playlist.songs.first(), playlist.songs)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
    if (showWrapped) {
        val wctx = androidx.compose.ui.platform.LocalContext.current
        com.example.ui.components.WrappedDialog(
            musicDao = com.example.data.MusicDatabase.getDatabase(wctx).musicDao(),
            onDismiss = { showWrapped = false }
        )
    }
    if (showStats) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        com.example.ui.components.ListeningStatsSheet(
            musicDao = com.example.data.MusicDatabase.getDatabase(ctx).musicDao(),
            onDismiss = { showStats = false }
        )
    }
    openArtist?.let { a ->
        com.example.ui.screens.ArtistPage(
            name = a.name,
            imageUrl = a.imageUrl,
            currentPlayingSongId = currentPlayingSongId,
            downloadProgressMap = downloadProgressMap,
            onBack = { openArtist = null },
            onPlayTrack = onPlayTrack,
            onDownloadTrack = onDownloadTrack
        )
    }
    }
}

@Composable
private fun ExploreRailHeader(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(horizontal = 16.dp)) {
        Text(
            text = title,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            color = OneUITextPrimary
        )
        Text(
            text = subtitle,
            fontSize = 12.sp,
            color = OneUITextSecondary
        )
    }
}

/**
 * Spotify / JioSaavn style square music card with image, overlay play button, and download button.
 */
@Composable
private fun OnlineTrackCard(
    song: SongEntity,
    isCurrentPlaying: Boolean,
    downloadProgress: Int?,
    rankBadge: String? = null,
    isNew: Boolean = false,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OneUICardElevated,
        modifier = modifier
            .width(148.dp)
            .clickable(onClick = onPlay)
            .testTag("online_card_${song.id}")
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .size(128.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(OneUISurfaceDark)
            ) {
                AsyncImage(
                    model = song.albumArtUri ?: song.coverArtUrl,
                    contentDescription = song.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // Optional Rank Badge (Top Charts)
                if (rankBadge != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.75f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = rankBadge,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                // Optional "NEW" Badge
                if (isNew) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "NEW",
                            color = Color.Black,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                // Overlay Play Indicator
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(if (isCurrentPlaying) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play",
                        tint = if (isCurrentPlaying) Color.Black else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Title & Artist
            Text(
                text = song.title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (isCurrentPlaying) MaterialTheme.colorScheme.primary else OneUITextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = song.artist,
                fontSize = 11.sp,
                color = OneUITextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Native Download Action Button with progress feedback
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "320 kbps",
                    fontSize = 10.sp,
                    color = OneUITextSecondary.copy(alpha = 0.7f),
                    fontWeight = FontWeight.SemiBold
                )

                IconButton(
                    onClick = onDownload,
                    modifier = Modifier.size(28.dp).testTag("download_btn_${song.id}")
                ) {
                    when {
                        song.isDownloaded || downloadProgress == 100 -> {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Downloaded",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        downloadProgress != null && downloadProgress in 1..99 -> {
                            CircularProgressIndicator(
                                progress = { downloadProgress / 100f },
                                modifier = Modifier.size(16.dp),
                                color = MaterialTheme.colorScheme.primary,
                                strokeWidth = 2.dp
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "Download",
                                tint = OneUITextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Featured playlist wide card with cover artwork, title, and track count.
 */
@Composable
private fun FeaturedPlaylistCard(
    playlist: FeaturedMix,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OneUICardElevated,
        modifier = modifier
            .width(180.dp)
            .clickable(onClick = onClick)
            .testTag("playlist_card_${playlist.id}")
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(OneUISurfaceDark)
            ) {
                AsyncImage(
                    model = playlist.coverUrl ?: playlist.songs.firstOrNull()?.let { it.coverArtUrl ?: it.albumArtUri },
                    contentDescription = playlist.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play Playlist",
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = playlist.title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = OneUITextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = playlist.subtitle,
                fontSize = 11.sp,
                color = OneUITextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "${playlist.songs.size} Tracks",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

/**
 * Single search result row item in online search view.
 */
@Composable
internal fun OnlineTrackRowItem(
    song: SongEntity,
    isCurrentPlaying: Boolean,
    downloadProgress: Int?,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OneUICardElevated,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .testTag("online_row_${song.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = song.albumArtUri ?: song.coverArtUrl,
                contentDescription = song.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(OneUISurfaceDark)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isCurrentPlaying) MaterialTheme.colorScheme.primary else OneUITextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${song.artist} • ${song.album}",
                    fontSize = 12.sp,
                    color = OneUITextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onDownload,
                modifier = Modifier.size(36.dp).testTag("download_row_btn_${song.id}")
            ) {
                when {
                    song.isDownloaded -> {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Downloaded",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    downloadProgress != null && downloadProgress in 1..99 -> {
                        CircularProgressIndicator(
                            progress = { downloadProgress / 100f },
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.dp
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Download 320kbps",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun ArtistCircle(artist: com.example.api.ArtistInfo, onClick: () -> Unit) {
    Column(
        modifier = Modifier.width(96.dp).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(88.dp).clip(CircleShape).background(OneUICardElevated),
            contentAlignment = Alignment.Center
        ) {
            if (!artist.imageUrl.isNullOrBlank()) {
                coil.compose.AsyncImage(
                    model = artist.imageUrl, contentDescription = artist.name,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(artist.name.take(1), fontSize = 30.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            artist.name, fontSize = 12.sp, color = OneUITextPrimary, fontWeight = FontWeight.Medium,
            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun ArtistRowCard(artist: com.example.api.ArtistInfo, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), color = OneUICardElevated, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(56.dp).clip(CircleShape).background(Color(0xFF2A2A2E)), contentAlignment = Alignment.Center) {
                if (!artist.imageUrl.isNullOrBlank()) {
                    coil.compose.AsyncImage(
                        model = artist.imageUrl, contentDescription = artist.name,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(artist.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = OneUITextPrimary)
                Text("Artist", fontSize = 12.sp, color = OneUITextSecondary)
            }
        }
    }
}
