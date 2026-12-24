package com.example.ui.components

import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SongEntity
import com.example.ui.theme.OneUITextPrimary
import com.example.ui.theme.OneUITextSecondary
import com.example.utils.Haptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Swipe up anywhere on the modified area -> [onSwipeUp]. */
fun Modifier.swipeUpForDetails(onSwipeUp: () -> Unit): Modifier = composed {
    val current by rememberUpdatedState(onSwipeUp)
    val thresholdPx = with(LocalDensity.current) { 64.dp.toPx() }
    val context = LocalContext.current
    pointerInput(thresholdPx) {
        var total = 0f
        detectVerticalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                if (total <= -thresholdPx) {
                    Haptics.click(context)
                    current()
                }
                total = 0f
            },
            onDragCancel = { total = 0f },
            onVerticalDrag = { change, amount ->
                change.consume()
                total += amount
            }
        )
    }
}

/**
 * Rotary volume knob. Drag around it to change the system music volume; every
 * volume step gives a haptic tick and the ends give a firmer click.
 */
@Composable
fun VolumeKnob(modifier: Modifier = Modifier, size: Dp = 56.dp) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var level by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol) }
    var lastStep by remember { mutableStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }

    // Follow hardware volume-button changes while visible
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(700)
            val v = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (v != lastStep) {
                lastStep = v
                level = v.toFloat() / maxVol
            }
        }
    }

    val primary = MaterialTheme.colorScheme.primary
    val track = Color.White.copy(alpha = 0.14f)
    // Knob sweep: 270 degrees, gap at the bottom. Angle 135deg (bottom-left) -> 405deg (bottom-right)
    val startAngle = 135f
    val sweep = 270f

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            modifier = Modifier
                .size(size)
                .pointerInput(maxVol) {
                    var lastFraction = level
                    detectDragGestures(
                        onDragStart = { lastFraction = level },
                        onDrag = { change, _ ->
                            change.consume()
                            val cx = this.size.width / 2f
                            val cy = this.size.height / 2f
                            var deg = Math.toDegrees(
                                atan2((change.position.y - cy).toDouble(), (change.position.x - cx).toDouble())
                            ).toFloat()
                            if (deg < 0) deg += 360f
                            var rel = deg - startAngle
                            if (rel < 0) rel += 360f
                            // Inside the bottom dead zone: snap to the nearest end
                            val fraction = if (rel <= sweep) rel / sweep
                            else if (rel - sweep < (360f - sweep) / 2f) 1f else 0f
                            // Prevent jumping across the dead zone
                            if (kotlin.math.abs(fraction - lastFraction) > 0.6f) return@detectDragGestures
                            lastFraction = fraction
                            val step = (fraction * maxVol).roundToInt().coerceIn(0, maxVol)
                            level = fraction
                            if (step != lastStep) {
                                lastStep = step
                                audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
                                if (step == 0 || step == maxVol) Haptics.click(context) else Haptics.tick(context)
                            }
                        }
                    )
                }
        ) {
            val stroke = 5.dp.toPx()
            val inset = stroke / 2f + 2.dp.toPx()
            val arcSize = Size(this.size.width - inset * 2, this.size.height - inset * 2)
            drawArc(track, startAngle, sweep, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(primary, startAngle, sweep * level.coerceIn(0f, 1f), false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            // Pointer dot
            val r = (this.size.width - inset * 2) / 2f - stroke * 1.9f
            val a = Math.toRadians((startAngle + sweep * level).toDouble())
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            drawCircle(Color.White.copy(alpha = 0.10f), radius = r + 2.dp.toPx(), center = c)
            drawCircle(
                Color.White,
                radius = 3.dp.toPx(),
                center = Offset(c.x + (r * cos(a)).toFloat(), c.y + (r * sin(a)).toFloat())
            )
        }
        Text(
            text = "${(level * 100).roundToInt()}%",
            fontSize = 10.sp,
            color = OneUITextSecondary,
            fontWeight = FontWeight.Medium
        )
    }
}

private data class DetailRow(val label: String, val value: String)

private fun fmtDuration(ms: Long): String {
    if (ms <= 0) return "—"
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

private fun fmtSize(bytes: Long): String =
    if (bytes <= 0) "—" else if (bytes >= 1024 * 1024) "%.1f MB".format(bytes / 1048576.0) else "${bytes / 1024} KB"

private suspend fun loadDetails(context: Context, song: SongEntity): List<DetailRow> = withContext(Dispatchers.IO) {
    val rows = mutableListOf<DetailRow>()
    rows += DetailRow("Title", song.title)
    rows += DetailRow("Artist", song.verifiedArtist ?: song.artist)
    rows += DetailRow("Album", song.album.ifBlank { "—" })
    var year: String? = null
    var bitrate: String? = null
    var mime: String? = null
    var genre: String? = song.genre
    var composer: String? = null
    var releaseDate: String? = null
    if (song.sourceType != "ONLINE" || song.isDownloaded) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, Uri.parse(song.contentUri))
            year = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
            releaseDate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
            bitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { "${it / 1000} kbps" }
            mime = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            if (genre.isNullOrBlank()) genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
            composer = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)
        } catch (_: Exception) {
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }
    rows += DetailRow("Release date", releaseDate?.takeIf { it.isNotBlank() } ?: year?.takeIf { it.isNotBlank() } ?: "—")
    rows += DetailRow("Genre", genre?.takeIf { it.isNotBlank() } ?: "—")
    if (!composer.isNullOrBlank()) rows += DetailRow("Composer", composer)
    rows += DetailRow("Duration", fmtDuration(song.durationMs))
    rows += DetailRow("Language", song.languageScript.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() })
    rows += DetailRow("Mood", song.moodProfile.lowercase().replaceFirstChar { it.uppercase() })
    rows += DetailRow("Source", if (song.sourceType == "ONLINE") (if (song.isDownloaded) "Downloaded" else "Streaming") else "On this phone")
    rows += DetailRow("Format", mime?.substringAfter('/')?.uppercase() ?: "—")
    rows += DetailRow("Bitrate", bitrate ?: "—")
    if (song.size > 0) rows += DetailRow("File size", fmtSize(song.size))
    if (song.dateAdded > 0) {
        val ms = if (song.dateAdded < 10_000_000_000L) song.dateAdded * 1000 else song.dateAdded
        rows += DetailRow("Added", DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms)))
    }
    (song.dataPath ?: song.localPath)?.let { rows += DetailRow("Location", it) }
    rows
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongDetailsSheet(song: SongEntity, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var rows by remember(song.id) { mutableStateOf<List<DetailRow>>(emptyList()) }
    LaunchedEffect(song.id) { rows = loadDetails(context, song) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
        ) {
            Text("Song details", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = OneUITextPrimary)
            Spacer(Modifier.height(16.dp))
            rows.forEach { r ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(r.label, color = OneUITextSecondary, fontSize = 14.sp, modifier = Modifier.weight(0.38f))
                    Text(
                        r.value, color = OneUITextPrimary, fontSize = 14.sp,
                        textAlign = TextAlign.End, modifier = Modifier.weight(0.62f)
                    )
                }
            }
        }
    }
}
