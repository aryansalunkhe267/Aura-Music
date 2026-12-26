package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.api.ExploreSearch
import com.example.data.SongEntity
import com.example.ui.components.HeartbeatLoader
import com.example.ui.theme.OneUIDarkBackground
import com.example.ui.theme.OneUITextPrimary
import com.example.ui.theme.OneUITextSecondary

/** Spotify / Apple Music style artist page: big round photo, Play + Shuffle, full song list. */
@Composable
fun ArtistPage(
    name: String,
    imageUrl: String?,
    currentPlayingSongId: Long?,
    downloadProgressMap: Map<Long, Int>,
    onBack: () -> Unit,
    onPlayTrack: (SongEntity, List<SongEntity>) -> Unit,
    onDownloadTrack: (SongEntity) -> Unit
) {
    BackHandler(onBack = onBack)
    var songs by remember(name) { mutableStateOf<List<SongEntity>?>(null) }
    LaunchedEffect(name) { songs = ExploreSearch.artistSongs(name) }
    val tint = MaterialTheme.colorScheme.primary

    Box(modifier = Modifier.fillMaxSize().background(OneUIDarkBackground)) {
        Box(
            modifier = Modifier.fillMaxWidth().height(340.dp)
                .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.35f), Color.Transparent)))
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 160.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 64.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier.size(170.dp).clip(CircleShape).background(Color(0xFF2A2A2E)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!imageUrl.isNullOrBlank()) {
                            AsyncImage(model = imageUrl, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Text(name.take(1).uppercase(), fontSize = 64.sp, color = tint, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(name, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = OneUITextPrimary, textAlign = TextAlign.Center)
                    Text("Artist", fontSize = 13.sp, color = OneUITextSecondary)
                    Spacer(Modifier.height(16.dp))
                    val list = songs
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            enabled = !list.isNullOrEmpty(),
                            onClick = { list?.let { onPlayTrack(it.first(), it) } },
                            colors = ButtonDefaults.buttonColors(containerColor = tint),
                            shape = RoundedCornerShape(26.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, null, tint = Color.Black)
                            Spacer(Modifier.width(6.dp))
                            Text("Play", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            enabled = !list.isNullOrEmpty(),
                            onClick = { list?.let { val sh = it.shuffled(); onPlayTrack(sh.first(), sh) } },
                            shape = RoundedCornerShape(26.dp)
                        ) {
                            Icon(Icons.Default.Shuffle, null, tint = OneUITextPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text("Shuffle", color = OneUITextPrimary)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
            val list = songs
            if (list == null) {
                item {
                    Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { HeartbeatLoader() }
                }
            } else if (list.isEmpty()) {
                item { Text("No songs found", color = OneUITextSecondary, modifier = Modifier.padding(24.dp)) }
            } else {
                item {
                    Text("Popular", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = OneUITextPrimary, modifier = Modifier.padding(vertical = 4.dp))
                }
                items(list, key = { it.id }) { song ->
                    OnlineTrackRowItem(
                        song = song,
                        isCurrentPlaying = song.id == currentPlayingSongId,
                        downloadProgress = downloadProgressMap[song.id],
                        onPlay = { onPlayTrack(song, list) },
                        onDownload = { onDownloadTrack(song) }
                    )
                }
            }
        }
        IconButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp, top = 40.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = OneUITextPrimary)
        }
    }
}
