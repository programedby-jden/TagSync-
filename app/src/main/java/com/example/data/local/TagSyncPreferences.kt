package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "tagsync_prefs")

enum class AppLanguage(val code: String) {
  SYSTEM("system"),
  ENGLISH("en"),
  PERSIAN("fa");

  companion object {
    fun fromCode(code: String?): AppLanguage =
      entries.firstOrNull { it.code == code } ?: SYSTEM
  }
}

data class UserPreferences(
  val safFolderUris: Set<String> = emptySet(),
  val embedCoverArtOnSync: Boolean = true,
  val overwriteLessDetailedTags: Boolean = true,
  val lastLibraryScanAt: Long = 0L,
  val appLanguage: AppLanguage = AppLanguage.SYSTEM,
)

class TagSyncPreferences(private val context: Context) {
  private object Keys {
    val SAF_FOLDERS = stringSetPreferencesKey("saf_folders")
    val EMBED_ART = booleanPreferencesKey("embed_art_on_sync")
    val OVERWRITE_LESS_DETAILED = booleanPreferencesKey("overwrite_less_detailed")
    val LAST_SCAN_AT = longPreferencesKey("last_scan_at")
    val APP_LANGUAGE = stringPreferencesKey("app_language")
  }

  val preferencesFlow: Flow<UserPreferences> =
    context.dataStore.data.map { prefs ->
      UserPreferences(
        safFolderUris = prefs[Keys.SAF_FOLDERS] ?: emptySet(),
        embedCoverArtOnSync = prefs[Keys.EMBED_ART] ?: true,
        overwriteLessDetailedTags = prefs[Keys.OVERWRITE_LESS_DETAILED] ?: true,
        lastLibraryScanAt = prefs[Keys.LAST_SCAN_AT] ?: 0L,
        appLanguage = AppLanguage.fromCode(prefs[Keys.APP_LANGUAGE]),
      )
    }

  suspend fun addSafFolderUri(uriString: String) {
    context.dataStore.edit { prefs ->
      val current = prefs[Keys.SAF_FOLDERS] ?: emptySet()
      prefs[Keys.SAF_FOLDERS] = current + uriString
    }
  }

  suspend fun removeSafFolderUri(uriString: String) {
    context.dataStore.edit { prefs ->
      val current = prefs[Keys.SAF_FOLDERS] ?: emptySet()
      prefs[Keys.SAF_FOLDERS] = current - uriString
    }
  }

  suspend fun setEmbedCoverArt(enabled: Boolean) {
    context.dataStore.edit { prefs -> prefs[Keys.EMBED_ART] = enabled }
  }

  suspend fun setOverwriteLessDetailed(enabled: Boolean) {
    context.dataStore.edit { prefs -> prefs[Keys.OVERWRITE_LESS_DETAILED] = enabled }
  }

  suspend fun setLastScanAt(timestampMs: Long) {
    context.dataStore.edit { prefs -> prefs[Keys.LAST_SCAN_AT] = timestampMs }
  }

  suspend fun setAppLanguage(language: AppLanguage) {
    context.dataStore.edit { prefs -> prefs[Keys.APP_LANGUAGE] = language.code }
  }
}
