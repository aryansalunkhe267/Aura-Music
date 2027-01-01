package com.example.ui.components

import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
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
fun VolumeKnob(modifier: Modifier = Modifier, size: Dp = 132.dp) {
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
            val w = this.size.width
            val c = Offset(w / 2f, this.size.height / 2f)
            val outer = w / 2f
            // Scale ticks
            val ticks = 21
            for (i in 0 until ticks) {
                val f = i / (ticks - 1f)
                val ang = Math.toRadians((startAngle + sweep * f).toDouble())
                val lit = f <= level + 0.001f
                val major = i % 5 == 0
                val r1 = outer - 2.dp.toPx()
                val r0 = r1 - (if (major) 9.dp.toPx() else 6.dp.toPx())
                drawLine(
                    if (lit) primary else Color.White.copy(alpha = 0.28f),
                    Offset(c.x + (r0 * cos(ang)).toFloat(), c.y + (r0 * sin(ang)).toFloat()),
                    Offset(c.x + (r1 * cos(ang)).toFloat(), c.y + (r1 * sin(ang)).toFloat()),
                    strokeWidth = if (major) 3.dp.toPx() else 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            // Knob body with ridged grip edge
            val bodyR = outer - 18.dp.toPx()
            val grooves = 36
            for (i in 0 until grooves) {
                val ang = Math.toRadians((i * 360.0 / grooves) + (level * sweep))
                drawLine(
                    Color.Black.copy(alpha = 0.55f),
                    Offset(c.x + ((bodyR - 5.dp.toPx()) * cos(ang)).toFloat(), c.y + ((bodyR - 5.dp.toPx()) * sin(ang)).toFloat()),
                    Offset(c.x + (bodyR * cos(ang)).toFloat(), c.y + (bodyR * sin(ang)).toFloat()),
                    strokeWidth = 2.dp.toPx()
                )
            }
            drawCircle(
                androidx.compose.ui.graphics.Brush.radialGradient(
                    listOf(Color(0xFF4A4A4F), Color(0xFF1C1C20)),
                    center = Offset(c.x - bodyR * 0.3f, c.y - bodyR * 0.35f),
                    radius = bodyR * 1.5f
                ),
                radius = bodyR - 3.dp.toPx(), center = c
            )
            drawCircle(Color.White.copy(alpha = 0.10f), radius = bodyR - 3.dp.toPx(), center = c, style = Stroke(1.5.dp.toPx()))
            drawCircle(Color.Black.copy(alpha = 0.35f), radius = bodyR * 0.55f, center = c)
            // Pointer line
            val pa = Math.toRadians((startAngle + sweep * level).toDouble())
            val p0 = bodyR * 0.30f
            val p1 = bodyR - 10.dp.toPx()
            drawLine(
                primary,
                Offset(c.x + (p0 * cos(pa)).toFloat(), c.y + (p0 * sin(pa)).toFloat()),
                Offset(c.x + (p1 * cos(pa)).toFloat(), c.y + (p1 * sin(pa)).toFloat()),
                strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round
            )
        }
        Text(
            text = "${(level * 100).roundToInt()}%",
            fontSize = 12.sp,
            color = OneUITextSecondary,
            fontWeight = FontWeight.SemiBold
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

private data class ItunesMatch(val title: String, val artist: String, val album: String?, val date: String?, val genre: String?)

private fun words(t: String) = t.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().split(" ").filter { it.isNotBlank() }

private fun lookupItunes(title: String, artist: String): ItunesMatch? = try {
    val q = java.net.URLEncoder.encode("$title $artist", "UTF-8")
    val conn = java.net.URL("https://itunes.apple.com/search?term=$q&entity=song&limit=8&country=IN").openConnection() as java.net.HttpURLConnection
    conn.connectTimeout = 6000; conn.readTimeout = 6000
    val body = conn.inputStream.bufferedReader().use { it.readText() }
    val arr = org.json.JSONObject(body).optJSONArray("results")
    val have = (words(title) + words(artist)).toSet()
    var best: ItunesMatch? = null
    var bestScore = 0.0
    if (arr != null) for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i)
        val tw = words(o.optString("trackName")); val aw = words(o.optString("artistName"))
        if (tw.isEmpty() || aw.isEmpty()) continue
        val tHit = tw.count { it in have }.toDouble() / tw.size
        val aHit = aw.count { it in have }.toDouble() / aw.size
        if (tHit >= 0.99 && aHit >= 0.5 && tHit + aHit > bestScore) {
            bestScore = tHit + aHit
            best = ItunesMatch(
                o.optString("trackName"), o.optString("artistName"),
                o.optString("collectionName").takeIf { it.isNotBlank() },
                o.optString("releaseDate").takeIf { it.length >= 10 },
                o.optString("primaryGenreName").takeIf { it.isNotBlank() }
            )
        }
    }
    best
} catch (_: Exception) { null }

private fun prettyDate(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val m = Regex("^(\\d{4})-?(\\d{2})?-?(\\d{2})?").find(raw.trim()) ?: return null
    val y = m.groupValues[1].toInt()
    if (y < 1930 || y > java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 1) return null
    val mo = m.groupValues[2].toIntOrNull()
    val d = m.groupValues[3].toIntOrNull()
    if (mo == null || mo !in 1..12) return y.toString()
    val names = listOf("Jan","Feb","Mar","Apr","May","Jun","Jul","Aug","Sep","Oct","Nov","Dec")
    return if (d != null && d in 1..31) "$d ${names[mo - 1]} $y" else "${names[mo - 1]} $y"
}

private val JUNK = setOf("music", "direct stream", "online stream", "unknown", "<unknown>", "online")

private suspend fun loadDetails(context: Context, song: SongEntity): List<DetailRow> = withContext(Dispatchers.IO) {
    var title = song.title
    var artist = song.verifiedArtist ?: song.artist
    var album: String? = song.album
    var year: String? = null
    var bitrate: String? = null
    var mime: String? = null
    var genre: String? = song.genre
    var composer: String? = null
    var tagDate: String? = null
    if (song.sourceType != "ONLINE" || song.isDownloaded) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, Uri.parse(song.contentUri))
            year = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
            tagDate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
            bitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { "${it / 1000} kbps" }
            mime = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            if (genre.isNullOrBlank()) genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
            composer = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)
        } catch (_: Exception) {
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }
    // The real catalogue (iTunes) knows the true title / artist / release date
    val itunes = if (song.artist.startsWith("Live Radio")) null else lookupItunes(title, artist)
    var date: String? = null
    if (itunes != null) {
        date = prettyDate(itunes.date)
        if (song.sourceType == "ONLINE" && !song.isDownloaded) { title = itunes.title; artist = itunes.artist }
        if (album.isNullOrBlank() || album!!.lowercase() in JUNK) album = itunes.album
        if (genre.isNullOrBlank() || genre!!.lowercase() in JUNK) genre = itunes.genre
    }
    if (date == null) date = prettyDate(tagDate) ?: prettyDate(year)

    val cleanArtist = artist.split(",", "&", " feat. ", " ft. ", " x ")
        .map { it.trim() }.filter { it.isNotBlank() }
        .distinctBy { it.lowercase() }.joinToString(", ")
    val cleanAlbum = album?.substringBefore(" |")?.trim()?.takeIf { it.isNotBlank() && it.lowercase() !in JUNK }
    val cleanGenre = genre?.takeIf { it.isNotBlank() && it.lowercase() !in JUNK && !it.startsWith("Radio") }

    val rows = mutableListOf<DetailRow>()
    rows += DetailRow("Title", title)
    rows += DetailRow("Artist", cleanArtist.ifBlank { artist })
    cleanAlbum?.let { rows += DetailRow("Album", it) }
    date?.let { rows += DetailRow("Released", it) }
    cleanGenre?.let { rows += DetailRow("Genre", it) }
    composer?.takeIf { it.isNotBlank() }?.let { rows += DetailRow("Composer", it) }
    rows += DetailRow("Duration", fmtDuration(song.durationMs))
    rows += DetailRow("Language", when (song.languageScript.uppercase()) {
        "ENGLISH_OTHER", "ENGLISH" -> "English"
        "HINDI_MARATHI" -> "Hindi"
        else -> song.languageScript.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    })
    rows += DetailRow("Source", if (song.sourceType == "ONLINE") (if (song.isDownloaded) "Downloaded" else "Streaming") else "On this phone")
    mime?.let { rows += DetailRow("Format", it.substringAfter('/').uppercase()) }
    bitrate?.let { rows += DetailRow("Bitrate", it) }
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
    val artistNames = remember(song.id) {
        song.artist.split(",", "&", " feat. ", " ft. ").map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("Live Radio") }.distinct()
    }
    var artistInfo by remember(song.id) { mutableStateOf<com.example.api.ArtistInfo?>(null) }
    var more by remember(song.id) { mutableStateOf<List<SongEntity>>(emptyList()) }
    LaunchedEffect(song.id) { rows = loadDetails(context, song) }
    LaunchedEffect(song.id) {
        val first = artistNames.firstOrNull() ?: return@LaunchedEffect
        artistInfo = try { com.example.api.ExploreSearch.artist(first) } catch (e: Exception) { null }
        more = try { com.example.api.ExploreSearch.artistSongs(first).filter { it.id != song.id }.take(12) } catch (e: Exception) { emptyList() }
    }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Color(0xFF121214)) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 40.dp)
        ) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                coil.compose.AsyncImage(
                    model = song.coverArtUrl ?: song.albumArtUri, contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.size(84.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF2A2A2E))
                )
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(song.title, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = OneUITextPrimary, maxLines = 2)
                    Text(song.artist, fontSize = 13.sp, color = OneUITextSecondary, maxLines = 1)
                }
            }

            // Artist card
            val info = artistInfo
            if (info != null || artistNames.isNotEmpty()) {
                Spacer(Modifier.height(22.dp))
                Text("About the artist", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = OneUITextPrimary, modifier = Modifier.padding(horizontal = 20.dp))
                Spacer(Modifier.height(10.dp))
                Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF242428))) {
                    Column {
                        coil.compose.AsyncImage(
                            model = info?.imageUrl, contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(190.dp).background(Color(0xFF2E2E33))
                        )
                        Column(Modifier.padding(16.dp)) {
                            Text(info?.name ?: artistNames.first(), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = OneUITextPrimary)
                            Text("Artist", fontSize = 12.sp, color = OneUITextSecondary)
                        }
                    }
                }
            }

            // Credits
            Spacer(Modifier.height(24.dp))
            Text("Credits", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = OneUITextPrimary, modifier = Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(8.dp))
            artistNames.forEachIndexed { i, n ->
                Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                    Text(n, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = OneUITextPrimary)
                    Text(if (i == 0) "Main artist" else "Featured artist", fontSize = 12.sp, color = OneUITextSecondary)
                }
            }
            Spacer(Modifier.height(8.dp))
            rows.filter { it.label != "Artist" && it.label != "Artists" }.forEach { r ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(r.label, color = OneUITextSecondary, fontSize = 13.sp, modifier = Modifier.weight(0.38f))
                    Text(r.value, color = OneUITextPrimary, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.62f))
                }
            }

            // More from artist
            if (more.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                Text("More from ${artistNames.firstOrNull() ?: "this artist"}", fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    color = OneUITextPrimary, modifier = Modifier.padding(horizontal = 20.dp))
                Spacer(Modifier.height(8.dp))
                more.forEach { s ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { com.example.playback.PlaybackManager.playSong(s, more); onDismiss() }
                            .padding(horizontal = 20.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        coil.compose.AsyncImage(
                            model = s.coverArtUrl ?: s.albumArtUri, contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF2A2A2E))
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = OneUITextPrimary, maxLines = 1)
                            Text(s.artist, fontSize = 12.sp, color = OneUITextSecondary, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
