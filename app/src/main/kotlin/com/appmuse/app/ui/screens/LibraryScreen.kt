// APPBUILDER-NATIVE-CAPABILITY:library.discover
// APPBUILDER-NATIVE-CAPABILITY:library.browse
// APPBUILDER-NATIVE-CAPABILITY:library.favorite
// APPBUILDER-NATIVE-CAPABILITY:library.hide
// APPBUILDER-NATIVE-CAPABILITY:library.delete_file
// APPBUILDER-NATIVE-CAPABILITY:navigation.library
package com.appmuse.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.appmuse.app.R
import com.appmuse.app.data.MediaStoreRepository
import com.appmuse.app.model.*
import com.appmuse.app.ui.LibraryUiState
import com.appmuse.app.ui.LibraryViewModel
import com.appmuse.app.ui.components.EmptyState
import com.appmuse.app.ui.components.ErrorView
import com.appmuse.app.ui.components.SkeletonList
import com.appmuse.app.ui.design.ProfileSurface
import com.appmuse.app.ui.theme.AppSpacing

/** Playback is provided by the shared playback feature; this screen never creates a player. */
@Composable
fun LibraryScreen(
    vm: LibraryViewModel = viewModel(),
    initialSection: LibrarySection = LibrarySection.RECENT,
    searchMode: Boolean = false,
    onTrackSelected: ((LibraryTrack, List<LibraryTrack>) -> Unit)? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val authorization by vm.authorization.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var sectionName by rememberSaveable { mutableStateOf(initialSection.name) }
    val section = LibrarySection.valueOf(sectionName)
    var sortName by rememberSaveable { mutableStateOf(TrackSort.TITLE.name) }
    var query by rememberSaveable { mutableStateOf("") }
    var groupKey by rememberSaveable { mutableStateOf<String?>(null) }
    var groupLabel by rememberSaveable { mutableStateOf<String?>(null) }
    var inspect by remember { mutableStateOf<LibraryTrack?>(null) }
    var confirmDelete by remember { mutableStateOf<LibraryTrack?>(null) }
    var legacyDelete by remember { mutableStateOf<LibraryTrack?>(null) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var localMessage by remember { mutableStateOf<String?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        vm.discover(granted)
    }
    val legacyDeleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val track = legacyDelete
        legacyDelete = null
        if (granted && track != null) vm.deleteFile(track)
        else localMessage = "File deletion needs storage permission on this Android version. Your file was not deleted."
    }
    val deletionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        vm.deletionResult(it.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(authorization) {
        authorization?.let { request ->
            try { deletionLauncher.launch(IntentSenderRequest.Builder(request.sender).build()) }
            catch (_: Exception) {
                vm.deletionResult(false)
                localMessage = "Android could not open the deletion request. Your file has not been deleted."
            }
        }
    }
    LaunchedEffect(initialSection) { sectionName = initialSection.name; groupKey = null; query = "" }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.onForeground()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    BackHandler(enabled = groupKey != null) { groupKey = null; groupLabel = null }

    Column(Modifier.fillMaxSize()) {
        val shownMessage = localMessage ?: message
        if (shownMessage != null) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = AppSpacing.base), verticalAlignment = Alignment.CenterVertically) {
                    Text(shownMessage, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium)
                    IconButton(onClick = { localMessage = null; vm.dismissMessage() }) {
                        Icon(Icons.Filled.Close, contentDescription = "Dismiss message")
                    }
                }
            }
        }
        when (val current = state) {
            LibraryUiState.Loading -> SkeletonList(count = 5)
            LibraryUiState.PermissionRequired -> LibraryWelcome(
                denied = denied,
                discover = { permissionLauncher.launch(MediaStoreRepository.musicPermission()) },
                openSettings = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}")))
                    } catch (_: Exception) { localMessage = "Open Android Settings, select Asali Player, then allow Music and audio access." }
                },
            )
            is LibraryUiState.Error -> ErrorView(current.message, onRetry = vm::browse)
            is LibraryUiState.Success -> {
                Row(Modifier.fillMaxWidth().padding(horizontal = AppSpacing.base), verticalAlignment = Alignment.CenterVertically) {
                    if (groupKey != null) IconButton(onClick = { groupKey = null; groupLabel = null }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to ${section.label}")
                    }
                    Column(Modifier.weight(1f)) {
                        if (groupLabel != null) Text(groupLabel.orEmpty(), style = MaterialTheme.typography.titleLarge,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${current.tracks.size} songs on this device", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = vm::browse, enabled = !refreshing) {
                        Icon(Icons.Filled.Refresh, contentDescription = if (refreshing) "Scanning music" else "Refresh library",
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
                var sortExpanded by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().padding(horizontal = AppSpacing.base), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                    if (searchMode) OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.weight(1f),
                        label = { Text("Search music") }, singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text))
                    if (!searchMode && section in listOf(LibrarySection.TRACKS, LibrarySection.ALBUMS, LibrarySection.FOLDERS)) {
                        Box {
                            IconButton(onClick = { sortExpanded = true }) { Icon(Icons.Filled.Sort, contentDescription = "Sort music") }
                            DropdownMenu(expanded = sortExpanded, onDismissRequest = { sortExpanded = false }) {
                                TrackSort.entries.forEach { sort ->
                                    DropdownMenuItem(text = { Text(sort.label) }, onClick = { sortName = sort.name; sortExpanded = false },
                                        leadingIcon = { if (sort.name == sortName) Icon(Icons.Filled.Check, contentDescription = null) })
                                }
                            }
                        }
                    }
                }
                val tracks = remember(current.tracks, section, sortName, query, groupKey) {
                    vm.selectTracks(current.tracks, section, TrackSort.valueOf(sortName), query, groupKey)
                }
                if (tracks.isEmpty()) {
                    Column(Modifier.weight(1f)) {
                        EmptyState(
                            title = if (query.isNotBlank()) "No matching music" else "No ${section.label.lowercase()} yet",
                            message = emptyHint(section, query.isNotBlank()), icon = sectionIcon(section),
                            actionLabel = if (section == LibrarySection.FAVORITES || section == LibrarySection.MOST_PLAYED) "Go to Tracks" else "Refresh library",
                            onAction = {
                                if (section == LibrarySection.FAVORITES || section == LibrarySection.MOST_PLAYED) sectionName = LibrarySection.TRACKS.name
                                else vm.browse()
                            }, modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = vm::restoreHidden, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                            Text("Restore hidden songs")
                        }
                    }
                } else if (groupKey == null && section == LibrarySection.ALBUMS) {
                    val albums = tracks.groupBy(::albumKey).toList().sortedBy { it.second.first().album.lowercase() }
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(AppSpacing.base),
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                        items(albums, key = { it.first }) { (key, albumTracks) ->
                            val first = albumTracks.first()
                            LibraryGroupRow(first.album, first.artist, albumTracks.size, first, Icons.Filled.Album) {
                                groupKey = key; groupLabel = first.album; query = ""
                            }
                        }
                    }
                } else if (section == LibrarySection.FOLDERS) {
                    val folders = remember(tracks, groupKey) { vm.folderChildren(tracks, groupKey) }
                    val directTracks = remember(tracks, groupKey) { vm.folderDirectTracks(tracks, groupKey) }
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(AppSpacing.base),
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                        if (groupKey != null) item {
                            TextButton(onClick = {
                                val parent = vm.parentFolder(groupKey)
                                groupKey = parent
                                groupLabel = parent?.substringAfter('|')?.ifBlank { parent.substringBefore('|') }
                            }) { Text("Parent folder") }
                        }
                        items(folders, key = { it.key }) { folder ->
                            LibraryGroupRow(folder.name, folder.path, folder.count, null, Icons.Filled.Folder) {
                                groupKey = folder.key; groupLabel = folder.name; query = ""
                            }
                        }
                        items(directTracks, key = { it.id }) { track ->
                            LibraryTrackRow(track, track.id in busy, { vm.favorite(track) }, { vm.hide(track) },
                                { confirmDelete = track }, { inspect = track }, {
                                    onTrackSelected?.invoke(track, directTracks) ?: run { inspect = track }
                                })
                        }
                    }
                } else {
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(AppSpacing.base),
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                        items(tracks, key = { it.id }) { track ->
                            LibraryTrackRow(track, track.id in busy, { vm.favorite(track) }, { vm.hide(track) },
                                { confirmDelete = track }, { inspect = track }, {
                                    onTrackSelected?.invoke(track, tracks) ?: run { inspect = track }
                                })
                        }
                    }
                }
            }
        }
    }
    inspect?.let { track ->
        AlertDialog(onDismissRequest = { inspect = null }, icon = { TrackArtwork(track) },
            title = { Text(track.title) }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                    Text(track.artist); Text(track.album)
                    Text("Duration: ${formatTrackDuration(track.durationMs)}")
                    Text("Size: ${Formatter.formatFileSize(context, track.sizeBytes)}")
                    Text("Folder: ${track.folder}")
                    Text("File: ${track.displayName}")
                    Text("Plays: ${track.playCount}")
                }
            }, confirmButton = { TextButton(onClick = { inspect = null }) { Text("Close") } })
    }
    confirmDelete?.let { track ->
        AlertDialog(onDismissRequest = { confirmDelete = null }, icon = { Icon(Icons.Filled.DeleteForever, contentDescription = null) },
            title = { Text(stringResource(R.string.appmuse_action_library_delete_file)) },
            text = { Text("Delete “${track.title}” (${track.displayName}) from your phone? This deletes the actual music file from device storage, not just Asali Player. Other apps will lose access to it. To keep the file, use Hide from library instead.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    if (Build.VERSION.SDK_INT <= 28 && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                        legacyDelete = track
                        legacyDeleteLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else vm.deleteFile(track)
                }, enabled = track.id !in busy) {
                    Text(stringResource(R.string.appmuse_action_library_delete_file), color = MaterialTheme.colorScheme.error)
                }
            }, dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Keep file") } })
    }
}

