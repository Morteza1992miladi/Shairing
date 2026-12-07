package com.example.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.ButtonAppearanceConfig
import com.example.model.TransferHistoryRecord
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "shetab_prefs")

data class StorageFolderConfig(
    val treeUriString: String? = null,
    val folderName: String = AppPreferencesRepository.DEFAULT_STORAGE_FOLDER
)

class AppPreferencesRepository(private val context: Context) {

    companion object {
        const val DEFAULT_STORAGE_FOLDER = "SimpleShare"
        const val DEFAULT_LANGUAGE_TAG = "fa"
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private object Keys {
        val DEVICE_NICKNAME = stringPreferencesKey("device_nickname")
        val THEME_PREFERENCE = stringPreferencesKey("theme_preference")
        val LANGUAGE_TAG = stringPreferencesKey("language_tag")
        val STORAGE_TREE_URI = stringPreferencesKey("storage_tree_uri")
        val STORAGE_FOLDER_NAME = stringPreferencesKey("storage_folder_name")
        val TRANSFER_HISTORY = stringPreferencesKey("transfer_history")
        val PROFILE_PHOTO_PATH = stringPreferencesKey("profile_photo_path")
        val ALLOW_PROFILE_DOWNLOAD = booleanPreferencesKey("allow_profile_download")
        val BACKGROUND_PHOTO_PATH = stringPreferencesKey("background_photo_path")
        val BUTTON_APPEARANCE_JSON = stringPreferencesKey("button_appearance_json")
    }

    private val defaultDeviceName: String
        get() = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android Device"

    val deviceNickname: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.DEVICE_NICKNAME]?.takeIf { it.isNotBlank() } ?: defaultDeviceName
    }

    val themePreference: Flow<ThemePreference> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.THEME_PREFERENCE]
        runCatching { if (raw != null) ThemePreference.valueOf(raw) else ThemePreference.DARK }
            .getOrDefault(ThemePreference.DARK)
    }

    val languageTag: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.LANGUAGE_TAG]?.takeIf { it.isNotBlank() } ?: DEFAULT_LANGUAGE_TAG
    }

    val storageConfig: Flow<StorageFolderConfig> = context.dataStore.data.map { prefs ->
        val treeUri = prefs[Keys.STORAGE_TREE_URI]?.takeIf { it.isNotBlank() }
        val folder = prefs[Keys.STORAGE_FOLDER_NAME] ?: DEFAULT_STORAGE_FOLDER
        StorageFolderConfig(
            treeUriString = treeUri,
            folderName = folder
        )
    }

    val transferHistory: Flow<List<TransferHistoryRecord>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.TRANSFER_HISTORY] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<TransferHistoryRecord>>(raw) }
            .getOrDefault(emptyList())
    }

    val profilePhotoPath: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[Keys.PROFILE_PHOTO_PATH]?.takeIf { it.isNotBlank() }
    }

    val allowProfileDownload: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.ALLOW_PROFILE_DOWNLOAD] ?: true
    }

    val backgroundPhotoPath: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[Keys.BACKGROUND_PHOTO_PATH]?.takeIf { it.isNotBlank() }
    }

    val buttonAppearance: Flow<ButtonAppearanceConfig> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.BUTTON_APPEARANCE_JSON] ?: return@map ButtonAppearanceConfig()
        runCatching { json.decodeFromString<ButtonAppearanceConfig>(raw).normalized() }
            .getOrDefault(ButtonAppearanceConfig())
    }

    suspend fun setDeviceNickname(name: String) {
        val clean = name.trim().take(32)
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            prefs[Keys.DEVICE_NICKNAME] = clean
        }
    }

    suspend fun setThemePreference(pref: ThemePreference) {
        context.dataStore.edit { prefs ->
            prefs[Keys.THEME_PREFERENCE] = pref.name
        }
    }

    suspend fun setLanguageTag(tag: String) {
        val clean = tag.trim().ifEmpty { DEFAULT_LANGUAGE_TAG }
        AppLanguageHelper.syncCachedLanguageTag(context, clean)
        context.dataStore.edit { prefs ->
            prefs[Keys.LANGUAGE_TAG] = clean
        }
    }

    suspend fun setStorageTreeUri(uriString: String?) {
        context.dataStore.edit { prefs ->
            if (uriString.isNullOrBlank()) {
                prefs.remove(Keys.STORAGE_TREE_URI)
            } else {
                prefs[Keys.STORAGE_TREE_URI] = uriString
            }
        }
    }

    suspend fun setStorageFolderName(folderName: String) {
        val cleaned = folderName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(48)
        context.dataStore.edit { prefs ->
            prefs[Keys.STORAGE_FOLDER_NAME] = cleaned
        }
    }

    suspend fun setProfilePhotoPath(path: String?) {
        context.dataStore.edit { prefs ->
            if (path.isNullOrBlank()) {
                prefs.remove(Keys.PROFILE_PHOTO_PATH)
            } else {
                prefs[Keys.PROFILE_PHOTO_PATH] = path
            }
        }
    }

    suspend fun setAllowProfileDownload(allowed: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ALLOW_PROFILE_DOWNLOAD] = allowed
        }
    }

    suspend fun setBackgroundPhotoPath(path: String?) {
        context.dataStore.edit { prefs ->
            if (path.isNullOrBlank()) {
                prefs.remove(Keys.BACKGROUND_PHOTO_PATH)
            } else {
                prefs[Keys.BACKGROUND_PHOTO_PATH] = path
            }
        }
    }

    suspend fun setButtonAppearance(config: ButtonAppearanceConfig) {
        val normalized = config.normalized()
        context.dataStore.edit { prefs ->
            prefs[Keys.BUTTON_APPEARANCE_JSON] = json.encodeToString(normalized)
        }
    }

    suspend fun addHistoryRecords(records: List<TransferHistoryRecord>) {
        if (records.isEmpty()) return
        context.dataStore.edit { prefs ->
            val currentRaw = prefs[Keys.TRANSFER_HISTORY]
            val current = if (currentRaw != null) {
                runCatching { json.decodeFromString<List<TransferHistoryRecord>>(currentRaw) }
                    .getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val updated = (records + current).take(150)
            prefs[Keys.TRANSFER_HISTORY] = json.encodeToString(updated)
        }
    }

    suspend fun clearHistory() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.TRANSFER_HISTORY)
        }
    }
}
