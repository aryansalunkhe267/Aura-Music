package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.SongEntity
import com.example.ui.UiPrefs
import com.example.ui.rememberArtColor
import com.example.ui.theme.OneUITextPrimary
import com.example.ui.theme.OneUITextSecondary

/** Spotify-style album page: cover, tinted background from the cover, Play / Shuffle, numbered track list. */
@Composable
fun AlbumPage(
    name: String,
    songs: List<SongEntity>,
    currentSongId: Long?,
    onPlay: (SongEntity, List<SongEntity>) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val art = songs.firstNotNullOfOrNull { (it.coverArtUrl ?: it.albumArtUri)?.takeIf { u -> u.isNotBlank() } }
    val tint = if (UiPrefs.albumColors.value) rememberArtColor(art) else null
    val base = tint ?: Color(0xFF2A2A2E)
    val artist = songs.map { it.artist.substringBefore(",").trim() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: ""
    val totalMin = songs.sumOf { it.durationMs } / 60000L

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(base, Color(0xFF0E0E10), Color.Black), endY = 1800f))) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 130.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(210.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF2A2A2E))) {
                        if (art != null) AsyncImage(model = art, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
                Column(Modifier.padding(horizontal = 20.dp).padding(top = 18.dp)) {
                    Text(name, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 2)
                    Spacer(Modifier.height(4.dp))
                    Text("Album - $artist", fontSize = 13.sp, color = Color(0xFFD0D0D6))
                    Text("${songs.size} songs - $totalMin min", fontSize = 12.sp, color = Color(0xFFA8A8B0))
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        IconButton(onClick = { val s = songs.shuffled(); s.firstOrNull()?.let { onPlay(it, s) } }) {
                            Icon(Icons.Default.Shuffle, contentDescription = "Shuffle", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                                .clickable { songs.firstOrNull()?.let { onPlay(it, songs) } },
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = Color.Black, modifier = Modifier.size(34.dp)) }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
            itemsIndexed(songs, key = { _, s -> s.id }) { i, s ->
                val playing = s.id == currentSongId
                Row(
                    Modifier.fillMaxWidth().clickable { onPlay(s, songs) }.padding(horizontal = 20.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${i + 1}", fontSize = 13.sp, color = OneUITextSecondary, modifier = Modifier.width(28.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            color = if (playing) MaterialTheme.colorScheme.primary else Color.White, maxLines = 1)
                        Text(s.artist, fontSize = 12.sp, color = OneUITextSecondary, maxLines = 1)
                    }
                    val sec = s.durationMs / 1000
                    Text("%d:%02d".format(sec / 60, sec % 60), fontSize = 12.sp, color = OneUITextSecondary)
                }
            }
        }
        IconButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp, top = 28.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
        }
    }
}