@Composable
private fun LibraryWelcome(denied: Boolean, discover: () -> Unit, openSettings: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AppSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.lg), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(AppSpacing.xxl * 2).background(
            Brush.linearGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.secondaryContainer)),
            MaterialTheme.shapes.extraLarge), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.LibraryMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(AppSpacing.xxl))
        }
        Text("Welcome to Asali Player", style = MaterialTheme.typography.headlineMedium)
        Text("A home for the music already on your phone.", style = MaterialTheme.typography.titleMedium)
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = AppSpacing.xs) {
            Column(Modifier.padding(AppSpacing.base), verticalArrangement = Arrangement.spacedBy(AppSpacing.base)) {
                WelcomeLine(Icons.Filled.MusicNote, "Plays MP3 and M4A music stored on your device.")
                WelcomeLine(Icons.Filled.Search, "Automatically discovers music, including songs in subfolders.")
                WelcomeLine(Icons.Filled.OfflineBolt, "Works offline. No account, streaming or sign-up.")
                WelcomeLine(Icons.Filled.Lock, "Your library, favorites and listening information stay on this device.")
            }
        }
        if (denied) Text("Music access was denied. You can try again, or allow Music and audio under Android Settings → Apps → Asali Player → Permissions.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = discover, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.appmuse_action_library_discover))
        }
        TextButton(onClick = openSettings) { Text("Open Android app settings") }
        Text("No demo tracks. Only your own music will appear.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WelcomeLine(icon: ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.md), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(AppSpacing.xxl).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun LibraryTrackRow(track: LibraryTrack, busy: Boolean, favorite: () -> Unit, hide: () -> Unit,
                            deleteFile: () -> Unit, details: () -> Unit, onClick: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(AppSpacing.md),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            TrackArtwork(track)
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${track.album} · ${formatTrackDuration(track.durationMs)}", style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconToggleButton(checked = track.favorite, onCheckedChange = { favorite() }, enabled = !busy) {
                Icon(if (track.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = stringResource(R.string.appmuse_action_library_favorite),
                    tint = if (track.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }, enabled = !busy) { Icon(Icons.Filled.MoreVert, contentDescription = "Song options for ${track.title}") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Song information") }, onClick = { menu = false; details() },
                        leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.appmuse_action_library_hide)) },
                        onClick = { menu = false; hide() }, leadingIcon = { Icon(Icons.Filled.VisibilityOff, contentDescription = null) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.appmuse_action_library_delete_file), color = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; deleteFile() }, leadingIcon = { Icon(Icons.Filled.DeleteForever, contentDescription = null) })
                }
            }
        }
    }
}

