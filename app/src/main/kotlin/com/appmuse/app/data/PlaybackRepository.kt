package com.appmuse.app.data

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.text.format.Formatter
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.appmuse.app.model.LibraryTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class QueueTrack(
    val id: String, val title: String, val artist: String, val album: String,
    val artwork: Uri?, val duration: Long,
)

data class PlaybackSnapshot(
    val queue: List<QueueTrack> = emptyList(), val index: Int = 0,
    val playing: Boolean = false, val buffering: Boolean = false,
    val position: Long = 0, val duration: Long = 0,
    val shuffle: Boolean = false, val repeat: Int = Player.REPEAT_MODE_OFF,
) { val current: QueueTrack? get() = queue.getOrNull(index) }

sealed interface PlaybackUiState {
    data object Loading : PlaybackUiState
    data class Ready(val playback: PlaybackSnapshot) : PlaybackUiState
    data class Error(val message: String) : PlaybackUiState
}

data class DeviceMusicInfo(
    val permission: Boolean = false, val songs: Int = 0, val hidden: Int = 0,
    val musicBytes: String = "", val freeBytes: String = "", val totalBytes: String = "",
)

/** Controller and database access live here; every UI talks to the same MediaSession. */
class PlaybackRepository(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val dao = LibraryDatabase.get(app).tracks()
    val preferences = PlaybackPreferences.get(app)
    private val _state = MutableStateFlow<PlaybackUiState>(PlaybackUiState.Loading)
    val state = _state.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()
    private val _library = MutableStateFlow<List<LibraryTrack>>(emptyList())
    val library = _library.asStateFlow()
    private val _info = MutableStateFlow(DeviceMusicInfo())
    val info = _info.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private var controller: MediaController? = null
    private var connecting = false
    private var operation = false
    private var queueDirty = true
    private var cachedQueue = emptyList<QueueTrack>()
    private var future: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_TIMELINE_CHANGED) || events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) queueDirty = true
            publish()
        }
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            _message.value = "This song is unavailable or unsupported. Choose another song or refresh your library."
        }
    }

    init {
        connect()
        scope.launch {
            try { dao.observeVisible().collect { _library.value = it } }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                _message.value = "The on-device library could not be opened. Try reopening Asali Player."
            }
        }
        scope.launch { PlaybackRuntime.error.collect { if (it != null) _message.value = it } }
        scope.launch {
            PlaybackRuntime.ready.collect { ready -> if (ready) publish() }
        }
        scope.launch { while (true) { delay(500); publish() } }
    }

    fun connect() {
        if (connecting || controller?.isConnected == true) return
        connecting = true
        _state.value = PlaybackUiState.Loading
        scope.launch {
            try {
                val pending = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java)))
                    .setListener(object : MediaController.Listener {
                        override fun onDisconnected(controller: MediaController) {
                            _state.value = PlaybackUiState.Error("The playback service disconnected. Reconnect to continue.")
                        }
                    }).buildAsync()
                future = pending
                controller = suspendCancellableCoroutine { continuation ->
                    pending.addListener({
                        if (continuation.isActive) {
                            try { continuation.resume(pending.get()) }
                            catch (error: Exception) { continuation.resumeWithException(error) }
                        }
                    }, ContextCompat.getMainExecutor(app))
                    continuation.invokeOnCancellation { MediaController.releaseFuture(pending) }
                }
                controller?.addListener(listener)
                queueDirty = true
                publish()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.value = PlaybackUiState.Error("Audio playback could not connect. Please retry.")
            } finally { connecting = false }
        }
    }

    private fun publish() {
        val player = controller ?: return
        if (!player.isConnected || !PlaybackRuntime.ready.value) return
        if (queueDirty) {
        cachedQueue = (0 until player.mediaItemCount).map { index ->
            val item = player.getMediaItemAt(index)
            val metadata = item.mediaMetadata
            QueueTrack(item.mediaId, metadata.title?.toString().orEmpty(), metadata.artist?.toString().orEmpty(),
                metadata.albumTitle?.toString().orEmpty(), metadata.artworkUri,
                metadata.extras?.getLong("durationMs") ?: 0)
        }
        queueDirty = false
        }
        val queue = cachedQueue
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it >= 0 }
            ?: queue.getOrNull(player.currentMediaItemIndex)?.duration ?: 0
        _state.value = PlaybackUiState.Ready(PlaybackSnapshot(queue, player.currentMediaItemIndex.coerceAtLeast(0),
            player.isPlaying, player.playbackState == Player.STATE_BUFFERING,
            player.currentPosition.coerceAtLeast(0), duration, player.shuffleModeEnabled, player.repeatMode))
    }

    fun control(action: String, position: Long = 0) = command { player ->
        when (action) {
            "play_pause" -> if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) player.pause() else {
                if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                player.prepare(); player.play()
            }
            "previous" -> player.seekToPrevious()
            "next" -> player.seekToNext()
            "seek" -> player.seekTo(position.coerceAtLeast(0))
            "shuffle" -> player.shuffleModeEnabled = !player.shuffleModeEnabled
            "repeat" -> player.repeatMode = when (player.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun play(tracks: List<LibraryTrack>, selectedId: String) = command { player ->
        val visible = tracks.filter { it.available && !it.hidden }
        val selected = visible.indexOfFirst { it.id == selectedId }
        require(selected >= 0) { "This track is no longer in the library. Refresh and choose another song." }
        val unchangedQueue = player.mediaItemCount == visible.size && visible.indices.all {
            player.getMediaItemAt(it).mediaId == visible[it].id
        }
        if (unchangedQueue) player.seekToDefaultPosition(selected)
        else player.setMediaItems(visible.map { it.asMediaItem() }, selected, 0)
        queueDirty = true
        player.prepare(); player.play()
    }

    fun queue(action: String, index: Int = -1, target: Int = -1, track: LibraryTrack? = null) = command { player ->
        when (action) {
            "add" -> {
                requireNotNull(track) { "Choose a song to add." }
                player.addMediaItem(track.asMediaItem())
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
            }
            "play" -> if (index in 0 until player.mediaItemCount) { player.seekToDefaultPosition(index); player.prepare(); player.play() }
            "remove" -> if (index in 0 until player.mediaItemCount) player.removeMediaItem(index)
            "move" -> if (index in 0 until player.mediaItemCount && target in 0 until player.mediaItemCount) player.moveMediaItem(index, target)
            "clear" -> player.clearMediaItems()
        }
    }

    fun restore() {
        if (operation) return
        operation = true; _busy.value = true
        scope.launch {
            try {
                val player = controller?.takeIf { it.isConnected } ?: error("Reconnect playback before restoring a session.")
                val saved = preferences.readSession()
                val byId = dao.all().filter { it.available && !it.hidden }.associateBy { it.id }
                val found = saved.ids.mapIndexedNotNull { i, id -> byId[id]?.let { i to it } }
                require(found.isNotEmpty()) { "There is no playable saved session. Choose music from your library first." }
                val selected = found.indexOfFirst { it.first == saved.index }.takeIf { it >= 0 } ?: 0
                player.setMediaItems(found.map { it.second.asMediaItem() }, selected,
                    if (found[selected].first == saved.index) saved.position.coerceAtLeast(0) else 0)
                player.shuffleModeEnabled = saved.shuffle
                player.repeatMode = saved.repeat.coerceIn(0, 2)
                player.prepare(); player.playWhenReady = saved.playing
                if (found.size != saved.ids.size) _message.value = "Unavailable songs were skipped while restoring your session."
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _message.value = error.message ?: "The saved session could not be restored."
            } finally { operation = false; _busy.value = false; publish() }
        }
    }

    fun updateSettings(transform: (PlayerPreferences) -> PlayerPreferences) {
        scope.launch {
            try { preferences.update(transform) }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                _message.value = "Your settings could not be saved. Check available device storage."
            }
        }
    }

    fun favorite() = work {
        val id = controller?.currentMediaItem?.mediaId ?: return@work
        dao.toggleFavorite(id)
    }

    fun refreshLibrary() = work {
        MediaStoreRepository(app).scan()
        loadInfo()
    }

    fun restoreHidden() = work { dao.restoreHidden(); loadInfo() }
    fun loadInfo() {
        scope.launch {
            try {
                val all = dao.all()
                val stats = StatFs(app.filesDir.absolutePath)
                _info.value = DeviceMusicInfo(MediaStoreRepository(app).hasMusicAccess(), all.count { it.available && !it.hidden },
                    all.count { it.hidden }, Formatter.formatFileSize(app, all.filter { it.available }.sumOf { it.sizeBytes }),
                    Formatter.formatFileSize(app, stats.availableBytes), Formatter.formatFileSize(app, stats.totalBytes))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _message.value = "Storage information could not be read. Try again."
            }
        }
    }

    fun dismissMessage() { _message.value = null; PlaybackRuntime.report(null) }

    private fun command(block: (MediaController) -> Unit) {
        try {
            val player = controller?.takeIf { it.isConnected && PlaybackRuntime.ready.value }
                ?: error("Playback is still connecting. Please retry in a moment.")
            block(player)
            publish()
        } catch (error: Exception) { _message.value = error.message ?: "Android could not perform this playback action." }
    }

    private fun work(block: suspend () -> Unit) {
        if (operation) return
        operation = true; _busy.value = true
        scope.launch {
            try { block() }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                _message.value = error.message ?: "This change could not be saved on your device."
            } finally { operation = false; _busy.value = false }
        }
    }

    fun close() {
        controller?.removeListener(listener)
        future?.let(MediaController::releaseFuture)
        scope.cancel()
    }
}
