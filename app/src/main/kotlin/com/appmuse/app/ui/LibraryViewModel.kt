package com.appmuse.app.ui

import android.app.Application
import android.content.IntentSender
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.appmuse.app.data.DeleteFileResult
import com.appmuse.app.data.MediaStoreRepository
import com.appmuse.app.model.LibraryFolder
import com.appmuse.app.model.LibraryTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface LibraryUiState {
    data object Loading : LibraryUiState
    data object PermissionRequired : LibraryUiState
    data class Success(val tracks: List<LibraryTrack>) : LibraryUiState
    data class Error(val message: String) : LibraryUiState
}

data class LibraryDeleteAuthorization(
    val track: LibraryTrack,
    val sender: IntentSender,
    val retryAfterApproval: Boolean,
)

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = MediaStoreRepository(application)
    private val _state = MutableStateFlow<LibraryUiState>(LibraryUiState.Loading)
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()
    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy = _busy.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()
    private val _authorization = MutableStateFlow<LibraryDeleteAuthorization?>(null)
    val authorization = _authorization.asStateFlow()
    private val scanMutex = Mutex()
    private var cached = emptyList<LibraryTrack>()
    private var observerJob: Job? = null
    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                repository.tracks.collect { tracks ->
                    cached = tracks
                    if (repository.hasMusicAccess() && _state.value !is LibraryUiState.Error) {
                        _state.value = LibraryUiState.Success(tracks)
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.value = LibraryUiState.Error("The local library could not be opened. Please try again.")
            }
        }
        onForeground()
    }

    fun onForeground() {
        if (!repository.hasMusicAccess()) {
            observerJob?.cancel()
            observerJob = null
            _state.value = LibraryUiState.PermissionRequired
            return
        }
        if (observerJob == null) {
            observerJob = viewModelScope.launch {
                try {
                    repository.changes.collectLatest {
                        delay(600)
                        refresh()
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    _message.value = "Automatic refresh is unavailable. Returning to the app will refresh your music."
                }
            }
        }
        refresh()
    }

    fun discover(granted: Boolean) {
        if (granted) onForeground() else {
            _state.value = LibraryUiState.PermissionRequired
            _message.value = "Music access was not granted. Try again or enable Music and audio in Android app settings."
        }
    }

    fun browse() = onForeground()

    fun refresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            scanMutex.withLock {
                _refreshing.value = true
                if (_state.value !is LibraryUiState.Success) _state.value = LibraryUiState.Loading
                try {
                    repository.scan()
                    cached = repository.dao.all().filter { it.available && !it.hidden }
                    _state.value = LibraryUiState.Success(cached)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    if (!repository.hasMusicAccess()) _state.value = LibraryUiState.PermissionRequired
                    else _state.value = LibraryUiState.Error(error.message ?: "Music could not be scanned. Please try again.")
                } finally { _refreshing.value = false }
            }
        }
    }

    fun favorite(track: LibraryTrack) = mutate(track) { repository.favorite(track) }
    fun hide(track: LibraryTrack) = mutate(track) { repository.hide(track) }
    fun restoreHidden() {
        viewModelScope.launch {
            try { repository.restoreHidden() }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                _message.value = "Hidden songs could not be restored. Please try again."
            }
        }
    }

    fun deleteFile(track: LibraryTrack) = mutate(track, keepBusy = true) {
        when (val result = repository.deleteFile(track)) {
            DeleteFileResult.Deleted -> _busy.value -= track.id
            is DeleteFileResult.Authorization -> {
                _authorization.value = LibraryDeleteAuthorization(track, result.sender, result.retryAfterApproval)
            }
        }
    }

    fun deletionResult(approved: Boolean) {
        val request = _authorization.value ?: return
        _authorization.value = null
        viewModelScope.launch {
            try {
                if (approved) {
                    if (request.retryAfterApproval) repository.deleteFile(request.track)
                    else repository.confirmDeleted(request.track)
                    refresh()
                } else _message.value = "Deletion cancelled. Your music file was not deleted."
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _message.value = error.message ?: "Android could not delete this file. It has not been hidden."
            } finally { _busy.value -= request.track.id }
        }
    }

    fun dismissMessage() { _message.value = null }

    fun selectTracks(tracks: List<LibraryTrack>, section: com.appmuse.app.model.LibrarySection,
                     sort: com.appmuse.app.model.TrackSort, query: String, group: String?): List<LibraryTrack> =
        com.appmuse.app.model.libraryTracks(tracks, section, sort).filter { track ->
            val matchesGroup = section != com.appmuse.app.model.LibrarySection.ALBUMS || group == null ||
                com.appmuse.app.model.albumKey(track) == group
            matchesGroup && (query.isBlank() || listOf(track.title, track.artist, track.album, track.folder)
                .any { it.contains(query.trim(), ignoreCase = true) })
        }

    fun folderChildren(tracks: List<LibraryTrack>, parent: String?): List<LibraryFolder> =
        com.appmuse.app.model.libraryFolderChildren(tracks, parent)

    fun folderDirectTracks(tracks: List<LibraryTrack>, parent: String?): List<LibraryTrack> =
        tracks.filter { parent != null && com.appmuse.app.model.folderKey(it) == parent }

    fun parentFolder(folder: String?): String? = com.appmuse.app.model.parentLibraryFolder(folder)

    private fun mutate(track: LibraryTrack, keepBusy: Boolean = false, block: suspend () -> Unit) {
        if (track.id in _busy.value) return
        _busy.value += track.id
        _message.value = null
        viewModelScope.launch {
            try { block() }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                _message.value = if (error is SecurityException) "Android did not allow this action. Check music permissions and try again."
                    else error.message ?: "This change could not be saved. Please try again."
                _busy.value -= track.id
            } finally { if (!keepBusy) _busy.value -= track.id }
        }
    }
}
