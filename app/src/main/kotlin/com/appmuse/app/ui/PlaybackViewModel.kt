package com.appmuse.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.appmuse.app.data.PlaybackRepository
import com.appmuse.app.data.PlaybackRuntime
import com.appmuse.app.data.PlayerPreferences
import com.appmuse.app.model.LibraryTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PlaybackPage { NOW_PLAYING, QUEUE, SETTINGS, AUDIO_SETTINGS, APPEARANCE }

class PlaybackViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = PlaybackRepository(application)
    val state = repository.state
    val library = repository.library
    val message = repository.message
    val busy = repository.busy
    val settingsState = repository.preferences.settings
    val audioEffects = PlaybackRuntime.effects.state
    val deviceInfo = repository.info
    private val _page = MutableStateFlow(PlaybackPage.NOW_PLAYING)
    val page = _page.asStateFlow()

    fun control(action: String, position: Long = 0) = repository.control(action, position)
    fun queue() { _page.value = PlaybackPage.QUEUE }
    fun queue(action: String, index: Int = -1, target: Int = -1, track: LibraryTrack? = null) = repository.queue(action, index, target, track)
    fun restore() = repository.restore()
    fun effects() { _page.value = PlaybackPage.AUDIO_SETTINGS }
    fun appearance() { _page.value = PlaybackPage.APPEARANCE }
    fun settings() { _page.value = PlaybackPage.SETTINGS; repository.loadInfo() }
    fun nowPlaying() { _page.value = PlaybackPage.NOW_PLAYING }
    fun play(track: LibraryTrack, tracks: List<LibraryTrack>) { repository.play(tracks, track.id) }
    fun favorite() = repository.favorite()
    fun updateSettings(transform: (PlayerPreferences) -> PlayerPreferences) = repository.updateSettings(transform)
    fun refreshLibrary() = repository.refreshLibrary()
    fun restoreHidden() = repository.restoreHidden()
    fun retry() = repository.connect()
    fun dismissMessage() = repository.dismissMessage()
    override fun onCleared() { repository.close() }
}