@Composable
private fun TrackArtwork(track: LibraryTrack) {
    Box(Modifier.size(AppSpacing.xxl).clip(MaterialTheme.shapes.medium)
        .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.secondaryContainer))),
        contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        if (track.artworkUri != null) AsyncImage(model = track.artworkUri, contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun LibraryGroupRow(title: String, subtitle: String, count: Int, artwork: LibraryTrack?, icon: ImageVector, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Row(Modifier.padding(AppSpacing.base), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            if (artwork != null) TrackArtwork(artwork) else Box(Modifier.size(AppSpacing.xxl)
                .background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("$count ${if (count == 1) "song" else "songs"}", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun sectionIcon(section: LibrarySection): ImageVector = when (section) {
    LibrarySection.RECENT -> Icons.Filled.Schedule
    LibrarySection.FAVORITES -> Icons.Filled.Favorite
    LibrarySection.MOST_PLAYED -> Icons.Filled.TrendingUp
    LibrarySection.TRACKS -> Icons.Filled.MusicNote
    LibrarySection.ALBUMS -> Icons.Filled.Album
    LibrarySection.FOLDERS -> Icons.Filled.Folder
}

private fun emptyHint(section: LibrarySection, searching: Boolean): String = if (searching) "Try another song title, artist, album or folder name." else when (section) {
    LibrarySection.RECENT -> "Add MP3 or M4A files to your phone. New music appears here automatically."
    LibrarySection.FAVORITES -> "Tap the heart beside any track to keep it here."
    LibrarySection.MOST_PLAYED -> "Your listening favorites appear here as you play music."
    LibrarySection.TRACKS -> "Copy MP3 or M4A files to your phone. Asali Player discovers them automatically."
    LibrarySection.ALBUMS -> "Albums appear when music is discovered, using each file’s album information."
    LibrarySection.FOLDERS -> "Your real music folders appear here after music is found on your device."
}
