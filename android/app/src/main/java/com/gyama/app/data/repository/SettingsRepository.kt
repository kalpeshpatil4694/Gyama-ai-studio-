package com.gyama.app.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.gyama.app.core.domain.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.gyamaDataStore: DataStore<Preferences> by preferencesDataStore(name = "gyama_settings")

data class UserSettings(
    val language: AppLanguage = AppLanguage.MARATHI,
    val darkTheme: Boolean = true,
    val strictLocalOnly: Boolean = true
)

class SettingsRepository(private val context: Context) {

    private val KEY_LANGUAGE = stringPreferencesKey("language")
    private val KEY_DARK_THEME = booleanPreferencesKey("dark_theme")
    private val KEY_STRICT_LOCAL = booleanPreferencesKey("strict_local_only")

    val settingsFlow: Flow<UserSettings> = context.gyamaDataStore.data.map { prefs ->
        val langCode = prefs[KEY_LANGUAGE] ?: AppLanguage.MARATHI.code
        UserSettings(
            language = if (langCode == AppLanguage.ENGLISH.code) AppLanguage.ENGLISH else AppLanguage.MARATHI,
            darkTheme = prefs[KEY_DARK_THEME] ?: true,
            strictLocalOnly = prefs[KEY_STRICT_LOCAL] ?: true
        )
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.gyamaDataStore.edit { it[KEY_LANGUAGE] = language.code }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.gyamaDataStore.edit { it[KEY_DARK_THEME] = enabled }
    }
}
