package com.appmuse.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.playerDataStore by preferencesDataStore("asali_player")

@Serializable
data class PlayerPreferences(
    val accentHex: String = "FF5478",
    val restoreSession: Boolean = true,
    val equalizer: Boolean = false,
    val preset: String = "Normal",
    val bandLevels: List<Int> = emptyList(),
    val bassEnabled: Boolean = false,
    val bassStrength: Int = 0,
    val virtualizerEnabled: Boolean = false,
    val virtualizerStrength: Int = 0,
    val loudnessEnabled: Boolean = false,
    val loudnessGain: Int = 0,
)

@Serializable
data class SavedPlayback(
    val ids: List<String> = emptyList(),
    val index: Int = 0,
    val position: Long = 0,
    val playing: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Int = 0,
    val shuffleOrder: List<Int> = emptyList(),
)

/** One DataStore instance and one atomic preferences document for the whole app. */
class PlaybackPreferences private constructor(context: Context) {
    private val store = context.applicationContext.playerDataStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val settingsKey = stringPreferencesKey("settings")
    private val sessionKey = stringPreferencesKey("session")
    val settings = store.data.map { values -> decodeSettings(values[settingsKey]) }
        .catch { emit(PlayerPreferences()) }
        .stateIn(scope, SharingStarted.Eagerly, PlayerPreferences())

    suspend fun settingsNow(): PlayerPreferences {
        var result = PlayerPreferences()
        store.edit { result = decodeSettings(it[settingsKey]) }
        return result
    }

    suspend fun update(transform: (PlayerPreferences) -> PlayerPreferences) {
        store.edit { values -> values[settingsKey] = json.encodeToString(transform(decodeSettings(values[settingsKey]))) }
    }

    suspend fun saveSession(session: SavedPlayback) {
        store.edit { it[sessionKey] = json.encodeToString(session) }
    }

    suspend fun readSession(): SavedPlayback {
        var result = SavedPlayback()
        store.edit { values ->
            result = values[sessionKey]?.let { runCatching { json.decodeFromString<SavedPlayback>(it) }.getOrNull() }
                ?: SavedPlayback()
        }
        return result
    }

    private fun decodeSettings(raw: String?): PlayerPreferences = raw?.let {
        runCatching { json.decodeFromString<PlayerPreferences>(it) }.getOrNull()
    } ?: PlayerPreferences()

    companion object {
        @Volatile private var instance: PlaybackPreferences? = null
        fun get(context: Context): PlaybackPreferences = instance ?: synchronized(this) {
            instance ?: PlaybackPreferences(context).also { instance = it }
        }
    }
}
