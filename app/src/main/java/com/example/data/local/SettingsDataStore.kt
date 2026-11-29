package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore by preferencesDataStore(name = "iconcraft_prefs")

enum class WallpaperMode {
    DARK, LIGHT, CUSTOM
}

data class StudioPreferences(
    val activeProjectId: String? = null,
    val darkThemeOverride: Boolean? = null,
    val wallpaperMode: WallpaperMode = WallpaperMode.DARK,
    val customWallpaperPath: String? = null,
    val previewIconScale: Float = 1.0f,
    val showDesktopLabels: Boolean = true,
    val previewCalendarDay: Int = 28,
    val showSafeGuides: Boolean = true
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val ACTIVE_PROJECT_ID = stringPreferencesKey("active_project_id")
        val DARK_THEME_MODE = stringPreferencesKey("dark_theme_mode") // SYSTEM, DARK, LIGHT
        val WALLPAPER_MODE = stringPreferencesKey("wallpaper_mode")
        val CUSTOM_WALLPAPER_PATH = stringPreferencesKey("custom_wallpaper_path")
        val PREVIEW_ICON_SCALE = floatPreferencesKey("preview_icon_scale")
        val SHOW_DESKTOP_LABELS = booleanPreferencesKey("show_desktop_labels")
        val PREVIEW_CALENDAR_DAY = intPreferencesKey("preview_calendar_day")
        val SHOW_SAFE_GUIDES = booleanPreferencesKey("show_safe_guides")
    }

    val preferences: Flow<StudioPreferences> = context.studioDataStore.data.map { prefs ->
        val darkOverride = when (prefs[Keys.DARK_THEME_MODE]) {
            "DARK" -> true
            "LIGHT" -> false
            else -> null
        }
        val wallpaper = runCatching {
            WallpaperMode.valueOf(prefs[Keys.WALLPAPER_MODE] ?: WallpaperMode.DARK.name)
        }.getOrDefault(WallpaperMode.DARK)

        StudioPreferences(
            activeProjectId = prefs[Keys.ACTIVE_PROJECT_ID],
            darkThemeOverride = darkOverride,
            wallpaperMode = wallpaper,
            customWallpaperPath = prefs[Keys.CUSTOM_WALLPAPER_PATH],
            previewIconScale = (prefs[Keys.PREVIEW_ICON_SCALE] ?: 1.0f).coerceIn(0.85f, 1.15f),
            showDesktopLabels = prefs[Keys.SHOW_DESKTOP_LABELS] ?: true,
            previewCalendarDay = (prefs[Keys.PREVIEW_CALENDAR_DAY] ?: 28).coerceIn(1, 31),
            showSafeGuides = prefs[Keys.SHOW_SAFE_GUIDES] ?: true
        )
    }

    suspend fun setActiveProjectId(projectId: String) {
        context.studioDataStore.edit { it[Keys.ACTIVE_PROJECT_ID] = projectId }
    }

    suspend fun setDarkThemeOverride(dark: Boolean?) {
        context.studioDataStore.edit {
            it[Keys.DARK_THEME_MODE] = when (dark) {
                true -> "DARK"
                false -> "LIGHT"
                null -> "SYSTEM"
            }
        }
    }

    suspend fun setWallpaperMode(mode: WallpaperMode, customPath: String? = null) {
        context.studioDataStore.edit {
            it[Keys.WALLPAPER_MODE] = mode.name
            if (customPath != null) {
                it[Keys.CUSTOM_WALLPAPER_PATH] = customPath
            }
        }
    }

    suspend fun setPreviewIconScale(scale: Float) {
        context.studioDataStore.edit { it[Keys.PREVIEW_ICON_SCALE] = scale.coerceIn(0.85f, 1.15f) }
    }

    suspend fun setShowDesktopLabels(show: Boolean) {
        context.studioDataStore.edit { it[Keys.SHOW_DESKTOP_LABELS] = show }
    }

    suspend fun setPreviewCalendarDay(day: Int) {
        context.studioDataStore.edit { it[Keys.PREVIEW_CALENDAR_DAY] = day.coerceIn(1, 31) }
    }

    suspend fun setShowSafeGuides(show: Boolean) {
        context.studioDataStore.edit { it[Keys.SHOW_SAFE_GUIDES] = show }
    }
}
