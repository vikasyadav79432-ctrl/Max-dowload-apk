package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppThemeMode
import com.example.domain.model.DownloadFolderOption
import com.example.domain.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.videoMaxDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "videomax_preferences"
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DOWNLOAD_FOLDER = stringPreferencesKey("download_folder")
        val CUSTOM_FOLDER_URI = stringPreferencesKey("custom_folder_uri")
        val CUSTOM_FOLDER_LABEL = stringPreferencesKey("custom_folder_label")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
        val USE_SYSTEM_DM = booleanPreferencesKey("use_system_download_manager")
    }

    val preferencesFlow: Flow<UserPreferences> = context.videoMaxDataStore.data.map { prefs ->
        val theme = prefs[Keys.THEME_MODE]?.let { name ->
            runCatching { AppThemeMode.valueOf(name) }.getOrNull()
        } ?: AppThemeMode.MIDNIGHT_NAVY

        val folder = prefs[Keys.DOWNLOAD_FOLDER]?.let { name ->
            runCatching { DownloadFolderOption.valueOf(name) }.getOrNull()
        } ?: DownloadFolderOption.DOWNLOADS_VIDEOMAX

        UserPreferences(
            themeMode = theme,
            downloadFolder = folder,
            customFolderUri = prefs[Keys.CUSTOM_FOLDER_URI],
            customFolderLabel = prefs[Keys.CUSTOM_FOLDER_LABEL],
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY] ?: false,
            useSystemDownloadManager = prefs[Keys.USE_SYSTEM_DM] ?: false
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.videoMaxDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDownloadFolder(option: DownloadFolderOption) {
        context.videoMaxDataStore.edit { it[Keys.DOWNLOAD_FOLDER] = option.name }
    }

    suspend fun setCustomFolder(uri: String, label: String) {
        context.videoMaxDataStore.edit {
            it[Keys.DOWNLOAD_FOLDER] = DownloadFolderOption.CUSTOM_SAF.name
            it[Keys.CUSTOM_FOLDER_URI] = uri
            it[Keys.CUSTOM_FOLDER_LABEL] = label
        }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.videoMaxDataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setUseSystemDownloadManager(enabled: Boolean) {
        context.videoMaxDataStore.edit { it[Keys.USE_SYSTEM_DM] = enabled }
    }
}
