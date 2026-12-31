package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.MusicDao
import com.example.ui.theme.OneUITextPrimary
import com.example.ui.theme.OneUITextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class Stats(
    val plays: Int, val minutes: Long, val songs: List<Pair<String, Int>>,
    val artists: List<Pair<String, Int>>, val languages: List<Pair<String, Int>>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListeningStatsSheet(musicDao: MusicDao, onDismiss: () -> Unit) {
    var stats by remember { mutableStateOf<Stats?>(null) }
    LaunchedEffect(Unit) {
        stats = withContext(Dispatchers.IO) {
            val h = musicDao.getRecentPlaybackHistoryDirect(0L).filter { !it.artist.startsWith("Live Radio") }
            Stats(
                plays = h.size,
                minutes = h.sumOf { it.durationPlayedMs } / 60000L,
                songs = h.groupingBy { it.title + "|" + it.artist }.eachCount().entries.sortedByDescending { it.value }.take(10)
                    .map { it.key.substringBefore("|") + " - " + it.key.substringAfter("|").take(28) to it.value },
                artists = h.flatMap { it.artist.split(",", "&").map { a -> a.trim() }.filter { a -> a.isNotBlank() } }
                    .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(10).map { it.key to it.value },
                languages = h.filter { it.language != "UNKNOWN" }.groupingBy { it.language }.eachCount()
                    .entries.sortedByDescending { it.value }.take(4).map { it.key to it.value }
            )
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color(0xFF141416)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text("Your listening", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = OneUITextPrimary)
            val s = stats
            if (s == null) { Text("Loading…", color = OneUITextSecondary); return@Column }
            if (s.plays == 0) { Text("Play some songs and your stats will appear here.", color = OneUITextSecondary, fontSize = 14.sp); return@Column }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Big("${s.plays}", "plays", Modifier.weight(1f))
                Big("${s.minutes}", "minutes", Modifier.weight(1f))
            }
            Block("Top songs", s.songs)
            Block("Top artists", s.artists)
            Block("Languages", s.languages)
        }
    }
}

@Composable
private fun Big(v: String, label: String, modifier: Modifier) {
    Column(modifier.background(Color(0xFF2A2A2E), androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).padding(16.dp)) {
        Text(v, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = OneUITextPrimary)
        Text(label, fontSize = 12.sp, color = OneUITextSecondary)
    }
}

@Composable
private fun Block(title: String, rows: List<Pair<String, Int>>) {
    if (rows.isEmpty()) return
    Spacer(Modifier.height(20.dp))
    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = OneUITextPrimary)
    Spacer(Modifier.height(6.dp))
    rows.forEachIndexed { i, (name, n) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            Text("${i + 1}", fontSize = 13.sp, color = OneUITextSecondary, modifier = Modifier.width(26.dp))
            Text(name, fontSize = 14.sp, color = OneUITextPrimary, modifier = Modifier.weight(1f), maxLines = 1)
            Text("$n", fontSize = 13.sp, color = OneUITextSecondary)
        }
    }
}
