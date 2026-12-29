package com.example.expensetracker.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.accountDataStore by preferencesDataStore(name = "account_preferences")

class AccountPreference(private val context: Context) {
    private val lastUsedAccountKey = longPreferencesKey("last_used_account_id")

    val lastUsedAccountId: Flow<Long?> = context.accountDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> preferences[lastUsedAccountKey] }

    suspend fun setLastUsedAccountId(accountId: Long) {
        context.accountDataStore.edit { preferences -> preferences[lastUsedAccountKey] = accountId }
    }
}