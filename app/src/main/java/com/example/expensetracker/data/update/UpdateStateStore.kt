package com.example.expensetracker.data.update

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.updateDataStore: DataStore<Preferences> by preferencesDataStore(name = "update_state")

interface UpdateStateStore {
    val state: Flow<StoredUpdateState>

    suspend fun recordCheckAttempt(timestampMillis: Long)

    suspend fun saveRelease(release: UpdateRelease, dismissedVersion: String?)

    suspend fun dismissVersion(version: String)
}

class DataStoreUpdateStateStore(context: Context) : UpdateStateStore {
    private val dataStore = context.applicationContext.updateDataStore

    override val state: Flow<StoredUpdateState> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences ->
            val version = preferences[Keys.releaseVersion]
            val apkUrl = preferences[Keys.apkUrl]
            val release = if (version != null && apkUrl != null) {
                UpdateRelease(
                    version = version,
                    releaseNotes = preferences[Keys.releaseNotes].orEmpty(),
                    apkUrl = apkUrl,
                )
            } else {
                null
            }
            StoredUpdateState(
                lastCheckMillis = preferences[Keys.lastCheckMillis] ?: 0L,
                release = release,
                dismissedVersion = preferences[Keys.dismissedVersion],
            )
        }

    override suspend fun recordCheckAttempt(timestampMillis: Long) {
        dataStore.edit { it[Keys.lastCheckMillis] = timestampMillis }
    }

    override suspend fun saveRelease(release: UpdateRelease, dismissedVersion: String?) {
        dataStore.edit { preferences ->
            preferences[Keys.releaseVersion] = release.version
            preferences[Keys.releaseNotes] = release.releaseNotes
            preferences[Keys.apkUrl] = release.apkUrl
            if (dismissedVersion == null) {
                preferences.remove(Keys.dismissedVersion)
            } else {
                preferences[Keys.dismissedVersion] = dismissedVersion
            }
        }
    }

    override suspend fun dismissVersion(version: String) {
        dataStore.edit { it[Keys.dismissedVersion] = version }
    }

    private object Keys {
        val lastCheckMillis = longPreferencesKey("last_update_check_millis")
        val releaseVersion = stringPreferencesKey("latest_release_version")
        val releaseNotes = stringPreferencesKey("latest_release_notes")
        val apkUrl = stringPreferencesKey("latest_release_apk_url")
        val dismissedVersion = stringPreferencesKey("dismissed_update_version")
    }
}