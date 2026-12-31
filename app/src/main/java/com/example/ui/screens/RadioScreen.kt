package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.api.RadioApiClient
import com.example.api.RadioStationItem
import com.example.playback.PlaybackManager
import com.example.playback.RadioRecorder
import com.example.ui.theme.OneUICardElevated
import com.example.ui.theme.OneUIDarkBackground
import com.example.ui.theme.OneUISurfaceDark
import com.example.ui.theme.OneUITextPrimary
import com.example.ui.theme.OneUITextSecondary
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun RadioScreen(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var selectedCountry by remember { mutableStateOf("India") }
    var selectedLanguage by remember { mutableStateOf("All") }

    var stations by remember { mutableStateOf<List<RadioStationItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    // Recording state
    var recordingStationId by remember { mutableStateOf<String?>(null) }
    var recordingElapsedSec by remember { mutableIntStateOf(0) }

    // Custom Radio Stream Input Dialog
    var showCustomStreamDialog by remember { mutableStateOf(false) }
    var customStationName by remember { mutableStateOf("") }
    var customStreamUrl by remember { mutableStateOf("") }

    val currentPlayingSong by PlaybackManager.currentSong.collectAsStateWithLifecycle()
    var showTuner by remember { mutableStateOf(false) }
    val homeMode = searchQuery.isBlank()
    var recent by remember { mutableStateOf(loadRecentStations(context)) }
    fun playStation(st: RadioStationItem) {
        saveRecentStation(context, st)
        recent = loadRecentStations(context)
        PlaybackManager.playRadioStation(st)
    }

    fun loadStations(query: String = searchQuery) {
        searchJob?.cancel()
        searchJob = coroutineScope.launch {
            isLoading = true
            val langParam = if (selectedLanguage == "All") "" else selectedLanguage
            val countryParam = if (selectedCountry == "All") "" else selectedCountry

            var found = RadioApiClient.searchStations(
                query = query,
                country = countryParam,
                language = langParam,
                limit = 150
            )
            // Nothing with that name? Try it as a genre / tag (e.g. "punjabi", "bollywood", "90s")
            if (found.isEmpty() && query.isNotBlank()) {
                found = RadioApiClient.searchStations(tag = query, country = countryParam, language = langParam, limit = 150)
            }
            val q = query.trim().lowercase()
            val mine = loadCustomStations(context).filter { q.isBlank() || it.name.lowercase().contains(q) }
            stations = mine + found.filter { f -> mine.none { it.streamUrl == f.streamUrl } }
            isLoading = false
        }
    }

    LaunchedEffect(selectedCountry, selectedLanguage) {
        loadStations()
    }

    LaunchedEffect(searchQuery) {
        if (searchQuery.isNotBlank()) {
            delay(350L) // Debounce
            loadStations(searchQuery)
        } else {
            loadStations("")
        }
    }

    if (showTuner) {
        AlertDialog(
            onDismissRequest = { showTuner = false },
            containerColor = OneUICardElevated,
            title = { Text("Tune by frequency", color = OneUITextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("Drag the dial sideways - stations on that frequency appear in the list.", fontSize = 12.sp, color = OneUITextSecondary)
                    Spacer(Modifier.height(12.dp))
                    com.example.ui.components.FmTuner(onTuned = { searchQuery = it })
                }
            },
            confirmButton = { TextButton(onClick = { showTuner = false }) { Text("Done") } }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OneUIDarkBackground)
            .testTag("radio_screen")
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
        // Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Sensors,
                    contentDescription = null,
                    tint = Color(0xFFFF3B5C),
                    modifier = Modifier.size(30.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Radio",
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = OneUITextPrimary
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Stations, genres or frequency (e.g. 91.1)", fontSize = 13.sp) },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null, tint = OneUITextSecondary)
                },
                trailingIcon = {
                    IconButton(onClick = { showTuner = true }) {
                        Icon(Icons.Default.Tune, contentDescription = "Tune by frequency", tint = MaterialTheme.colorScheme.primary)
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
                modifier = Modifier.fillMaxWidth().testTag("radio_search_input")
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (!homeMode) {
            // Country Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("India", "All", "United States", "United Kingdom", "Canada").forEach { country ->
                    FilterChip(
                        selected = selectedCountry == country,
                        onClick = { selectedCountry = country },
                        label = { Text(country, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = Color.Black,
                            containerColor = OneUICardElevated,
                            labelColor = OneUITextSecondary
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Language Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("All", "Punjabi", "Hindi", "Marathi", "English", "Urdu").forEach { lang ->
                    FilterChip(
                        selected = selectedLanguage == lang,
                        onClick = { selectedLanguage = lang },
                        label = { Text(lang, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OneUISurfaceDark,
                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                            containerColor = OneUICardElevated,
                            labelColor = OneUITextSecondary
                        )
                    )
                }
            }
            }
        }

        // Active Recording Banner
        AnimatedVisibility(visible = recordingStationId != null) {
            Surface(
                color = Color(0xFFFF2A6D).copy(alpha = 0.15f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.FiberManualRecord,
                            contentDescription = "Recording",
                            tint = Color(0xFFFF2A6D),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Recording live broadcast: ${recordingElapsedSec}s",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = OneUITextPrimary
                        )
                    }

                    IconButton(
                        onClick = {
                            RadioRecorder.stopRecording()
                            recordingStationId = null
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Stop Recording", tint = Color(0xFFFF2A6D))
                    }
                }
            }
        }

        // Stations List
        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 120.dp),
                contentAlignment = Alignment.Center
            ) {
                com.example.ui.components.HeartbeatLoader()
            }
        } else if (stations.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 120.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "No radio stations found for this query",
                        fontSize = 14.sp,
                        color = OneUITextSecondary
                    )
                    if (searchQuery.isNotBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(onClick = { PlaybackManager.playOnlineMix(searchQuery.trim()) }) {
                            Text("Play \"${searchQuery.trim()}\" songs instead")
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 120.dp),
                contentPadding = PaddingValues(bottom = 90.dp)
            ) {
                if (homeMode) {
                    item { RadioHomeHeader(stations = stations, recent = recent, onPlay = { playStation(it) }, onGenre = { searchQuery = it }) }
                }
                items(stations, key = { it.id }) { station ->
                    val isPlayingThis = currentPlayingSong?.streamUrl == station.streamUrl
                    val isRecordingThis = recordingStationId == station.id

                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isPlayingThis) OneUISurfaceDark else OneUICardElevated
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp)
                            .clickable {
                                playStation(station)
                            }
                            .testTag("radio_station_card_${station.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Favicon
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(OneUISurfaceDark),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!station.favicon.isNullOrBlank()) {
                                    AsyncImage(
                                        model = station.favicon,
                                        contentDescription = station.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Radio,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            // Station details
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = station.name,
                                    fontSize = 14.sp,
                                    fontWeight = if (isPlayingThis) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (isPlayingThis) MaterialTheme.colorScheme.primary else OneUITextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${station.language ?: "Global"} • ${station.country ?: "Internet"}",
                                    fontSize = 11.sp,
                                    color = OneUITextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (station.bitrate > 0 || !station.codec.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "${if (station.bitrate > 0) "${station.bitrate} kbps • " else ""}${station.codec ?: "Stream"}",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                                    )
                                }
                            }

                            // Record Audio Stream Button
                            IconButton(
                                onClick = {
                                    if (isRecordingThis) {
                                        RadioRecorder.stopRecording()
                                        recordingStationId = null
                                    } else {
                                        recordingStationId = station.id
                                        recordingElapsedSec = 0
                                        coroutineScope.launch {
                                            Toast.makeText(context, "Recording live stream (30s)...", Toast.LENGTH_SHORT).show()
                                            val savedFile = RadioRecorder.recordStationStream(
                                                context = context,
                                                stationName = station.name,
                                                streamUrl = station.streamUrl,
                                                durationSeconds = 30,
                                                onProgress = { sec -> recordingElapsedSec = sec }
                                            )
                                            recordingStationId = null
                                            if (savedFile != null && savedFile.exists()) {
                                                Toast.makeText(context, "Saved recording: ${savedFile.name}", Toast.LENGTH_LONG).show()
                                            } else {
                                                Toast.makeText(context, "Stream recording ended", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .background(
                                        if (isRecordingThis) Color(0xFFFF2A6D).copy(alpha = 0.2f) else Color.Transparent,
                                        CircleShape
                                    )
                            ) {
                                Icon(
                                    imageVector = if (isRecordingThis) Icons.Default.Stop else Icons.Default.Mic,
                                    contentDescription = "Record Stream",
                                    tint = if (isRecordingThis) Color(0xFFFF2A6D) else OneUITextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            // Play button
                            IconButton(
                                onClick = { PlaybackManager.playRadioStation(station) },
                                modifier = Modifier
                                    .background(
                                        if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                        CircleShape
                                    )
                                    .size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Play Station",
                                    tint = if (isPlayingThis) Color.Black else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Floating Action Button to enter custom radio stream URL
    FloatingActionButton(
        onClick = { showCustomStreamDialog = true },
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = Color.Black,
        shape = CircleShape,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 20.dp, bottom = 125.dp)
            .size(56.dp)
            .testTag("custom_radio_stream_fab")
    ) {
        Icon(Icons.Default.Add, contentDescription = "Add Custom Radio Stream", modifier = Modifier.size(28.dp))
    }

    // Custom Radio Stream Dialog
    if (showCustomStreamDialog) {
        Dialog(onDismissRequest = { showCustomStreamDialog = false }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = OneUICardElevated,
                modifier = Modifier.fillMaxWidth().testTag("custom_stream_dialog")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Text(
                        text = "Add Custom Radio Stream",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = OneUITextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Type or paste an internet radio stream URL (MP3, AAC, HLS / M3U8, Icecast).",
                        fontSize = 12.sp,
                        color = OneUITextSecondary
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedTextField(
                        value = customStationName,
                        onValueChange = { customStationName = it },
                        placeholder = { Text("Station Name (e.g. My Favorite FM)", fontSize = 13.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = OneUITextPrimary,
                            unfocusedTextColor = OneUITextPrimary,
                            focusedBorderColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("custom_station_name_input")
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = customStreamUrl,
                        onValueChange = { customStreamUrl = it },
                        placeholder = { Text("Stream URL (https://...)", fontSize = 13.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = OneUITextPrimary,
                            unfocusedTextColor = OneUITextPrimary,
                            focusedBorderColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("custom_station_url_input")
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showCustomStreamDialog = false }) {
                            Text("Cancel", color = OneUITextSecondary)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val url = customStreamUrl.trim()
                                if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                                    val customItem = RadioStationItem(
                                        id = "custom_${System.currentTimeMillis()}",
                                        name = customStationName.trim().ifBlank { "Custom Radio Stream" },
                                        streamUrl = url,
                                        country = "Custom",
                                        language = "Internet",
                                        codec = "Stream",
                                        bitrate = 128
                                    )
                                    saveCustomStation(context, customItem)
                                    stations = listOf(customItem) + stations
                                    PlaybackManager.playRadioStation(customItem)
                                    Toast.makeText(context, "Streaming: ${customItem.name}", Toast.LENGTH_SHORT).show()
                                    showCustomStreamDialog = false
                                    customStationName = ""
                                    customStreamUrl = ""
                                } else {
                                    Toast.makeText(context, "Please enter a valid http/https stream URL", Toast.LENGTH_SHORT).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("play_custom_stream_btn")
                        ) {
                            Text("Play Stream", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
}


private const val CUSTOM_PREFS = "pulse_custom_radio"

private fun loadCustomStations(context: android.content.Context): List<RadioStationItem> = try {
    val arr = org.json.JSONArray(context.getSharedPreferences(CUSTOM_PREFS, android.content.Context.MODE_PRIVATE).getString("list", "[]"))
    (0 until arr.length()).map {
        val o = arr.getJSONObject(it)
        RadioStationItem(
            id = o.getString("id"), name = o.getString("name"), streamUrl = o.getString("url"),
            country = "My station", language = "Internet", codec = "Stream", bitrate = 128
        )
    }
} catch (e: Exception) { emptyList() }

private fun saveCustomStation(context: android.content.Context, item: RadioStationItem) {
    try {
        val prefs = context.getSharedPreferences(CUSTOM_PREFS, android.content.Context.MODE_PRIVATE)
        val arr = org.json.JSONArray(prefs.getString("list", "[]"))
        arr.put(org.json.JSONObject().put("id", item.id).put("name", item.name).put("url", item.streamUrl))
        prefs.edit().putString("list", arr.toString()).apply()
    } catch (_: Exception) {}
}


private const val RECENT_PREFS = "pulse_recent_radio"

private fun loadRecentStations(context: android.content.Context): List<RadioStationItem> = try {
    val arr = org.json.JSONArray(context.getSharedPreferences(RECENT_PREFS, android.content.Context.MODE_PRIVATE).getString("list", "[]"))
    (0 until arr.length()).map {
        val o = arr.getJSONObject(it)
        RadioStationItem(
            id = o.getString("id"), name = o.getString("name"), streamUrl = o.getString("url"),
            favicon = o.optString("fav").takeIf { f -> f.isNotBlank() },
            country = o.optString("country"), language = o.optString("lang"), codec = o.optString("codec"), bitrate = o.optInt("br")
        )
    }
} catch (e: Exception) { emptyList() }

private fun saveRecentStation(context: android.content.Context, st: RadioStationItem) {
    try {
        val cur = loadRecentStations(context).filter { it.streamUrl != st.streamUrl }
        val list = (listOf(st) + cur).take(12)
        val arr = org.json.JSONArray()
        list.forEach {
            arr.put(
                org.json.JSONObject().put("id", it.id).put("name", it.name).put("url", it.streamUrl)
                    .put("fav", it.favicon ?: "").put("country", it.country ?: "").put("lang", it.language ?: "")
                    .put("codec", it.codec ?: "").put("br", it.bitrate)
            )
        }
        context.getSharedPreferences(RECENT_PREFS, android.content.Context.MODE_PRIVATE).edit().putString("list", arr.toString()).apply()
    } catch (_: Exception) {}
}

private val GENRE_TILES = listOf(
    "Bollywood" to Color(0xFFE91E63), "Punjabi" to Color(0xFFFF9800), "Hindi" to Color(0xFF3F51B5),
    "Marathi" to Color(0xFF009688), "Devotional" to Color(0xFFFFB300), "Sufi" to Color(0xFF8E24AA),
    "Pop" to Color(0xFF00ACC1), "Rock" to Color(0xFFD32F2F), "Hip-Hop" to Color(0xFF455A64),
    "Classical" to Color(0xFF6D4C41), "Jazz" to Color(0xFF1E88E5), "News" to Color(0xFF43A047),
    "Lo-fi" to Color(0xFF7E57C2), "Retro" to Color(0xFFEF6C00)
)

/** Apple Music x Zeno style radio home: big featured cards, recently played and genre tiles. */
@Composable
private fun RadioHomeHeader(
    stations: List<RadioStationItem>,
    recent: List<RadioStationItem>,
    onPlay: (RadioStationItem) -> Unit,
    onGenre: (String) -> Unit
) {
    val heroColors = listOf(Color(0xFFFF3B5C), Color(0xFF7C4DFF), Color(0xFF00B8D4), Color(0xFFFF9100), Color(0xFF00C853), Color(0xFFE040FB))
    Column(modifier = Modifier.fillMaxWidth()) {
        if (stations.isNotEmpty()) {
            Text("Featured stations", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = OneUITextPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(stations.take(8), key = { "hero_${it.id}" }) { st ->
                    val i = stations.indexOf(st)
                    Box(
                        modifier = Modifier
                            .width(250.dp).height(150.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Brush.linearGradient(listOf(heroColors[i % heroColors.size], Color(0xFF111114))))
                            .clickable { onPlay(st) }
                            .padding(16.dp)
                    ) {
                        Column(modifier = Modifier.align(Alignment.TopStart)) {
                            Text("LIVE", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = Color.White.copy(alpha = 0.85f))
                            Spacer(Modifier.height(4.dp))
                            Text(st.name, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text("${st.language ?: "Radio"} • ${st.country ?: ""}", fontSize = 12.sp, color = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.align(Alignment.BottomStart))
                        Icon(Icons.Default.PlayCircleFilled, contentDescription = "Play", tint = Color.White,
                            modifier = Modifier.align(Alignment.BottomEnd).size(40.dp))
                    }
                }
            }
        }
        if (recent.isNotEmpty()) {
            Text("Recently played", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = OneUITextPrimary,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(recent, key = { "recent_${it.streamUrl}" }) { st ->
                    Column(modifier = Modifier.width(92.dp).clickable { onPlay(st) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier.size(92.dp).clip(RoundedCornerShape(16.dp)).background(OneUICardElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!st.favicon.isNullOrBlank()) {
                                AsyncImage(model = st.favicon, contentDescription = st.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Icon(Icons.Default.Sensors, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(st.name, fontSize = 12.sp, color = OneUITextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
        Text("Browse by genre", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = OneUITextPrimary,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp))
        GENRE_TILES.chunked(2).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (name, color) ->
                    Box(
                        modifier = Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.55f))))
                            .clickable { onGenre(name) }.padding(14.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
        }
        Text("Popular stations", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = OneUITextPrimary,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp))
    }
}
