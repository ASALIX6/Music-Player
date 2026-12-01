// APPBUILDER-NATIVE-CAPABILITY:playback.control
// APPBUILDER-NATIVE-CAPABILITY:playback.queue
// APPBUILDER-NATIVE-CAPABILITY:playback.restore
// APPBUILDER-NATIVE-CAPABILITY:playback.effects
// APPBUILDER-NATIVE-CAPABILITY:playback.appearance
// APPBUILDER-NATIVE-CAPABILITY:playback.settings
package com.appmuse.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.appmuse.app.BuildConfig
import com.appmuse.app.R
import com.appmuse.app.data.*
import com.appmuse.app.model.LibraryTrack
import com.appmuse.app.model.formatTrackDuration
import com.appmuse.app.ui.PlaybackPage
import com.appmuse.app.ui.PlaybackViewModel
import com.appmuse.app.ui.components.EmptyState
import com.appmuse.app.ui.components.ErrorView
import com.appmuse.app.ui.components.SkeletonList
import com.appmuse.app.ui.theme.AppSpacing
import com.appmuse.app.ui.theme.PlayerPalette

/** All surfaces use the same controller; navigating here never creates a second player. */
@Composable
fun PlaybackScreen(
    vm: PlaybackViewModel = viewModel(),
    page: PlaybackPage = PlaybackPage.NOW_PLAYING,
    onNavigate: (PlaybackPage) -> Unit,
    onBack: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val preferences by vm.settingsState.collectAsStateWithLifecycle()
    val effects by vm.audioEffects.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val info by vm.deviceInfo.collectAsStateWithLifecycle()
    val openQueue = { vm.queue(); onNavigate(PlaybackPage.QUEUE) }
    val openEffects = { vm.effects(); onNavigate(PlaybackPage.AUDIO_SETTINGS) }
    val openAppearance = { vm.appearance(); onNavigate(PlaybackPage.APPEARANCE) }
    BackHandler(page != PlaybackPage.NOW_PLAYING, onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        if (message != null) PlaybackMessage(message.orEmpty(), vm::dismissMessage)
        when (page) {
            PlaybackPage.SETTINGS -> PlayerSettings(info, preferences, state, busy, vm,
                openQueue, openEffects, openAppearance)
            PlaybackPage.APPEARANCE -> PlayerAppearance(preferences, busy, vm::updateSettings)
            PlaybackPage.AUDIO_SETTINGS -> PlayerAudioSettings(preferences, effects, busy, vm::updateSettings)
            PlaybackPage.NOW_PLAYING, PlaybackPage.QUEUE -> when (val current = state) {
                PlaybackUiState.Loading -> SkeletonList(count = 4)
                is PlaybackUiState.Error -> ErrorView(current.message, onRetry = vm::retry)
                is PlaybackUiState.Ready -> if (page == PlaybackPage.QUEUE) {
                    PlayerQueue(current.playback, library, busy, vm)
                } else {
                    PlayerNowPlaying(current.playback, library, busy, vm, openQueue)
                }
            }
        }
    }
}

@Composable
private fun PlayerNowPlaying(state: PlaybackSnapshot, library: List<LibraryTrack>, busy: Boolean,
    vm: PlaybackViewModel, openQueue: () -> Unit) {
    val track = state.current
    if (track == null) {
        EmptyState(title = "Choose your next song", icon = Icons.Filled.Headphones,
            message = "Select music from your library to start listening.",
            actionLabel = "Open queue", onAction = openQueue)
        return
    }
    val favorite = remember(library, track.id) { library.firstOrNull { it.id == track.id }?.favorite == true }
    BoxWithConstraints(Modifier.fillMaxSize().padding(AppSpacing.base)) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.lg),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).fillMaxHeight()) { PlayerArtwork(track) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                    PlayerTransport(state, favorite, vm, openQueue)
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                Box(Modifier.weight(1f).fillMaxWidth()) { PlayerArtwork(track) }
                PlayerTransport(state, favorite, vm, openQueue)
            }
        }
    }
}

