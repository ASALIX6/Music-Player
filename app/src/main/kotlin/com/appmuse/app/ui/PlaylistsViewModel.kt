package com.appmuse.app.ui

import android.app.Application
import android.database.sqlite.SQLiteConstraintException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.appmuse.app.data.MediaStoreRepository
import com.appmuse.app.data.PlaylistRepository
import com.appmuse.app.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface PlaylistsUiState {
    data object Loading : PlaylistsUiState
    data class Success(val snapshot: PlaylistSnapshot) : PlaylistsUiState
    data class Error(val message: String) : PlaylistsUiState
}

data class PlaylistEditor(
    val id: String? = null,
    val name: String = "",
    val trackIds: List<String> = emptyList(),
    val query: String = "",
    val error: String? = null,
)

class PlaylistsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = PlaylistRepository(application)
    private val music = MediaStoreRepository(application)
    private val _state = MutableStateFlow<PlaylistsUiState>(PlaylistsUiState.Loading)
    val state = _state.asStateFlow()
    private val _selectedId = MutableStateFlow<String?>(null)
    val selectedId = _selectedId.asStateFlow()
    private val _editor = MutableStateFlow<PlaylistEditor?>(null)
    val editor = _editor.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()
    private var observer: Job? = null

    init { load() }

    fun load() {
        observer?.cancel()
        _state.value = PlaylistsUiState.Loading
        observer = viewModelScope.launch {
            try {
                repository.snapshots.collect { snapshot ->
                    _state.value = PlaylistsUiState.Success(snapshot)
                    if (_selectedId.value != null && snapshot.playlists.none { it.record.id == _selectedId.value }) {
                        _selectedId.value = null
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.value = PlaylistsUiState.Error("Playlists could not be opened on this device. Please retry.")
            }
        }
    }

    fun open(id: String) { if (!_busy.value) { _selectedId.value = id; _message.value = null } }
    fun back() { if (!_busy.value) { _editor.value = null; _selectedId.value = null; _message.value = null } }
    fun beginCreate() { if (!_busy.value) { _editor.value = PlaylistEditor(); _message.value = null } }
    fun beginEdit(id: String) {
        if (_busy.value) return
        val playlist = snapshot()?.playlists?.find { it.record.id == id } ?: return
        _editor.value = PlaylistEditor(id, playlist.record.name, playlist.songs.map { it.trackId })
        _message.value = null
    }
    fun cancelEdit() { if (!_busy.value) _editor.value = null }
    fun name(value: String) { if (!_busy.value) _editor.value = _editor.value?.copy(name = value, error = null) }
    fun search(value: String) { _editor.value = _editor.value?.copy(query = value) }
    fun toggleSong(id: String) {
        if (_busy.value) return
        val draft = _editor.value ?: return
        _editor.value = draft.copy(trackIds = if (id in draft.trackIds) draft.trackIds - id else draft.trackIds + id, error = null)
    }
    fun matchingTracks(snapshot: PlaylistSnapshot, query: String): List<LibraryTrack> = snapshot.tracks
        .filter { query.isBlank() || it.title.contains(query.trim(), true) || it.artist.contains(query.trim(), true) }
        .sortedBy { it.title.lowercase(java.util.Locale.ENGLISH) }

    fun createPlaylist() {
        if (_editor.value?.id != null) return
        saveEditor()
    }
    fun editPlaylist() {
        if (_editor.value?.id == null) return
        saveEditor()
    }
    private fun saveEditor() {
        if (_busy.value) return
        val draft = _editor.value ?: return
        try { normalizedPlaylistName(draft.name) }
        catch (error: IllegalArgumentException) { _editor.value = draft.copy(error = error.message); return }
        mutate {
            val id = repository.save(draft.id, draft.name, draft.trackIds)
            _selectedId.value = id
            _editor.value = null
        }
    }
    fun removeSong(id: String, trackId: String) = mutate { repository.remove(id, trackId) }
    fun moveSong(id: String, trackId: String, offset: Int) = mutate { repository.move(id, trackId, offset) }
    fun deletePlaylist(id: String) = mutate {
        repository.delete(id)
        _selectedId.value = null
    }

    fun playPlaylist(id: String, play: (List<LibraryTrack>) -> Unit) {
        if (_busy.value) return
        _message.value = null
        if (!music.hasMusicAccess()) {
            _message.value = "Music access is required. Open Music Library and allow music access before playing."
            return
        }
        val playlist = snapshot()?.playlists?.find { it.record.id == id } ?: return
        val tracks = playlist.playableTracks
        if (tracks.isEmpty()) {
            _message.value = "This playlist has no available songs. Manage it to add music from your library."
            return
        }
        if (tracks.size != playlist.songs.size) _message.value = "Hidden or unavailable songs were skipped."
        play(tracks)
    }
    fun dismissMessage() { _message.value = null }
    private fun snapshot(): PlaylistSnapshot? = (_state.value as? PlaylistsUiState.Success)?.snapshot

    private fun mutate(block: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        _message.value = null
        viewModelScope.launch {
            try { block() }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                val message = when (error) {
                    is IllegalArgumentException -> error.message ?: "Check the playlist details and try again."
                    is SQLiteConstraintException -> "This playlist conflicts with saved data. Choose another name or reopen it."
                    else -> "The playlist change could not be saved. Please try again."
                }
                val draft = _editor.value
                if (draft != null) _editor.value = draft.copy(error = message) else _message.value = message
            } finally { _busy.value = false }
        }
    }
}
