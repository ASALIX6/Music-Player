// APPBUILDER-NATIVE-CAPABILITY:playlists.create_playlist
// APPBUILDER-NATIVE-CAPABILITY:playlists.edit_playlist
// APPBUILDER-NATIVE-CAPABILITY:playlists.play_playlist
// APPBUILDER-NATIVE-CAPABILITY:navigation.playlists
package com.appmuse.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.appmuse.app.R
import com.appmuse.app.data.PlaybackUiState
import com.appmuse.app.model.*
import com.appmuse.app.ui.PlaybackViewModel
import com.appmuse.app.ui.PlaylistEditor
import com.appmuse.app.ui.PlaylistsUiState
import com.appmuse.app.ui.PlaylistsViewModel
import com.appmuse.app.ui.components.EmptyState
import com.appmuse.app.ui.components.ErrorView
import com.appmuse.app.ui.components.SkeletonList
import com.appmuse.app.ui.theme.AppSpacing
import com.appmuse.app.ui.design.ProfileSurface
import coil.compose.AsyncImage

@Composable
fun PlaylistsScreen(vm: PlaylistsViewModel = viewModel(), playback: PlaybackViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val selectedId by vm.selectedId.collectAsStateWithLifecycle()
    val editor by vm.editor.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val playerState by playback.state.collectAsStateWithLifecycle()
    val playerMessage by playback.message.collectAsStateWithLifecycle()
    val playerBusy by playback.busy.collectAsStateWithLifecycle()
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = editor != null || selectedId != null) {
        if (editor != null) vm.cancelEdit() else vm.back()
    }

    Column(Modifier.fillMaxSize()) {
        if (message != null) PlaylistMessage(message.orEmpty(), vm::dismissMessage)
        if (playerMessage != null) PlaylistMessage(playerMessage.orEmpty(), playback::dismissMessage)
        when (val current = state) {
            PlaylistsUiState.Loading -> SkeletonList(count = 4)
            is PlaylistsUiState.Error -> ErrorView(current.message, onRetry = vm::load)
            is PlaylistsUiState.Success -> {
                val snapshot = current.snapshot
                val draft = editor
                val selected = snapshot.playlists.find { it.record.id == selectedId }
                if (draft != null) {
                    PlaylistEditorContent(draft, snapshot, busy, vm)
                } else if (selected != null) {
                    PlaylistDetailContent(selected, busy, playerState is PlaybackUiState.Ready && !playerBusy,
                        back = vm::back, edit = { vm.beginEdit(selected.record.id) },
                        delete = { deletingId = selected.record.id },
                        play = { vm.playPlaylist(selected.record.id) { tracks -> playback.play(tracks.first(), tracks) } },
                        remove = { vm.removeSong(selected.record.id, it) },
                        move = { id, offset -> vm.moveSong(selected.record.id, id, offset) })
                } else {
                    Button(onClick = vm::beginCreate, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.base)) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(AppSpacing.sm))
                        Text(stringResource(R.string.appmuse_action_playlists_create_playlist))
                    }
                    if (snapshot.playlists.isEmpty()) {
                        EmptyState(title = "Your mixes start here", message = "Create a playlist and choose songs from your music library. Everything stays on your phone.",
                            icon = Icons.Filled.LibraryMusic, modifier = Modifier.weight(1f))
                    } else {
                        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(AppSpacing.base),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                            items(snapshot.playlists, key = { it.record.id }) { playlist ->
                                PlaylistCard(playlist, busy, playerState is PlaybackUiState.Ready && !playerBusy,
                                    open = { vm.open(playlist.record.id) },
                                    manage = { vm.open(playlist.record.id); vm.beginEdit(playlist.record.id) },
                                    play = { vm.playPlaylist(playlist.record.id) { tracks -> playback.play(tracks.first(), tracks) } })
                            }
                        }
                    }
                }
                if (playerState is PlaybackUiState.Error) {
                    Text((playerState as PlaybackUiState.Error).message, Modifier.padding(horizontal = AppSpacing.base),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = playback::retry, modifier = Modifier.padding(horizontal = AppSpacing.base)) {
                        Text("Reconnect playback")
                    }
                } else if (playerState is PlaybackUiState.Loading) {
                    Text("Connecting to playback…", Modifier.padding(AppSpacing.base), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val deleting = snapshot.playlists.find { it.record.id == deletingId }
                if (deleting != null) {
                    AlertDialog(onDismissRequest = { if (!busy) deletingId = null },
                        icon = { Icon(Icons.Filled.DeleteOutline, contentDescription = null) },
                        title = { Text("Delete playlist?") },
                        text = { Text("Delete “${deleting.record.name}”? Only this playlist is removed. Music files on your phone are never deleted.") },
                        confirmButton = {
                            TextButton(onClick = { vm.deletePlaylist(deleting.record.id); deletingId = null }, enabled = !busy) {
                                Text("Delete playlist", color = MaterialTheme.colorScheme.error)
                            }
                        }, dismissButton = { TextButton(onClick = { deletingId = null }, enabled = !busy) { Text("Keep playlist") } })
                }
            }
        }
    }
}