@Composable
private fun PlayerArtwork(track: QueueTrack) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val edge = minOf(maxWidth, maxHeight)
        Box(Modifier.size(edge).clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.radialGradient(listOf(colors.primaryContainer, colors.secondaryContainer, colors.background))),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.MusicNote, contentDescription = null,
                modifier = Modifier.size(AppSpacing.xxl * 2), tint = colors.primary)
            if (track.artwork != null) AsyncImage(model = track.artwork,
                contentDescription = "Album artwork for ${track.album}",
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun PlayerTransport(state: PlaybackSnapshot, favorite: Boolean, vm: PlaybackViewModel, openQueue: () -> Unit) {
    val track = state.current ?: return
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${track.artist} · ${track.album}", style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconToggleButton(checked = favorite, onCheckedChange = { vm.favorite() }) {
            Icon(if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = if (favorite) "Remove favorite" else "Add favorite", tint = colors.primary)
        }
    }
    var dragged by remember(track.id) { mutableStateOf<Float?>(null) }
    Slider(value = (dragged ?: state.position.toFloat()).coerceIn(0f, state.duration.coerceAtLeast(1).toFloat()),
        onValueChange = { dragged = it }, onValueChangeFinished = {
            dragged?.let { vm.control("seek", it.toLong()) }; dragged = null
        }, valueRange = 0f..state.duration.coerceAtLeast(1).toFloat(), enabled = state.duration > 0)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatTrackDuration(dragged?.toLong() ?: state.position), style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant)
        Text(if (state.buffering) "Opening audio…" else formatTrackDuration(state.duration),
            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = openQueue) {
            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Open queue", tint = colors.primary)
        }
        IconButton(onClick = { vm.control("previous") }) {
            Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous song", modifier = Modifier.size(AppSpacing.xl))
        }
        FilledIconButton(onClick = { vm.control("play_pause") }, shape = CircleShape,
            modifier = Modifier.size(AppSpacing.xxl + AppSpacing.base)) {
            Icon(if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (state.playing) "Pause" else "Play", modifier = Modifier.size(AppSpacing.xl))
        }
        IconButton(onClick = { vm.control("next") }) {
            Icon(Icons.Filled.SkipNext, contentDescription = "Next song", modifier = Modifier.size(AppSpacing.xl))
        }
        IconButton(onClick = { vm.control("repeat") }) {
            Icon(if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                contentDescription = "${repeatLabel(state.repeat)}. Change repeat mode",
                tint = if (state.repeat != Player.REPEAT_MODE_OFF) colors.primary else colors.onSurfaceVariant)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        IconToggleButton(checked = state.shuffle, onCheckedChange = { vm.control("shuffle") }) {
            Icon(Icons.Filled.Shuffle, contentDescription = if (state.shuffle) "Turn shuffle off" else "Turn shuffle on",
                tint = if (state.shuffle) colors.primary else colors.onSurfaceVariant)
        }
        Text(if (state.shuffle) "Shuffle on" else "Shuffle off", style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant)
    }
}

