package com.appmuse.app.data

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.appmuse.app.MainActivity
import com.appmuse.app.model.LibraryTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

object PlaybackRuntime {
    private val _ready = MutableStateFlow(false)
    val ready = _ready.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    val effects = NativeAudioEffects()
    fun ready(value: Boolean) { _ready.value = value }
    fun report(message: String?) { _error.value = message }
}

fun LibraryTrack.asMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id).setUri(id)
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album)
        .setArtworkUri(artworkUri?.let(android.net.Uri::parse))
        .setExtras(Bundle().apply { putLong("durationMs", durationMs) }).build())
    .build()

/** The only ExoPlayer in the application. Media3 publishes notifications and a media session. */
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val snapshots = Channel<SavedPlayback>(Channel.CONFLATED)
    private var initialized = false
    private var savedIds = emptyList<String>()
    private var savedOrder = emptyList<Int>()
    private var countedId: String? = null
    private var counting: Job? = null

    override fun onCreate() {
        super.onCreate()
        PlaybackRuntime.ready(false)
        PlaybackRuntime.report(null)
        val preferences = PlaybackPreferences.get(this)
        player = ExoPlayer.Builder(this)
            .setMaxSeekToPreviousPositionMs(3_000L)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build()
        val intent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player).setSessionActivity(intent).build()
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) { PlaybackRuntime.effects.attach(audioSessionId) }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                countedId = null
                counting?.cancel()
            }
            override fun onEvents(player: Player, events: Player.Events) {
                if (!initialized) return
                // Media3 owns shuffle updates. Mutating shuffle here emits another timeline event.
                if (events.contains(Player.EVENT_TIMELINE_CHANGED)) cacheTimeline()
                persist()
                countListening()
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                PlaybackRuntime.report("This file cannot be played. It may have moved, been deleted, or require music access. Refresh the library or choose another track.")
            }
        })
        scope.launch {
            for (first in snapshots) {
                delay(350)
                var snapshot = first
                while (true) { snapshot = snapshots.tryReceive().getOrNull() ?: break }
                try { preferences.saveSession(snapshot) }
                catch (error: Exception) {
                    if (error is CancellationException) throw error
                    PlaybackRuntime.report("The playback session could not be saved. Check free device storage.")
                }
            }
        }
        scope.launch { preferences.settings.collect { PlaybackRuntime.effects.apply(it) } }
        scope.launch {
            try {
                val saved = preferences.readSession()
                val settings = preferences.settingsNow()
                if (settings.restoreSession && saved.ids.isNotEmpty()) {
                    val dao = LibraryDatabase.get(this@PlaybackService).tracks()
                    val byId = withContext(Dispatchers.IO) { dao.all().filter { it.available && !it.hidden }.associateBy { it.id } }
                    val surviving = saved.ids.mapIndexedNotNull { index, id -> byId[id]?.let { index to it } }
                    if (surviving.isNotEmpty()) {
                        val selected = surviving.indexOfFirst { it.first == saved.index }.takeIf { it >= 0 } ?: 0
                        player.setMediaItems(surviving.map { it.second.asMediaItem() }, selected,
                            if (surviving[selected].first == saved.index) saved.position.coerceAtLeast(0) else 0)
                        val remapped = saved.shuffleOrder.mapNotNull { original ->
                            surviving.indexOfFirst { it.first == original }.takeIf { it >= 0 }
                        }
                        val order = if (remapped.sorted() == surviving.indices.toList()) remapped else surviving.indices.shuffled()
                        player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order.toIntArray(), Random.nextLong()))
                        player.shuffleModeEnabled = saved.shuffle
                        player.repeatMode = saved.repeat.coerceIn(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL)
                        player.prepare()
                        player.playWhenReady = saved.playing
                        if (surviving.size < saved.ids.size) PlaybackRuntime.report("Some saved songs are unavailable and were skipped.")
                    } else PlaybackRuntime.report("Saved music is unavailable. Allow music access and refresh the library.")
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                PlaybackRuntime.report("The saved session could not be restored. Browse your library or retry restoration.")
            } finally {
                cacheTimeline()
                initialized = true
                PlaybackRuntime.ready(true)
            }
            while (true) {
                delay(2000)
                if (player.mediaItemCount > 0) persist()
                countListening()
            }
        }
    }

    private fun persist() {
        if (!initialized) return
        snapshots.trySend(SavedPlayback(
            ids = savedIds,
            index = player.currentMediaItemIndex.coerceAtLeast(0), position = player.currentPosition.coerceAtLeast(0),
            playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED,
            shuffle = player.shuffleModeEnabled, repeat = player.repeatMode, shuffleOrder = savedOrder,
        ))
    }

    private fun cacheTimeline() {
        savedIds = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        savedOrder = currentShuffleOrder()
    }

    private fun currentShuffleOrder(): List<Int> {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return emptyList()
        val indices = mutableListOf<Int>()
        var index = timeline.getFirstWindowIndex(true)
        while (index != C.INDEX_UNSET && indices.size < timeline.windowCount) {
            indices += index
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true)
        }
        return indices
    }

    private fun countListening() {
        val id = player.currentMediaItem?.mediaId ?: return
        if (!player.isPlaying) { counting?.cancel(); counting = null; return }
        if (countedId == id || counting?.isActive == true) return
        counting = scope.launch {
            delay(1000)
            if (player.isPlaying && player.currentMediaItem?.mediaId == id) {
                countedId = id
                try { LibraryDatabase.get(this@PlaybackService).tracks().recordPlay(id) }
                catch (error: Exception) {
                    if (error is CancellationException) throw error
                    PlaybackRuntime.report("Listening history could not be saved on this device.")
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        persist()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        persist()
        counting?.cancel()
        session?.release()
        player.release()
        PlaybackRuntime.effects.release()
        PlaybackRuntime.ready(false)
        // Let the final conflated snapshot flush before the writer scope is cancelled.
        snapshots.close()
        scope.launch { delay(300); scope.cancel() }
        super.onDestroy()
    }
}
