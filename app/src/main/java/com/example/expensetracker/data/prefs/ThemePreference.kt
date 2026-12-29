package com.example.expensetracker.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

class ThemePreference(private val context: Context) {

    private val KEY_DARK = booleanPreferencesKey("dark_theme")
    private val KEY_UPI_OCR_DIAGNOSTICS = booleanPreferencesKey("upi_ocr_diagnostics")
    private val KEY_DIAGNOSTICS_UNLOCKED = booleanPreferencesKey("diagnostics_unlocked")

    val isDarkTheme: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_DARK] ?: true
    }

    val isUpiOcrDiagnosticsEnabled: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_UPI_OCR_DIAGNOSTICS] ?: false
    }

    val isDiagnosticsUnlocked: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_DIAGNOSTICS_UNLOCKED] ?: false
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.dataStore.edit { it[KEY_DARK] = dark }
    }

    suspend fun setUpiOcrDiagnosticsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_UPI_OCR_DIAGNOSTICS] = enabled }
    }

    suspend fun setDiagnosticsUnlocked(unlocked: Boolean) {
        context.dataStore.edit { it[KEY_DIAGNOSTICS_UNLOCKED] = unlocked }
    }
}
