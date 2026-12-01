package com.appmuse.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.*
import com.appmuse.app.model.LibrarySection
import com.appmuse.app.model.User
import com.appmuse.app.ui.screens.*
import com.appmuse.app.ui.theme.AppSpacing

internal enum class MusicTab(val route: String, val label: String, val section: LibrarySection? = null) {
    Recent("library", "Recently Added", LibrarySection.RECENT),
    Favorites("favorites", "Favorites", LibrarySection.FAVORITES),
    MostPlayed("most_played", "Most Played", LibrarySection.MOST_PLAYED),
    Tracks("tracks", "Tracks", LibrarySection.TRACKS),
    Albums("albums", "Albums", LibrarySection.ALBUMS),
    Folders("folders", "Folders", LibrarySection.FOLDERS),
    Playlists("playlists", "Playlists"),
}

/** One controller and one navigation host for the whole on-device player. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNav(user: User, onLogout: () -> Unit) {
    val nav = rememberNavController()
    val playback: PlaybackViewModel = viewModel()
    val library: LibraryViewModel = viewModel()
    val playlists: PlaylistsViewModel = viewModel()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "library"
    val isLibrary = MusicTab.entries.any { it.route == route }
    val navigate: (String) -> Unit = { target -> nav.navigate(target) { launchSingleTop = true } }
    val navigatePlayback: (PlaybackPage) -> Unit = { page ->
        navigate(when (page) {
            PlaybackPage.NOW_PLAYING -> "now_playing"
            PlaybackPage.QUEUE -> "queue"
            PlaybackPage.SETTINGS -> "settings"
            PlaybackPage.AUDIO_SETTINGS -> "audio_settings"
            PlaybackPage.APPEARANCE -> "appearance"
        })
    }
    val colors = MaterialTheme.colorScheme
    Scaffold(
        containerColor = colors.background,
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(if (isLibrary) "Asali Player" else when (route) {
                        "now_playing", "playback" -> "Now Playing"
                        "search" -> "Search"
                        "queue" -> "Queue"
                        "appearance" -> "Appearance"
                        "audio_settings" -> "Audio effects"
                        else -> "Settings"
                    }, style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        if (!isLibrary) IconButton(onClick = { nav.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        if (route != "search") IconButton(onClick = { navigate("search") }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search music", tint = colors.primary)
                        }
                        if (route != "settings") IconButton(onClick = {
                            playback.settings(); navigate("settings")
                        }) { Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = colors.primary) }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.background, scrolledContainerColor = colors.background,
                        titleContentColor = colors.onBackground, navigationIconContentColor = colors.onBackground),
                )
                if (isLibrary) Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = AppSpacing.base, vertical = AppSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                ) {
                    MusicTab.entries.forEach { tab ->
                        val selected = route == tab.route
                        Surface(shape = CircleShape, color = if (selected) colors.primaryContainer else colors.surfaceContainerLow) {
                            TextButton(onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo("library") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }, shape = CircleShape, contentPadding = PaddingValues(horizontal = AppSpacing.base)) {
                                Text(tab.label, color = if (selected) colors.primary else colors.onSurfaceVariant,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (route != "now_playing" && route != "playback") {
                Column(Modifier.navigationBarsPadding()) {
                    PlaybackMiniPlayer(playback, open = { navigate("now_playing") })
                }
            }
        },
    ) { padding ->
        NavHost(navController = nav, startDestination = "library", modifier = Modifier.padding(padding)) {
            MusicTab.entries.forEach { tab ->
                composable(tab.route) {
                    if (tab == MusicTab.Playlists) PlaylistsScreen(vm = playlists, playback = playback)
                    else LibraryScreen(vm = library, initialSection = tab.section ?: LibrarySection.RECENT,
                        onTrackSelected = { track, tracks -> playback.play(track, tracks) })
                }
            }
            composable("search") {
                LibraryScreen(vm = library, initialSection = LibrarySection.TRACKS, searchMode = true,
                    onTrackSelected = { track, tracks -> playback.play(track, tracks) })
            }
            listOf("now_playing" to PlaybackPage.NOW_PLAYING, "playback" to PlaybackPage.NOW_PLAYING,
                "queue" to PlaybackPage.QUEUE, "settings" to PlaybackPage.SETTINGS,
                "audio_settings" to PlaybackPage.AUDIO_SETTINGS, "appearance" to PlaybackPage.APPEARANCE).forEach { (path, page) ->
                composable(path) {
                    PlaybackScreen(vm = playback, page = page, onNavigate = navigatePlayback,
                        onBack = { nav.popBackStack() })
                }
            }
            composable("profile") { ProfileScreen(user, onLogout) }
        }
    }
}
