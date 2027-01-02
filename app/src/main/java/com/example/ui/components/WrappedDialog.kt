package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.MusicDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

private data class Card(val kicker: String, val big: String, val small: String, val colors: List<Color>)

/** Year-in-review: swipeable story cards built from the listening history. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WrappedDialog(musicDao: MusicDao, onDismiss: () -> Unit) {
    var cards by remember { mutableStateOf<List<Card>?>(null) }
    val year = remember { Calendar.getInstance().get(Calendar.YEAR) }
    LaunchedEffect(Unit) {
        cards = withContext(Dispatchers.IO) {
            val since = Calendar.getInstance().apply { set(year, 0, 1, 0, 0, 0) }.timeInMillis
            val h = musicDao.getRecentPlaybackHistoryDirect(since).filter { !it.artist.startsWith("Live Radio") }
            if (h.size < 3) return@withContext emptyList<Card>()
            val topSongs = h.groupingBy { it.title to it.artist }.eachCount().entries.sortedByDescending { it.value }
            val artists = h.flatMap { it.artist.split(",", "&").map { a -> a.trim() }.filter { a -> a.isNotBlank() } }
                .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
            val lang = h.filter { it.language != "UNKNOWN" }.groupingBy { it.language }.eachCount().maxByOrNull { it.value }?.key
            val minutes = h.sumOf { it.durationPlayedMs } / 60000L
            listOf(
                Card("Your $year Wrapped", "${h.size}", "songs played this year", listOf(Color(0xFF5B2EFF), Color(0xFF0B0B2B))),
                Card("You listened for", "$minutes", "minutes of music", listOf(Color(0xFFFF3B6B), Color(0xFF2B0B15))),
                Card("Your top artist", artists.first().key, "${artists.first().value} plays", listOf(Color(0xFF00B37A), Color(0xFF062B1F))),
                Card("Your #1 song", topSongs.first().key.first, "${topSongs.first().key.second.take(30)} - ${topSongs.first().value} plays", listOf(Color(0xFFFF9500), Color(0xFF2B1A05))),
                Card("Your top 5 songs", topSongs.take(5).mapIndexed { i, e -> "${i + 1}. ${e.key.first.take(26)}" }.joinToString("\n"),
                    "Top artists: " + artists.take(3).joinToString(", ") { it.key }, listOf(Color(0xFF0A84FF), Color(0xFF05182B))),
                Card("Your sound", (lang ?: "Mixed").lowercase().replaceFirstChar { it.uppercase() }, "was your most played language", listOf(Color(0xFFBF5AF2), Color(0xFF1E0B2B)))
            )
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val list = cards
            when {
                list == null -> Text("Loading…", color = Color.White, modifier = Modifier.align(Alignment.Center))
                list.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Not enough listening yet", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("Play more songs this year and your Wrapped will appear here.", color = Color(0xFFB0B0B6), fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                }
                else -> {
                    val pager = rememberPagerState(pageCount = { list.size })
                    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { i ->
                        val c = list[i]
                        Column(
                            Modifier.fillMaxSize().background(Brush.verticalGradient(c.colors)).padding(32.dp),
                            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(c.kicker, color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(18.dp))
                            Text(c.big, color = Color.White, fontSize = if (c.big.length > 14) 30.sp else 56.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, lineHeight = 40.sp)
                            Spacer(Modifier.height(14.dp))
                            Text(c.small, color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp, textAlign = TextAlign.Center)
                        }
                    }
                    Row(Modifier.align(Alignment.TopCenter).padding(top = 40.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        list.indices.forEach { i ->
                            Box(Modifier.size(width = 34.dp, height = 4.dp).clip(CircleShape)
                                .background(Color.White.copy(alpha = if (i <= pager.currentPage) 0.95f else 0.3f)))
                        }
                    }
                }
            }
            Text("Close", color = Color.White, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp)
                    .clip(CircleShape).background(Color.White.copy(alpha = 0.18f))
                    .clickable { onDismiss() }.padding(horizontal = 28.dp, vertical = 12.dp))
        }
    }
}