@Composable
private fun PlayerQueue(state: PlaybackSnapshot, library: List<LibraryTrack>, busy: Boolean, vm: PlaybackViewModel) {
    var add by rememberSaveable { mutableStateOf(false) }
    var clear by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = AppSpacing.base), verticalAlignment = Alignment.CenterVertically) {
            Text("${state.queue.size} queued songs", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { add = true }, enabled = !busy) { Text("Add songs") }
            TextButton(onClick = { clear = true }, enabled = !busy && state.queue.isNotEmpty()) { Text("Clear") }
        }
        if (state.queue.isEmpty()) EmptyState(title = "A little room for music", icon = Icons.AutoMirrored.Filled.QueueMusic,
            message = "Add songs from your device. Changing the queue never deletes music files.",
            actionLabel = "Add songs", onAction = { add = true })
        else LazyColumn(contentPadding = PaddingValues(AppSpacing.base), verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            itemsIndexed(state.queue, key = { index, _ -> index }) { index, track ->
                ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(AppSpacing.md)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PlayerIcon(if (index == state.index) Icons.Filled.GraphicEq else Icons.Filled.MusicNote)
                            Column(Modifier.weight(1f).padding(horizontal = AppSpacing.md)) {
                                Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (index == state.index) Text("Current song", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { vm.queue("play", index) }, enabled = !busy) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Play ${track.title}")
                            }
                        }
                        Row(Modifier.align(Alignment.End)) {
                            IconButton(onClick = { vm.queue("move", index, index - 1) }, enabled = !busy && index > 0) {
                                Icon(Icons.Filled.ArrowUpward, contentDescription = "Move ${track.title} earlier")
                            }
                            IconButton(onClick = { vm.queue("move", index, index + 1) }, enabled = !busy && index < state.queue.lastIndex) {
                                Icon(Icons.Filled.ArrowDownward, contentDescription = "Move ${track.title} later")
                            }
                            IconButton(onClick = { vm.queue("remove", index) }, enabled = !busy) {
                                Icon(Icons.Filled.RemoveCircleOutline, contentDescription = "Remove ${track.title} from queue")
                            }
                        }
                    }
                }
            }
        }
    }
    if (add) AlertDialog(onDismissRequest = { add = false }, title = { Text("Add music to queue") }, text = {
        var search by rememberSaveable { mutableStateOf("") }
        Column {
            OutlinedTextField(value = search, onValueChange = { search = it }, label = { Text("Search songs") }, singleLine = true)
            val matches = library.filter { search.isBlank() || it.title.contains(search, true) || it.artist.contains(search, true) }
            if (matches.isEmpty()) Text("No matching music. Allow music access and scan your library first.", Modifier.padding(vertical = AppSpacing.base))
            else LazyColumn(Modifier.weight(1f, fill = false)) {
                itemsIndexed(matches, key = { _, track -> track.id }) { _, track ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f).padding(vertical = AppSpacing.sm)) {
                            Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                            Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { vm.queue("add", track = track); add = false }, enabled = !busy) {
                            Icon(Icons.Filled.Add, contentDescription = "Add ${track.title} to queue")
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { add = false }) { Text("Done") } })
    if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("Clear the queue?") },
        text = { Text("Playback will end. Music files and playlists will stay on your phone.") },
        confirmButton = { TextButton(onClick = { vm.queue("clear"); clear = false }, enabled = !busy) { Text("Clear queue") } },
        dismissButton = { TextButton(onClick = { clear = false }) { Text("Cancel") } })
}

