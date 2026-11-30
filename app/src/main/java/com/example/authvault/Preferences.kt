package com.example.authvault

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.preferences by preferencesDataStore("appearance_and_lock")
data class Options(
    val onboarded: Boolean = false,
    val timeout: Int = 30,
    val masked: Boolean = false,
    val compact: Boolean = false,
    val theme: String = "system",
    val accent: String = "",
    val card: String = "tonal",
    val sort: String = "manual"
)

@Singleton
class Settings @Inject constructor(@ApplicationContext context: Context) {
    private val store = context.preferences
    val options = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.map {
        Options(
            it[booleanPreferencesKey("onboarded")] ?: false,
            (it[intPreferencesKey("timeout")] ?: 30).takeIf { n -> n in setOf(0, 15, 30, 60, 300) } ?: 30,
            it[booleanPreferencesKey("masked")] ?: false,
            it[booleanPreferencesKey("compact")] ?: false,
            it[stringPreferencesKey("theme")] ?: "system",
            it[stringPreferencesKey("accent")].orEmpty(),
            it[stringPreferencesKey("card")] ?: "tonal",
            it[stringPreferencesKey("sort")] ?: "manual"
        )
    }
    suspend fun flag(name: String, value: Boolean) {
        store.edit { it[booleanPreferencesKey(name)] = value }
    }
    suspend fun choice(name: String, value: String) {
        store.edit { it[stringPreferencesKey(name)] = value }
    }
    suspend fun timeout(seconds: Int) {
        require(seconds in setOf(0, 15, 30, 60, 300))
        store.edit { it[intPreferencesKey("timeout")] = seconds }
    }
}
