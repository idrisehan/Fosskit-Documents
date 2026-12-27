package com.fosskit.documents.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "fosskit_documents_prefs")

enum class AppThemeMode(val label: String) {
    OLED("Pure Black OLED"),
    DARK("Dark"),
    LIGHT("Light")
}

enum class AppAccent(val label: String, val hex: Long) {
    MONOCHROME("Monochrome", 0xFFFFFFFF),
    OCEAN_BLUE("Ocean Blue", 0xFF3B82F6),
    EMERALD("Emerald", 0xFF10B981),
    VIOLET("Violet", 0xFF8B5CF6),
    AMBER("Amber", 0xFFF59E0B),
    CRIMSON("Crimson", 0xFFEF4444)
}

class PreferencesManager(private val context: Context) {

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_ACCENT = stringPreferencesKey("accent")
        private val KEY_PDF_INVERT = booleanPreferencesKey("pdf_oled_invert")
        private val KEY_AUTO_SAVE = booleanPreferencesKey("editor_auto_save")
        private val KEY_EDITOR_FONT_SIZE = intPreferencesKey("editor_font_size")
        private val KEY_RECENT_FILES_JSON = stringPreferencesKey("recent_files_json")
        private val KEY_FAVORITE_URIS_JSON = stringPreferencesKey("favorite_uris_json")
    }

    val themeMode: Flow<AppThemeMode> = context.dataStore.data.map { prefs ->
        val raw = prefs[KEY_THEME_MODE] ?: AppThemeMode.OLED.name
        runCatching { AppThemeMode.valueOf(raw) }.getOrDefault(AppThemeMode.OLED)
    }

    val accent: Flow<AppAccent> = context.dataStore.data.map { prefs ->
        val raw = prefs[KEY_ACCENT] ?: AppAccent.MONOCHROME.name
        runCatching { AppAccent.valueOf(raw) }.getOrDefault(AppAccent.MONOCHROME)
    }

    val pdfOledInvert: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_PDF_INVERT] ?: false
    }

    val autoSave: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_AUTO_SAVE] ?: true
    }

    val editorFontSize: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[KEY_EDITOR_FONT_SIZE] ?: 15
    }

    val recentFilesJson: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_RECENT_FILES_JSON] ?: "[]"
    }

    val favoriteUrisJson: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_FAVORITE_URIS_JSON] ?: "[]"
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setAccent(accent: AppAccent) {
        context.dataStore.edit { it[KEY_ACCENT] = accent.name }
    }

    suspend fun setPdfOledInvert(enabled: Boolean) {
        context.dataStore.edit { it[KEY_PDF_INVERT] = enabled }
    }

    suspend fun setAutoSave(enabled: Boolean) {
        context.dataStore.edit { it[KEY_AUTO_SAVE] = enabled }
    }

    suspend fun setEditorFontSize(sizeSp: Int) {
        context.dataStore.edit { it[KEY_EDITOR_FONT_SIZE] = sizeSp.coerceIn(12, 24) }
    }

    suspend fun saveRecentFilesJson(json: String) {
        context.dataStore.edit { it[KEY_RECENT_FILES_JSON] = json }
    }

    suspend fun saveFavoriteUrisJson(json: String) {
        context.dataStore.edit { it[KEY_FAVORITE_URIS_JSON] = json }
    }
}