@Composable
private fun PlayerSettings(info: DeviceMusicInfo, preferences: PlayerPreferences, state: PlaybackUiState,
    busy: Boolean, vm: PlaybackViewModel, openQueue: () -> Unit, openEffects: () -> Unit,
    openAppearance: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AppSpacing.base),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.base)) {
        SettingsEntry(stringResource(R.string.appmuse_action_playback_appearance), "Colors that feel like your music", Icons.Filled.Palette, openAppearance)
        SettingsEntry(stringResource(R.string.appmuse_action_playback_effects), "Equalizer, bass and device-supported effects", Icons.Filled.Equalizer, openEffects)
        SettingsBlock("Library", Icons.Filled.LibraryMusic) {
            Text("Music access: ${if (info.permission) "Allowed" else "Not allowed"}")
            Text("${info.songs} visible songs · ${info.hidden} hidden")
            Text("The library refreshes when opened and when Android reports music changes.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = vm::refreshLibrary, enabled = !busy && info.permission) { Text(if (busy) "Refreshing…" else "Refresh library") }
            TextButton(onClick = vm::restoreHidden, enabled = !busy && info.hidden > 0) { Text("Restore hidden songs") }
            TextButton(onClick = {
                try { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
                catch (_: android.content.ActivityNotFoundException) { vm.refreshLibrary() }
            }) { Text("Android music permissions") }
        }
        SettingsBlock("Playback", Icons.Filled.Headphones) {
            EffectSwitch("Restore on app open", "Restores the queue, position and playing or paused intent.", preferences.restoreSession, !busy) {
                vm.updateSettings { old -> old.copy(restoreSession = it) }
            }
            Text("Android may require a tap to resume after a force stop or system restriction.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            val player = (state as? PlaybackUiState.Ready)?.playback
            TextButton(onClick = { vm.control("shuffle") }, enabled = player != null && !busy) {
                Text("Shuffle: ${if (player?.shuffle == true) "On" else "Off"}")
            }
            TextButton(onClick = { vm.control("repeat") }, enabled = player != null && !busy) { Text(repeatLabel(player?.repeat ?: 0)) }
            TextButton(onClick = openQueue) { Text(stringResource(R.string.appmuse_action_playback_queue)) }
        }
        SettingsBlock("Storage", Icons.Filled.Storage) {
            Text("Music files: ${info.musicBytes.ifBlank { "Reading…" }}")
            Text("Device free space: ${info.freeBytes.ifBlank { "Reading…" }}")
            Text("Device capacity: ${info.totalBytes.ifBlank { "Reading…" }}")
            Text("Hide from library keeps the original file. Delete from phone permanently removes the file after confirmation in Library.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsBlock("About", Icons.Filled.Info) {
            Text("Asali Player", style = MaterialTheme.typography.titleMedium)
            Text("Version ${BuildConfig.VERSION_NAME}")
            Text("Local music. No streaming, analytics or account. Your library and settings stay on this device.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlayerAppearance(preferences: PlayerPreferences, busy: Boolean, update: ((PlayerPreferences) -> PlayerPreferences) -> Unit) {
    var hex by rememberSaveable(preferences.accentHex) { mutableStateOf(preferences.accentHex) }
    var red by rememberSaveable(preferences.accentHex) { mutableFloatStateOf(PlayerPalette.channel(preferences.accentHex, 16).toFloat()) }
    var green by rememberSaveable(preferences.accentHex) { mutableFloatStateOf(PlayerPalette.channel(preferences.accentHex, 8).toFloat()) }
    var blue by rememberSaveable(preferences.accentHex) { mutableFloatStateOf(PlayerPalette.channel(preferences.accentHex, 0).toFloat()) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AppSpacing.base),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.base)) {
        SettingsBlock("Make it yours", Icons.Filled.Palette) {
            Text("A dark home for your music", style = MaterialTheme.typography.headlineSmall)
            Text("Your accent updates navigation, controls, sliders and cards throughout the app.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            PlayerPalette.presets.forEach { (name, value) ->
                FilterChip(selected = preferences.accentHex.equals(value, true), enabled = !busy,
                    onClick = { update { it.copy(accentHex = value) } }, label = { Text(name) }, leadingIcon = {
                        Box(Modifier.size(AppSpacing.lg).background(PlayerPalette.accent(value), CircleShape))
                    })
            }
        }
        SettingsBlock("Custom accent", Icons.Filled.ColorLens) {
            Surface(color = PlayerPalette.accent(hex), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                Text("Accent preview", Modifier.padding(AppSpacing.lg), color = PlayerPalette.onAccent(hex), style = MaterialTheme.typography.titleLarge)
            }
            listOf("Red" to red, "Green" to green, "Blue" to blue).forEachIndexed { index, (label, value) ->
                Text("$label ${value.toInt()}", style = MaterialTheme.typography.labelLarge)
                Slider(value = value, valueRange = 0f..255f, enabled = !busy, onValueChange = {
                    when (index) { 0 -> red = it; 1 -> green = it; else -> blue = it }
                    hex = PlayerPalette.hex(red.toInt(), green.toInt(), blue.toInt())
                })
            }
            OutlinedTextField(value = hex, onValueChange = { next ->
                hex = next.removePrefix("#").take(6)
                if (PlayerPalette.valid(hex)) {
                    red = PlayerPalette.channel(hex, 16).toFloat(); green = PlayerPalette.channel(hex, 8).toFloat(); blue = PlayerPalette.channel(hex, 0).toFloat()
                }
            }, label = { Text("Hex color (6 digits)") }, singleLine = true,
                isError = !PlayerPalette.valid(hex), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                supportingText = { if (!PlayerPalette.valid(hex)) Text("Use six hexadecimal digits, such as FF5478.") })
            Button(onClick = { update { it.copy(accentHex = hex.uppercase(java.util.Locale.ENGLISH)) } },
                enabled = !busy && PlayerPalette.valid(hex)) { Text("Apply custom color") }
            Text("Readable foreground colors are chosen automatically, including for very dark accents.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlayerAudioSettings(preferences: PlayerPreferences, effects: AudioEffectsState, busy: Boolean,
    update: ((PlayerPreferences) -> PlayerPreferences) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AppSpacing.base),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.base)) {
        Text("Effects process the actual playback audio. Start a song to check your device’s available effects.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        effects.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        SettingsBlock("Equalizer", Icons.Filled.Equalizer) {
            EffectSwitch("Equalizer", if (effects.equalizerAvailable) "Applied to the current audio session" else "Unavailable on this device or no audio session yet",
                preferences.equalizer, effects.equalizerAvailable && !busy) { checked -> update { it.copy(equalizer = checked) } }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                NativeAudioEffects.presets.forEach { preset ->
                    FilterChip(selected = preferences.preset == preset, enabled = effects.equalizerAvailable && !busy,
                        onClick = { update { it.copy(preset = preset, equalizer = true) } }, label = { Text(preset) })
                }
            }
            effects.frequencies.forEachIndexed { index, frequency ->
                val gain = if (preferences.preset == "Custom") preferences.bandLevels.getOrElse(index) { 0 }
                    else NativeAudioEffects.presetGain(preferences.preset, frequency)
                Text("$frequency Hz · ${gain / 100.0} dB", style = MaterialTheme.typography.labelLarge)
                SavedEffectSlider(gain.toFloat(), effects.minimum.toFloat()..effects.maximum.toFloat(),
                    enabled = effects.equalizerAvailable && preferences.equalizer && !busy) { level ->
                    update { old ->
                        val levels = effects.frequencies.mapIndexed { i, hz ->
                            if (old.preset == "Custom") old.bandLevels.getOrElse(i) { 0 } else NativeAudioEffects.presetGain(old.preset, hz)
                        }.toMutableList()
                        levels[index] = level.toInt()
                        old.copy(preset = "Custom", bandLevels = levels)
                    }
                }
            }
        }
        SettingsBlock("Sound enhancements", Icons.Filled.SurroundSound) {
            EffectSwitch("Bass Boost", if (effects.bassAvailable) "Low-frequency enhancement" else "Unavailable for this audio session",
                preferences.bassEnabled, effects.bassAvailable && !busy) { checked -> update { it.copy(bassEnabled = checked) } }
            SavedEffectSlider(preferences.bassStrength.toFloat(), 0f..1000f, preferences.bassEnabled && effects.bassAvailable && !busy) {
                value -> update { it.copy(bassStrength = value.toInt()) }
            }
            EffectSwitch("Virtualizer", if (effects.virtualizerAvailable) "Device-supported spatial enhancement" else "Unavailable for this audio session",
                preferences.virtualizerEnabled, effects.virtualizerAvailable && !busy) { checked -> update { it.copy(virtualizerEnabled = checked) } }
            SavedEffectSlider(preferences.virtualizerStrength.toFloat(), 0f..1000f, preferences.virtualizerEnabled && effects.virtualizerAvailable && !busy) {
                value -> update { it.copy(virtualizerStrength = value.toInt()) }
            }
            EffectSwitch("Loudness enhancer", if (effects.loudnessAvailable) "Use moderate gain to protect your hearing" else "Unavailable for this audio session",
                preferences.loudnessEnabled, effects.loudnessAvailable && !busy) { checked -> update { it.copy(loudnessEnabled = checked) } }
            SavedEffectSlider(preferences.loudnessGain.toFloat(), 0f..1000f, preferences.loudnessEnabled && effects.loudnessAvailable && !busy) {
                value -> update { it.copy(loudnessGain = value.toInt()) }
            }
            OutlinedButton(enabled = !busy, onClick = {
                update { it.copy(equalizer = false, preset = "Normal", bandLevels = emptyList(), bassEnabled = false,
                    bassStrength = 0, virtualizerEnabled = false, virtualizerStrength = 0, loudnessEnabled = false, loudnessGain = 0) }
            }) { Text("Reset all audio effects") }
        }
    }
}

@Composable
private fun SavedEffectSlider(value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean, save: (Float) -> Unit) {
    var dragged by remember(value) { mutableStateOf<Float?>(null) }
    Slider(value = (dragged ?: value).coerceIn(range), onValueChange = { dragged = it },
        onValueChangeFinished = { dragged?.let(save); dragged = null }, enabled = enabled,
        valueRange = if (range.start < range.endInclusive) range else 0f..1f)
}

@Composable
private fun EffectSwitch(title: String, hint: String, checked: Boolean, enabled: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChecked, enabled = enabled)
    }
}

@Composable
private fun SettingsBlock(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(AppSpacing.base), verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                PlayerIcon(icon)
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

@Composable
private fun SettingsEntry(title: String, hint: String, icon: ImageVector, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Row(Modifier.padding(AppSpacing.base), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            PlayerIcon(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun PlayerIcon(icon: ImageVector) {
    Box(Modifier.size(AppSpacing.xxl).background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.medium),
        contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun PlaybackMessage(message: String, dismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer) {
        Row(Modifier.fillMaxWidth().padding(start = AppSpacing.base), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
            IconButton(onClick = dismiss) { Icon(Icons.Filled.Close, contentDescription = "Dismiss playback message") }
        }
    }
}

@Composable
fun PlaybackMiniPlayer(vm: PlaybackViewModel, open: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val playback = (state as? PlaybackUiState.Ready)?.playback
    val track = playback?.current
    if (track == null || playback == null) return
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large,
        tonalElevation = AppSpacing.xs,
        modifier = Modifier.padding(horizontal = AppSpacing.base, vertical = AppSpacing.sm)) {
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = AppSpacing.xxl + AppSpacing.base),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = open)
                    .padding(AppSpacing.md), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                    Box(Modifier.size(AppSpacing.xxl).clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        if (track.artwork != null) AsyncImage(model = track.artwork, contentDescription = null,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Column(Modifier.weight(1f)) {
                        Text(track.title, style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(
                    modifier = Modifier.padding(end = AppSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { vm.control("previous") }, modifier = Modifier.size(AppSpacing.xxl)) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Restart or previous song")
                    }
                    FilledIconButton(onClick = { vm.control("play_pause") }, shape = CircleShape,
                        modifier = Modifier.size(AppSpacing.xxl)) {
                        Icon(if (playback.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playback.playing) "Pause" else "Play")
                    }
                    IconButton(onClick = { vm.control("next") }, modifier = Modifier.size(AppSpacing.xxl)) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Next song")
                    }
                }
            }
            LinearProgressIndicator(progress = { if (playback.duration > 0)
                (playback.position.toFloat() / playback.duration).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun repeatLabel(mode: Int): String = when (mode) {
    Player.REPEAT_MODE_ONE -> "Repeat one"
    Player.REPEAT_MODE_ALL -> "Repeat all"
    else -> "Repeat off"
}
