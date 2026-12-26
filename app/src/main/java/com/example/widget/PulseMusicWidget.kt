package com.example.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.action.actionStartService
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.MainActivity
import com.example.R
import com.example.playback.MusicService
import com.example.playback.PlaybackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Samsung One UI styled 4x1 & 4x2 Home Screen Widget built with Jetpack Glance.
 * Provides instant One UI rounded card aesthetic, artwork thumbnail, track metadata,
 * and direct service PendingIntent playback controls.
 */
class PulseMusicWidget : GlanceAppWidget() {

    companion object {
        const val PREFS_NAME = "pulse_music_widget_prefs"
        const val KEY_IS_PLAYING = "is_playing"
        const val KEY_TITLE = "last_title"
        const val KEY_ARTIST = "last_artist"
        const val KEY_ART_URI = "last_art_uri"
        const val KEY_SONG_ID = "last_song_id"

        fun notifyWidgetUpdate(context: Context, isPlayingOverride: Boolean? = null) {
            try {
                val actualIsPlaying = isPlayingOverride ?: PlaybackManager.isPlayerPlaying()
                val song = PlaybackManager.currentSong.value
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().apply {
                    putBoolean(KEY_IS_PLAYING, actualIsPlaying)
                    if (song != null) {
                        putLong(KEY_SONG_ID, song.id)
                        putString(KEY_TITLE, song.title)
                        putString(KEY_ARTIST, song.artist)
                        putString(KEY_ART_URI, song.coverArtUrl ?: song.albumArtUri ?: "")
                    }
                    commit()
                }

                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val manager = GlanceAppWidgetManager(context)
                        val glanceIds = manager.getGlanceIds(PulseMusicWidget::class.java)
                        for (glanceId in glanceIds) {
                            PulseMusicWidget().update(context, glanceId)
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("PulseMusicWidget", "Failed updating glance widget: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("PulseMusicWidget", "notifyWidgetUpdate error: ${e.message}")
            }
        }
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Load the artwork OFF the main thread, before drawing (also works for online https covers)
        val prefsEarly = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val songEarly = PlaybackManager.currentSong.value
        val artEarly = songEarly?.coverArtUrl ?: songEarly?.albumArtUri ?: prefsEarly.getString(KEY_ART_URI, null)
        val artBitmap: Bitmap? = kotlinx.coroutines.withContext(Dispatchers.IO) { decodeDownsampledBitmap(context, artEarly) }

        provideContent {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val song = PlaybackManager.currentSong.value

            // Determine accurate playback state: check PlaybackManager StateFlow first, fallback to persistent prefs
            // Prefs always hold the latest state written by notifyWidgetUpdate (incl. optimistic taps)
            val isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false)

            val title = song?.title ?: prefs.getString(KEY_TITLE, null) ?: "Solace Music"
            val artist = song?.artist ?: prefs.getString(KEY_ARTIST, null) ?: "Tap to play your library"
            val artUri = song?.coverArtUrl ?: song?.albumArtUri ?: prefs.getString(KEY_ART_URI, null)

            val openAppIntent = Intent(context, MainActivity::class.java)

            // Explicit Foreground Service intents to ensure Android 12+ / 14+ wakes the service without background execution limits
            val playPauseIntent = Intent(context, MusicService::class.java).apply {
                action = MusicService.ACTION_PLAY_PAUSE
                setPackage(context.packageName)
            }
            val prevIntent = Intent(context, MusicService::class.java).apply {
                action = MusicService.ACTION_PREV
                setPackage(context.packageName)
            }
            val nextIntent = Intent(context, MusicService::class.java).apply {
                action = MusicService.ACTION_NEXT
                setPackage(context.packageName)
            }

            // Samsung One UI 24.dp rounded surface card
            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .cornerRadius(24.dp)
                    .background(ColorProvider(Color(0xFF14161C)))
                    .padding(12.dp)
                    .clickable(actionStartActivity(openAppIntent))
            ) {
                Row(
                    modifier = GlanceModifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Artwork Thumbnail or Pulse Logo (safely downsampled for RemoteViews IPC)
                    Box(
                        modifier = GlanceModifier
                            .size(54.dp)
                            .cornerRadius(14.dp)
                            .background(ColorProvider(Color(0xFF222834))),
                        contentAlignment = Alignment.Center
                    ) {
                        val loadedBitmap: Bitmap? = artBitmap

                        if (loadedBitmap != null) {
                            Image(
                                provider = ImageProvider(loadedBitmap),
                                contentDescription = "Artwork",
                                modifier = GlanceModifier.fillMaxSize().cornerRadius(14.dp)
                            )
                        } else {
                            Image(
                                provider = ImageProvider(R.drawable.ic_launcher_foreground),
                                contentDescription = "Solace Music Icon",
                                modifier = GlanceModifier.size(42.dp)
                            )
                        }
                    }

                    Spacer(modifier = GlanceModifier.width(12.dp))

                    // Song Info
                    Column(
                        modifier = GlanceModifier.defaultWeight()
                    ) {
                        Text(
                            text = title,
                            style = TextStyle(
                                color = ColorProvider(Color.White),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        Spacer(modifier = GlanceModifier.height(2.dp))
                        Text(
                            text = artist,
                            style = TextStyle(
                                color = ColorProvider(Color(0xFF8E9BAE)),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Normal
                            ),
                            maxLines = 1
                        )
                    }

                    Spacer(modifier = GlanceModifier.width(8.dp))

                    // One UI Transport Buttons
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Previous Button
                        Box(
                            modifier = GlanceModifier
                                .size(38.dp)
                                .cornerRadius(19.dp)
                                .clickable(actionRunCallback<WidgetControlAction>(actionParametersOf(WidgetControlAction.CMD to "prev"))),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                provider = ImageProvider(android.R.drawable.ic_media_previous),
                                contentDescription = "Previous",
                                modifier = GlanceModifier.size(24.dp)
                            )
                        }

                        Spacer(modifier = GlanceModifier.width(4.dp))

                        // Play/Pause Action
                        Box(
                            modifier = GlanceModifier
                                .size(44.dp)
                                .cornerRadius(22.dp)
                                .background(ColorProvider(Color(0xFF1DB954)))
                                .clickable(actionRunCallback<WidgetControlAction>(actionParametersOf(WidgetControlAction.CMD to "playPause"))),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                provider = ImageProvider(
                                    if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                                ),
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                modifier = GlanceModifier.size(26.dp)
                            )
                        }

                        Spacer(modifier = GlanceModifier.width(4.dp))

                        // Next Button
                        Box(
                            modifier = GlanceModifier
                                .size(38.dp)
                                .cornerRadius(19.dp)
                                .clickable(actionRunCallback<WidgetControlAction>(actionParametersOf(WidgetControlAction.CMD to "next"))),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                provider = ImageProvider(android.R.drawable.ic_media_next),
                                contentDescription = "Next",
                                modifier = GlanceModifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Handles widget button taps instantly when the player is already alive (no service round-trip),
 * and only starts the music service when the app was closed.
 */
class WidgetControlAction : ActionCallback {
    companion object {
        val CMD = ActionParameters.Key<String>("cmd")
    }

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val cmd = parameters[CMD] ?: return
        val alive = PlaybackManager.getPlayer() != null && PlaybackManager.currentSong.value != null
        if (alive) {
            val expected = if (cmd == "playPause") !PlaybackManager.isPlayerPlaying() else null
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                when (cmd) {
                    "next" -> PlaybackManager.playNext()
                    "prev" -> PlaybackManager.playPrevious()
                    else -> PlaybackManager.playPause()
                }
            }
            // Redraw straight away (optimistic play/pause state), the player listener corrects it if needed
            PulseMusicWidget.notifyWidgetUpdate(context, isPlayingOverride = expected)
        } else {
            val action = when (cmd) {
                "next" -> MusicService.ACTION_NEXT
                "prev" -> MusicService.ACTION_PREV
                else -> MusicService.ACTION_PLAY_PAUSE
            }
            val intent = Intent(context, MusicService::class.java).apply {
                this.action = action
                setPackage(context.packageName)
            }
            try {
                androidx.core.content.ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                // Background-start restriction: fall back to a PendingIntent, which the system allows from a widget tap
                try {
                    android.app.PendingIntent.getForegroundService(
                        context, cmd.hashCode(), intent,
                        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
                    ).send()
                } catch (e2: Exception) {
                    android.util.Log.e("PulseMusicWidget", "Could not start service: ${e2.message}")
                }
            }
        }
    }
}

/**
 * Safely downsamples artwork to a maximum of 128x128 to prevent RemoteViews IPC
 * buffer overflows (TransactionTooLargeException) and eliminate widget rendering lag.
 */
private fun decodeDownsampledBitmap(context: Context, artUri: String?, targetSize: Int = 128): Bitmap? {
    if (artUri.isNullOrBlank()) return null
    return try {
        if (artUri.startsWith("http")) {
            val c = java.net.URL(artUri).openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 4000; c.readTimeout = 4000
            val bytes = c.inputStream.use { it.readBytes() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= targetSize && bounds.outHeight / (sample * 2) >= targetSize) sample *= 2
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            })
        }
        val uri = Uri.parse(artUri)
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }

        // Measure dimensions first
        if (uri.scheme == "file") {
            val file = java.io.File(uri.path ?: "")
            if (!file.exists()) return null
            BitmapFactory.decodeFile(file.absolutePath, options)
        } else {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
        }

        if (options.outWidth <= 0 || options.outHeight <= 0) return null

        var sampleSize = 1
        while (options.outWidth / (sampleSize * 2) >= targetSize && options.outHeight / (sampleSize * 2) >= targetSize) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565 // Memory-efficient bitmap format
        }

        if (uri.scheme == "file") {
            val file = java.io.File(uri.path ?: "")
            BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
        } else {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            }
        }
    } catch (_: Exception) {
        null
    }
}