@Composable
private fun PlaylistCard(playlist: PlaylistContent, busy: Boolean, playerReady: Boolean,
                         open: () -> Unit, manage: () -> Unit, play: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Row(Modifier.fillMaxWidth().padding(AppSpacing.md), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            Row(Modifier.weight(1f).clickable(enabled = !busy, onClick = open),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                val artwork = playlist.songs.firstNotNullOfOrNull { it.track?.artworkUri }
                Box(Modifier.size(AppSpacing.xxl).clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.LibraryMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    if (artwork != null) AsyncImage(model = artwork, contentDescription = null,
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f)) {
                    Text(playlist.record.name, style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${playlist.songs.size} songs", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = play, enabled = !busy && playerReady && playlist.playableTracks.isNotEmpty()) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Play ${playlist.record.name}",
                    tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = manage, enabled = !busy) {
                Icon(Icons.Filled.Edit, contentDescription = "Manage ${playlist.record.name}")
            }
        }
    }
}

@Composable
private fun PlaylistDetailContent(playlist: PlaylistContent, busy: Boolean, playerReady: Boolean,
                                  back: () -> Unit, edit: () -> Unit, delete: () -> Unit, play: () -> Unit,
                                  remove: (String) -> Unit, move: (String, Int) -> Unit) {
    LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(), contentPadding = PaddingValues(AppSpacing.base),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
        item {
            TextButton(onClick = back, enabled = !busy) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                Spacer(Modifier.width(AppSpacing.sm))
                Text("All playlists")
            }
            Text(playlist.record.name, style = MaterialTheme.typography.headlineSmall)
            Text("${playlist.songs.size} songs · ${formatTrackDuration(playlist.playableTracks.sumOf { it.durationMs })}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = play, enabled = !busy && playerReady && playlist.playableTracks.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(AppSpacing.sm))
                Text(stringResource(R.string.appmuse_action_playlists_play_playlist))
            }
            OutlinedButton(onClick = edit, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.appmuse_action_playlists_edit_playlist))
            }
            TextButton(onClick = delete, enabled = !busy) { Text("Delete playlist", color = MaterialTheme.colorScheme.error) }
        }
        if (playlist.songs.isEmpty()) item {
            EmptyState(title = "No songs in this playlist", message = "Manage this playlist to add music from your library.",
                icon = Icons.Filled.MusicNote)
        }
        items(playlist.songs, key = { it.trackId }) { song ->
            val index = playlist.songs.indexOf(song)
            ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(AppSpacing.md)) {
                    PlaylistSongLabel(song.track, if (song.playable) null else "Hidden or unavailable on this device")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(onClick = { move(song.trackId, -1) }, enabled = !busy && index > 0) {
                            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move ${song.track?.title ?: "song"} up")
                        }
                        IconButton(onClick = { move(song.trackId, 1) }, enabled = !busy && index < playlist.songs.lastIndex) {
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move ${song.track?.title ?: "song"} down")
                        }
                        IconButton(onClick = { remove(song.trackId) }, enabled = !busy) {
                            Icon(Icons.Filled.RemoveCircleOutline, contentDescription = "Remove ${song.track?.title ?: "song"} from playlist")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistEditorContent(draft: PlaylistEditor, snapshot: PlaylistSnapshot, busy: Boolean, vm: PlaylistsViewModel) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = AppSpacing.base), verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            Text(if (draft.id == null) stringResource(R.string.appmuse_action_playlists_create_playlist)
                else stringResource(R.string.appmuse_action_playlists_edit_playlist), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(value = draft.name, onValueChange = vm::name, enabled = !busy, singleLine = true,
                modifier = Modifier.fillMaxWidth(), label = { Text("Playlist name") }, isError = draft.error != null,
                supportingText = { Text("${draft.name.length}/80 characters") })
            if (draft.error != null) Text(draft.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            Text("${draft.trackIds.size} songs selected. Each song is added once.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Existing hidden or unavailable songs stay saved until removed from the playlist.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(value = draft.query, onValueChange = vm::search, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("Search songs or artists") }, leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) })
        }
        val tracks = vm.matchingTracks(snapshot, draft.query)
        if (tracks.isEmpty()) {
            EmptyState(title = if (snapshot.tracks.isEmpty()) "No library songs yet" else "No matching songs",
                message = if (snapshot.tracks.isEmpty()) "Open Music Library and allow music access to discover your songs. You can save an empty playlist now."
                    else "Try another title or artist.", icon = Icons.Filled.MusicNote, modifier = Modifier.weight(1f))
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(AppSpacing.base),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                items(tracks, key = { it.id }) { track ->
                    val checked = track.id in draft.trackIds
                    ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().heightIn(min = AppSpacing.xxl).clickable(enabled = !busy) { vm.toggleSong(track.id) }
                            .padding(AppSpacing.md), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                            Box(Modifier.weight(1f)) { PlaylistSongLabel(track) }
                            Checkbox(checked = checked, onCheckedChange = null, enabled = !busy)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(AppSpacing.base), horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
            verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = vm::cancelEdit, enabled = !busy) { Text("Cancel") }
            Button(onClick = { if (draft.id == null) vm.createPlaylist() else vm.editPlaylist() },
                enabled = !busy && draft.name.isNotBlank(), modifier = Modifier.weight(1f)) {
                Text(if (busy) "Saving…" else if (draft.id == null) stringResource(R.string.appmuse_action_playlists_create_playlist) else "Save changes")
            }
        }
    }
}

@Composable
private fun PlaylistSongLabel(track: LibraryTrack?, hint: String? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.md), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(AppSpacing.xxl).background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.medium),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(track?.title ?: "Unavailable song", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(hint ?: "${track?.artist.orEmpty()} · ${formatTrackDuration(track?.durationMs ?: 0)}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlaylistMessage(message: String, dismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = AppSpacing.base, end = AppSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            IconButton(onClick = dismiss) { Icon(Icons.Filled.Close, contentDescription = "Dismiss playlist message") }
        }
    }
}
