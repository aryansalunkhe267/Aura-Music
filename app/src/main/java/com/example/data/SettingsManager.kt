package com.example.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "pulse_music_user_prefs")

/**
 * High-contrast, premium color schemes required by Solace Music.
 */
enum class AppThemePreset(
    val displayName: String,
    val backgroundColorHex: Long,
    val surfaceColorHex: Long,
    val cardColorHex: Long,
    val primaryAccentHex: Long,
    val secondaryAccentHex: Long,
    val textColorHex: Long
) {
    APPLE_GLASS(
        "Apple Glass (Frosted)",
        0xFF000000,
        0xFF1C1C1F,
        0xFF2A2A2E, // soft frosted-grey cards
        0xFFFFFFFF, // white controls like Apple Music / iOS
        0xFFC7C7CC,
        0xFFFFFFFF
    ),
    APPLE_MUSIC(
        "Apple Music (Red)",
        0xFF000000,
        0xFF1C1C1E,
        0xFF2C2C2E,
        0xFFFA2D48, // Apple Music red-pink
        0xFFFF6482,
        0xFFFFFFFF
    ),
    RADIOACTIVE_GREEN(
        "Radioactive / Neon Green",
        0xFF000000, // Pure OLED #000000
        0xFF080D08,
        0xFF101910,
        0xFF39FF14, // Intense #39FF14 accents
        0xFF00F5D4,
        0xFFFFFFFF
    ),
    CYBERPUNK_MAGENTA(
        "Cyberpunk Magenta / Cyan",
        0xFF0A0518,
        0xFF140D26,
        0xFF21153E,
        0xFFFF007F, // Neon Magenta
        0xFF00F0FF, // Neon Cyan
        0xFFFFFFFF
    ),
    NORDIC_SLATE(
        "Nordic Slate & Frost White",
        0xFF13171F,
        0xFF1C222D,
        0xFF262E3D,
        0xFFE2E8F0, // Frost White
        0xFF94A3B8,
        0xFFFFFFFF
    ),
    AMBER_GOLD(
        "Amber Gold & Deep Obsidian",
        0xFF0A0907, // Deep Obsidian
        0xFF16130E,
        0xFF231E15,
        0xFFFFB300, // Amber Gold
        0xFFFF8F00,
        0xFFFFFFFF
    ),
    SPOTIFY_OLED(
        "Spotify Green (OLED)",
        0xFF000000,
        0xFF121212,
        0xFF1E1E1E,
        0xFF1DB954,
        0xFF00F5D4,
        0xFFFFFFFF
    ),
    ELECTRIC_BLUE(
        "Electric Blue & Cyber Grey",
        0xFF080B10,
        0xFF101622,
        0xFF182234,
        0xFF0070F3,
        0xFF00DFD8,
        0xFFFFFFFF
    ),
    SUNSET_ORANGE(
        "Sunset Orange & Deep Obsidian",
        0xFF0C0908,
        0xFF181210,
        0xFF241C18,
        0xFFFF5722,
        0xFFFF9800,
        0xFFFFFFFF
    )
}

enum class PlayerUIStyle {
    SPOTIFY_FLUID, SAMSUNG_MINIMALIST
}

