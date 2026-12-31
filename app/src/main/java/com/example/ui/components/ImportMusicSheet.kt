package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.api.PlaylistImporter
import com.example.data.MusicRepository
import com.example.ui.theme.OneUICardElevated
import com.example.ui.theme.OneUITextPrimary
import com.example.ui.theme.OneUITextSecondary
import kotlinx.coroutines.launch

/**
 * Import music from other apps. Pick one or several apps; link-based apps take one playlist link per line.
 * Spotify uses its account sign-in (opened through [onOpenSpotify]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportMusicSheet(
    repository: MusicRepository,
    onOpenSpotify: () -> Unit,
    onDismiss: () -> Unit,
    onImported: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var spotifyLink by remember { mutableStateOf(false) }
    var spLinks by remember { mutableStateOf("") }
    var spotify by remember { mutableStateOf(false) }
    var youtube by remember { mutableStateOf(false) }
    var jiosaavn by remember { mutableStateOf(false) }
    var ytLinks by remember { mutableStateOf("") }
    var jsLinks by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    fun run() {
        busy = true
        scope.launch {
            val log = StringBuilder()
            var total = 0
            suspend fun doLinks(src: PlaylistImporter.Source, text: String) {
                for (link in text.lines().map { it.trim() }.filter { it.startsWith("http") }) {
                    status = "Importing from ${src.label}…"
                    try {
                        val r = PlaylistImporter.import(src, link)
                        if (r.songs.isEmpty()) {
                            log.append("• ${src.label}: nothing found in that link\n")
                        } else {
                            val pid = repository.createPlaylist(r.name.take(60), "Imported from ${src.label}")
                            r.songs.forEach { s ->
                                repository.insertOnlineTrack(s)
                                repository.addSongToPlaylist(pid, s.id)
                            }
                            total += r.songs.size
                            log.append("• ${r.name}: ${r.songs.size} songs\n")
                        }
                    } catch (e: Exception) {
                        log.append("• ${src.label}: could not read link (${e.message?.take(60)})\n")
                    }
                }
            }
            if (spotifyLink) doLinks(PlaylistImporter.Source.SPOTIFY, spLinks)
            if (youtube) doLinks(PlaylistImporter.Source.YOUTUBE_MUSIC, ytLinks)
            if (jiosaavn) doLinks(PlaylistImporter.Source.JIOSAAVN, jsLinks)
            busy = false
            status = if (log.isEmpty()) "" else "Done - $total songs added\n$log"
            if (total > 0) onImported()
            if (spotify) onOpenSpotify()
        }
    }

    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Color(0xFF141416)) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)
        ) {
            Text("Import your music", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = OneUITextPrimary)
            Text("Choose one or more apps", fontSize = 13.sp, color = OneUITextSecondary)
            Spacer(Modifier.height(14.dp))

            AppRow("Spotify playlists", "Paste public playlist or album links - no sign-in", spotifyLink) { spotifyLink = it }
            if (spotifyLink) {
                OutlinedTextField(
                    value = spLinks, onValueChange = { spLinks = it }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("open.spotify.com/playlist/… one per line", fontSize = 12.sp) }, minLines = 2
                )
                Spacer(Modifier.height(8.dp))
            }
            AppRow("Spotify account sync (experimental)", "Sign in for liked songs - Spotify may block this", spotify) { spotify = it }
            AppRow("YouTube Music", "Paste public playlist links", youtube) { youtube = it }
            if (youtube) {
                OutlinedTextField(
                    value = ytLinks, onValueChange = { ytLinks = it }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("One playlist link per line", fontSize = 12.sp) }, minLines = 2
                )
                Spacer(Modifier.height(8.dp))
            }
            AppRow("JioSaavn", "Paste playlist or album links", jiosaavn) { jiosaavn = it }
            if (jiosaavn) {
                OutlinedTextField(
                    value = jsLinks, onValueChange = { jsLinks = it }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("One link per line", fontSize = 12.sp) }, minLines = 2
                )
                Spacer(Modifier.height(8.dp))
            }

            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { run() },
                enabled = !busy && (spotify || (spotifyLink && spLinks.isNotBlank()) || (youtube && ytLinks.isNotBlank()) || (jiosaavn && jsLinks.isNotBlank())),
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(26.dp)
            ) { Text(if (busy) "Importing…" else "Import selected", fontWeight = FontWeight.Bold, color = Color.Black) }
            if (status.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(status, fontSize = 12.sp, color = OneUITextSecondary)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Private libraries (liked songs, your own playlists) need the app's sign-in. Public playlists only need a link.",
                fontSize = 11.sp, color = OneUITextSecondary
            )
        }
    }
}

@Composable
private fun AppRow(name: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp))
            .background(OneUICardElevated).clickable { onChange(!checked) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = OneUITextPrimary)
            Text(sub, fontSize = 12.sp, color = OneUITextSecondary)
        }
    }
}
