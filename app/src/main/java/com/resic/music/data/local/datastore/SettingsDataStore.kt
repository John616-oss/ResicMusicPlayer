package com.resic.music.data.local.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.resic.music.domain.model.AccentTheme
import com.resic.music.domain.model.AppFontStyle
import com.resic.music.domain.model.AppSettings
import com.resic.music.domain.model.CornerShapeStyle
import com.resic.music.domain.model.EqualizerConfig
import com.resic.music.domain.model.NowPlayingLayout
import com.resic.music.domain.model.OnlineTrackItem
import com.resic.music.domain.model.OnlineVideoItem
import com.resic.music.domain.model.RepeatModeSetting
import com.resic.music.domain.model.VinylSkin
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class CachedOnlineRecommendations(
    val seedKey: String,
    val seedLabel: String,
    val items: List<OnlineVideoItem>,
    val fetchedAtMs: Long
)

data class CachedUnifiedRecommendations(
    val seedKey: String,
    val seedLabel: String,
    val items: List<OnlineTrackItem>,
    val fetchedAtMs: Long
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "resic_settings")

@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val AUTO_PLAY = booleanPreferencesKey("auto_play")
        val RESUME_LAST = booleanPreferencesKey("resume_last")
        val GAPLESS = booleanPreferencesKey("gapless")
        val CROSSFADE = intPreferencesKey("crossfade_sec")
        val DEFAULT_SHUFFLE = booleanPreferencesKey("default_shuffle")
        val DEFAULT_REPEAT = stringPreferencesKey("default_repeat")
        val PURE_BLACK = booleanPreferencesKey("pure_black_amoled")
        val GLASS_INTENSITY = floatPreferencesKey("glass_intensity")
        val ACCENT_THEME = stringPreferencesKey("accent_theme")
        val FONT_STYLE = stringPreferencesKey("font_style")
        val CORNER_STYLE = stringPreferencesKey("corner_style")
        val VINYL_SKIN = stringPreferencesKey("vinyl_skin")
        val DYNAMIC_ARTWORK = booleanPreferencesKey("dynamic_artwork")
        val ANIMATIONS = booleanPreferencesKey("animations_enabled")
        val NOW_PLAYING_LAYOUT = stringPreferencesKey("now_playing_layout")
        val EXCLUDED_FOLDERS = stringSetPreferencesKey("excluded_folders")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET = intPreferencesKey("eq_preset")
        val EQ_BASS = intPreferencesKey("eq_bass")
        val EQ_VIRTUALIZER = intPreferencesKey("eq_virtualizer")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val RECOMMENDATIONS_CACHE_JSON = stringPreferencesKey("online_recommendations_cache")
        val UNIFIED_RECS_CACHE_JSON = stringPreferencesKey("unified_recommendations_cache_v2")
    }

    private val gson = Gson()

    private fun parseNowPlayingLayout(raw: String?): NowPlayingLayout = when (raw) {
        "VINYL" -> NowPlayingLayout.VINYL
        "CASSETTE" -> NowPlayingLayout.CASSETTE
        "MINIMAL" -> NowPlayingLayout.MINIMAL
        "FULLSCREEN", "POSTER", "LYRICS" -> NowPlayingLayout.FULLSCREEN
        "CLASSIC", "DEFAULT" -> NowPlayingLayout.CLASSIC
        else -> NowPlayingLayout.CLASSIC
    }

    private fun readSettings(prefs: Preferences): AppSettings = AppSettings(
        autoPlay = prefs[Keys.AUTO_PLAY] ?: true,
        resumeLastPlayed = prefs[Keys.RESUME_LAST] ?: true,
        gaplessPlayback = prefs[Keys.GAPLESS] ?: true,
        crossfadeSec = prefs[Keys.CROSSFADE] ?: 2,
        defaultShuffle = prefs[Keys.DEFAULT_SHUFFLE] ?: false,
        defaultRepeat = prefs[Keys.DEFAULT_REPEAT]?.let {
            runCatching { RepeatModeSetting.valueOf(it) }.getOrNull()
        } ?: RepeatModeSetting.OFF,
        pureBlackAmoled = prefs[Keys.PURE_BLACK] ?: true,
        glassIntensity = prefs[Keys.GLASS_INTENSITY] ?: 0.68f,
        accentTheme = prefs[Keys.ACCENT_THEME]?.let {
            runCatching { AccentTheme.valueOf(it) }.getOrNull()
        } ?: AccentTheme.VIOLET,
        fontStyle = prefs[Keys.FONT_STYLE]?.let {
            runCatching { AppFontStyle.valueOf(it) }.getOrNull()
        } ?: AppFontStyle.MODERN,
        cornerStyle = prefs[Keys.CORNER_STYLE]?.let {
            runCatching { CornerShapeStyle.valueOf(it) }.getOrNull()
        } ?: CornerShapeStyle.ROUNDED,
        vinylSkin = prefs[Keys.VINYL_SKIN]?.let {
            runCatching { VinylSkin.valueOf(it) }.getOrNull()
        } ?: VinylSkin.BLACK,
        dynamicArtworkBackground = prefs[Keys.DYNAMIC_ARTWORK] ?: true,
        animationsEnabled = prefs[Keys.ANIMATIONS] ?: true,
        nowPlayingLayout = parseNowPlayingLayout(prefs[Keys.NOW_PLAYING_LAYOUT]),
        excludedFolders = prefs[Keys.EXCLUDED_FOLDERS] ?: emptySet(),
        equalizer = EqualizerConfig(
            enabled = prefs[Keys.EQ_ENABLED] ?: true,
            presetIndex = prefs[Keys.EQ_PRESET] ?: 0,
            bassBoostStrength = (prefs[Keys.EQ_BASS] ?: 250).toShort(),
            virtualizerStrength = (prefs[Keys.EQ_VIRTUALIZER] ?: 250).toShort(),
            playbackSpeed = prefs[Keys.PLAYBACK_SPEED] ?: 1.0f
        )
    )

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        readSettings(prefs)
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val current = readSettings(prefs)
            val next = transform(current)
            prefs[Keys.AUTO_PLAY] = next.autoPlay
            prefs[Keys.RESUME_LAST] = next.resumeLastPlayed
            prefs[Keys.GAPLESS] = next.gaplessPlayback
            prefs[Keys.CROSSFADE] = next.crossfadeSec
            prefs[Keys.DEFAULT_SHUFFLE] = next.defaultShuffle
            prefs[Keys.DEFAULT_REPEAT] = next.defaultRepeat.name
            prefs[Keys.PURE_BLACK] = next.pureBlackAmoled
            prefs[Keys.GLASS_INTENSITY] = next.glassIntensity
            prefs[Keys.ACCENT_THEME] = next.accentTheme.name
            prefs[Keys.FONT_STYLE] = next.fontStyle.name
            prefs[Keys.CORNER_STYLE] = next.cornerStyle.name
            prefs[Keys.VINYL_SKIN] = next.vinylSkin.name
            prefs[Keys.DYNAMIC_ARTWORK] = next.dynamicArtworkBackground
            prefs[Keys.ANIMATIONS] = next.animationsEnabled
            prefs[Keys.NOW_PLAYING_LAYOUT] = next.nowPlayingLayout.name
            prefs[Keys.EXCLUDED_FOLDERS] = next.excludedFolders
            prefs[Keys.EQ_ENABLED] = next.equalizer.enabled
            prefs[Keys.EQ_PRESET] = next.equalizer.presetIndex
            prefs[Keys.EQ_BASS] = next.equalizer.bassBoostStrength.toInt()
            prefs[Keys.EQ_VIRTUALIZER] = next.equalizer.virtualizerStrength.toInt()
            prefs[Keys.PLAYBACK_SPEED] = next.equalizer.playbackSpeed
        }
    }

    suspend fun loadRecommendationsCache(): CachedOnlineRecommendations? {
        val raw = context.dataStore.data.first()[Keys.RECOMMENDATIONS_CACHE_JSON] ?: return null
        return runCatching {
            gson.fromJson(raw, CachedOnlineRecommendations::class.java)
        }.getOrNull()
    }

    suspend fun saveRecommendationsCache(cache: CachedOnlineRecommendations) {
        context.dataStore.edit { prefs ->
            prefs[Keys.RECOMMENDATIONS_CACHE_JSON] = gson.toJson(cache)
        }
    }

    suspend fun loadUnifiedRecommendationsCache(): CachedUnifiedRecommendations? {
        val raw = context.dataStore.data.first()[Keys.UNIFIED_RECS_CACHE_JSON] ?: return null
        return runCatching {
            gson.fromJson(raw, CachedUnifiedRecommendations::class.java)
        }.getOrNull()
    }

    suspend fun saveUnifiedRecommendationsCache(cache: CachedUnifiedRecommendations) {
        val sanitized = cache.copy(items = cache.items.map { it.copy(transientStreamUrl = null) })
        context.dataStore.edit { prefs ->
            prefs[Keys.UNIFIED_RECS_CACHE_JSON] = gson.toJson(sanitized)
        }
    }
}