class SettingsManager(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("pulse_music_settings", Context.MODE_PRIVATE)

    private val ioScope = CoroutineScope(Dispatchers.IO)

    companion object {
        val KEY_THEME_PRESET = stringPreferencesKey("theme_preset")
        val KEY_WALLPAPER_URI = stringPreferencesKey("wallpaper_uri")
        val KEY_WALLPAPER_SCRIM = floatPreferencesKey("wallpaper_scrim_alpha")
        val KEY_PLAYER_STYLE = stringPreferencesKey("player_style")
        val KEY_SPOTIFY_CLIENT_ID = stringPreferencesKey("spotify_client_id")
        val KEY_SPOTIFY_REDIRECT_URI = stringPreferencesKey("spotify_redirect_uri")
    }

    // Audio & Playback
    private val _bitrate = MutableStateFlow(prefs.getString("bitrate", "320 kbps") ?: "320 kbps")
    val bitrate: StateFlow<String> = _bitrate.asStateFlow()

    private val _crossfadeSeconds = MutableStateFlow(prefs.getInt("crossfade_sec", 0))
    val crossfadeSeconds: StateFlow<Int> = _crossfadeSeconds.asStateFlow()

    private val _sleepTimerRemainingMinutes = MutableStateFlow<Int?>(null)
    val sleepTimerRemainingMinutes: StateFlow<Int?> = _sleepTimerRemainingMinutes.asStateFlow()

    // Personalization & Themes (Persisted via DataStore)
    private val _themePreset = MutableStateFlow(
        try {
            AppThemePreset.valueOf(prefs.getString("theme_preset", AppThemePreset.APPLE_GLASS.name)!!)
        } catch (_: Exception) {
            AppThemePreset.APPLE_GLASS
        }
    )
    val themePreset: StateFlow<AppThemePreset> = _themePreset.asStateFlow()

    // Custom Wallpaper & Scrim (Persisted via DataStore)
    private val _customWallpaperUri = MutableStateFlow(prefs.getString("wallpaper_uri", null))
    val customWallpaperUri: StateFlow<String?> = _customWallpaperUri.asStateFlow()

    private val _wallpaperScrimAlpha = MutableStateFlow(prefs.getFloat("wallpaper_scrim_alpha", 0.50f))
    val wallpaperScrimAlpha: StateFlow<Float> = _wallpaperScrimAlpha.asStateFlow()

    private val _playerStyle = MutableStateFlow(
        try {
            PlayerUIStyle.valueOf(prefs.getString("player_style", PlayerUIStyle.SPOTIFY_FLUID.name)!!)
        } catch (_: Exception) {
            PlayerUIStyle.SPOTIFY_FLUID
        }
    )
    val playerStyle: StateFlow<PlayerUIStyle> = _playerStyle.asStateFlow()

    private val _visibleTabs = MutableStateFlow(
        prefs.getStringSet("visible_tabs", setOf("Tracks", "Playlists", "Albums", "Artists", "Folders"))
            ?: setOf("Tracks", "Playlists", "Albums", "Artists", "Folders")
    )
    val visibleTabs: StateFlow<Set<String>> = _visibleTabs.asStateFlow()

    // Remote Streaming Provider (Custom Instance Configuration)
    private val _streamingInstanceUrl = MutableStateFlow(
        prefs.getString("streaming_instance_url", "https://pipedapi.kavin.rocks/") ?: "https://pipedapi.kavin.rocks/"
    )
    val streamingInstanceUrl: StateFlow<String> = _streamingInstanceUrl.asStateFlow()

    // Spotify Developer Personal Credentials (Overrides 403 Forbidden on custom apps)
    private val _spotifyClientId = MutableStateFlow(prefs.getString("spotify_client_id", "") ?: "")
    val spotifyClientId: StateFlow<String> = _spotifyClientId.asStateFlow()

    private val _spotifyRedirectUri = MutableStateFlow(
        prefs.getString("spotify_redirect_uri", "pulsemusic://callback") ?: "pulsemusic://callback"
    )
    val spotifyRedirectUri: StateFlow<String> = _spotifyRedirectUri.asStateFlow()

    init {
        // Read initial state from Jetpack DataStore asynchronously
        ioScope.launch {
            try {
                val dataStorePrefs = context.settingsDataStore.data.first()
                dataStorePrefs[KEY_THEME_PRESET]?.let { name ->
                    try {
                        _themePreset.value = AppThemePreset.valueOf(name)
                    } catch (_: Exception) {}
                }
                // One-time switch of everybody to the new Apple Music style default
                if (!prefs.getBoolean("theme_v4_glass", false)) {
                    prefs.edit().putBoolean("theme_v4_glass", true).apply()
                    setThemePreset(AppThemePreset.APPLE_GLASS)
                }
                dataStorePrefs[KEY_WALLPAPER_URI]?.let { uri ->
                    _customWallpaperUri.value = if (uri.isBlank()) null else uri
                }
                dataStorePrefs[KEY_WALLPAPER_SCRIM]?.let { scrim ->
                    _wallpaperScrimAlpha.value = scrim
                }
                dataStorePrefs[KEY_SPOTIFY_CLIENT_ID]?.let { id ->
                    _spotifyClientId.value = id
                }
                dataStorePrefs[KEY_SPOTIFY_REDIRECT_URI]?.let { uri ->
                    _spotifyRedirectUri.value = if (uri.isBlank()) "pulsemusic://callback" else uri
                }
            } catch (_: Exception) {}
        }
    }

    fun setStreamingInstanceUrl(url: String) {
        val sanitized = if (!url.endsWith("/")) "$url/" else url
        _streamingInstanceUrl.value = sanitized
        prefs.edit().putString("streaming_instance_url", sanitized).apply()
    }

    // Data & Storage
    private val _downloadOverWifiOnly = MutableStateFlow(prefs.getBoolean("wifi_only", false))
    val downloadOverWifiOnly: StateFlow<Boolean> = _downloadOverWifiOnly.asStateFlow()

    fun setBitrate(value: String) {
        _bitrate.value = value
        prefs.edit().putString("bitrate", value).apply()
    }

    fun setCrossfadeSeconds(sec: Int) {
        _crossfadeSeconds.value = sec
        prefs.edit().putInt("crossfade_sec", sec).apply()
    }

    fun setSleepTimer(minutes: Int?) {
        _sleepTimerRemainingMinutes.value = minutes
    }

    fun setThemePreset(preset: AppThemePreset) {
        _themePreset.value = preset
        prefs.edit().putString("theme_preset", preset.name).apply()
        ioScope.launch {
            try {
                context.settingsDataStore.edit { ds ->
                    ds[KEY_THEME_PRESET] = preset.name
                }
            } catch (_: Exception) {}
        }
    }

    fun setCustomWallpaper(uriString: String?) {
        _customWallpaperUri.value = uriString
        prefs.edit().putString("wallpaper_uri", uriString).apply()
        ioScope.launch {
            try {
                context.settingsDataStore.edit { ds ->
                    ds[KEY_WALLPAPER_URI] = uriString ?: ""
                }
            } catch (_: Exception) {}
        }
    }

    fun setWallpaperScrimAlpha(alpha: Float) {
        val clamped = alpha.coerceIn(0.40f, 0.60f)
        _wallpaperScrimAlpha.value = clamped
        prefs.edit().putFloat("wallpaper_scrim_alpha", clamped).apply()
        ioScope.launch {
            try {
                context.settingsDataStore.edit { ds ->
                    ds[KEY_WALLPAPER_SCRIM] = clamped
                }
            } catch (_: Exception) {}
        }
    }

    fun setPlayerStyle(style: PlayerUIStyle) {
        _playerStyle.value = style
        prefs.edit().putString("player_style", style.name).apply()
    }

    fun toggleTabVisibility(tabName: String) {
        val current = _visibleTabs.value.toMutableSet()
        if (current.contains(tabName)) {
            if (current.size > 1) {
                current.remove(tabName)
            }
        } else {
            current.add(tabName)
        }
        _visibleTabs.value = current
        prefs.edit().putStringSet("visible_tabs", current).apply()
    }

    fun setSpotifyClientId(clientId: String) {
        val trimmed = clientId.trim()
        _spotifyClientId.value = trimmed
        prefs.edit().putString("spotify_client_id", trimmed).apply()
        ioScope.launch {
            try {
                context.settingsDataStore.edit { ds ->
                    ds[KEY_SPOTIFY_CLIENT_ID] = trimmed
                }
            } catch (_: Exception) {}
        }
    }

    fun setSpotifyRedirectUri(redirectUri: String) {
        val trimmed = redirectUri.trim()
        _spotifyRedirectUri.value = trimmed
        prefs.edit().putString("spotify_redirect_uri", trimmed).apply()
        ioScope.launch {
            try {
                context.settingsDataStore.edit { ds ->
                    ds[KEY_SPOTIFY_REDIRECT_URI] = trimmed
                }
            } catch (_: Exception) {}
        }
    }

    fun setDownloadOverWifiOnly(enabled: Boolean) {
        _downloadOverWifiOnly.value = enabled
        prefs.edit().putBoolean("wifi_only", enabled).apply()
    }

    fun calculateCacheSizeMb(): String {
        return try {
            val cacheDir = context.cacheDir
            val sizeBytes = getFolderSize(cacheDir)
            val mb = sizeBytes.toDouble() / (1024 * 1024)
            String.format("%.1f MB", mb)
        } catch (e: Exception) {
            "0.0 MB"
        }
    }

    fun clearCache(): Boolean {
        return try {
            val cacheDir = context.cacheDir
            cacheDir.deleteRecursively()
            cacheDir.mkdirs()
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun getFolderSize(dir: File): Long {
        var size = 0L
        dir.listFiles()?.forEach { file ->
            size += if (file.isDirectory) getFolderSize(file) else file.length()
        }
        return size
    }
}
