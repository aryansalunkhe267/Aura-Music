package com.example.ui

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Small look-and-feel switches (album colours, frosted blur, custom accent). */
object UiPrefs {
    private var prefs: android.content.SharedPreferences? = null
    val albumColors = mutableStateOf(true)
    val frosted = mutableStateOf(false)
    /** 0 = use the theme's own accent */
    val accent = mutableStateOf(0)

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("pulse_ui_prefs", Context.MODE_PRIVATE)
        prefs = p
        albumColors.value = p.getBoolean("album_colors", true)
        frosted.value = p.getBoolean("frosted", false)
        accent.value = p.getInt("accent", 0)
    }
    fun setAlbumColors(v: Boolean) { albumColors.value = v; prefs?.edit()?.putBoolean("album_colors", v)?.apply() }
    fun setFrosted(v: Boolean) { frosted.value = v; prefs?.edit()?.putBoolean("frosted", v)?.apply() }
    fun setAccent(v: Int) { accent.value = v; prefs?.edit()?.putInt("accent", v)?.apply() }
}

/** Dominant colour of a cover image (darkened a little so white text stays readable), or null. */
@Composable
fun rememberArtColor(art: String?): Color? {
    val context = LocalContext.current
    var color by remember(art) { mutableStateOf<Color?>(null) }
    LaunchedEffect(art) {
        if (art.isNullOrBlank()) return@LaunchedEffect
        color = withContext(Dispatchers.IO) {
            try {
                val req = ImageRequest.Builder(context).data(art).allowHardware(false).size(128).build()
                val bmp = ((ImageLoader(context).execute(req) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                if (bmp == null) null else {
                    val p = Palette.from(bmp).generate()
                    val c = p.getDarkVibrantColor(p.getDominantColor(0xFF2A2A2E.toInt()))
                    val hsv = FloatArray(3); android.graphics.Color.colorToHSV(c, hsv)
                    hsv[2] = hsv[2].coerceIn(0.28f, 0.55f)
                    Color(android.graphics.Color.HSVToColor(hsv))
                }
            } catch (e: Exception) { null }
        }
    }
    return color
}
