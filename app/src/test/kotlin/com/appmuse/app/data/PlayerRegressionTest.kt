package com.appmuse.app.data

import com.appmuse.app.model.LibrarySection
import com.appmuse.app.model.LibraryTrack
import com.appmuse.app.model.TrackSort
import com.appmuse.app.model.folderKey
import com.appmuse.app.model.libraryFolderChildren
import com.appmuse.app.model.libraryFolderPath
import com.appmuse.app.model.libraryTracks
import com.appmuse.app.model.parentLibraryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerRegressionTest {
    @Test
    fun foldersListMusicDirectoriesRatherThanStorageRoots() {
        val music = track(1, "Music/Albums/Jazz")
        val downloads = track(2, "Download")
        val folders = libraryFolderChildren(listOf(music, downloads), null)

        assertEquals(2, folders.size)
        assertEquals(setOf("Jazz", "Download"), folders.map { it.name }.toSet())
        assertEquals("/storage/emulated/0/Music/Albums/Jazz", folders.single { it.name == "Jazz" }.path)
        assertEquals(folderKey(music), folders.single { it.name == "Jazz" }.key)
        assertTrue(libraryFolderChildren(listOf(music), folderKey(music)).isEmpty())
        assertNull(parentLibraryFolder(folderKey(music)))
    }

    @Test
    fun foldersKeepIdenticalNamesOnDifferentVolumesSeparate() {
        val internal = track(1, "Music/Jazz")
        val removable = track(2, "Music/Jazz", "1234-ABCD")
        val folders = libraryFolderChildren(listOf(internal, removable), null)

        assertEquals(2, folders.map { it.key }.distinct().size)
        assertEquals(setOf("/storage/emulated/0/Music/Jazz", "/storage/1234-ABCD/Music/Jazz"),
            folders.map { it.path }.toSet())
    }

    @Test
    fun foldersCountOnlyVisibleAvailableSongs() {
        val visible = track(1, "Music")
        val hidden = track(2, "Music").copy(hidden = true)
        val missing = track(3, "Download").copy(available = false)
        val folders = libraryFolderChildren(listOf(visible, hidden, missing), null)

        assertEquals(1, folders.size)
        assertEquals(1, folders.single().count)
    }

    @Test
    fun folderPathsPreserveLegacyAbsoluteAndRemovableLocations() {
        assertEquals("/storage/emulated/0/Music", libraryFolderPath("external", "emulated/0/Music"))
        assertEquals("/storage/1234-ABCD/Music", libraryFolderPath("external", "/storage/1234-ABCD/Music/"))
        assertEquals("/storage/emulated/0/Music", libraryFolderPath("external_primary", "Music/"))
        assertEquals("/storage/1234-ABCD/Music", libraryFolderPath("1234-ABCD", "Music"))
    }

    @Test
    fun recentlyAddedAndMostPlayedKeepTheirIndependentOrdering() {
        val older = track(1, "Music").copy(dateAddedSeconds = 10, playCount = 8)
        val newer = track(2, "Music").copy(dateAddedSeconds = 20, playCount = 1)
        val hidden = track(3, "Music").copy(hidden = true, dateAddedSeconds = 30, playCount = 99)
        val songs = listOf(older, newer, hidden)

        assertEquals(listOf(newer.id, older.id), libraryTracks(songs, LibrarySection.RECENT, TrackSort.TITLE).map { it.id })
        assertEquals(listOf(older.id, newer.id), libraryTracks(songs, LibrarySection.MOST_PLAYED, TrackSort.TITLE).map { it.id })
    }

    @Test
    fun navigationPassesOnePlaybackViewModelToPlaylistsAndPlayer() {
        val nav = source("ui/AppNav.kt")
        assertEquals(1, Regex("val playback: PlaybackViewModel = viewModel\\(\\)").findAll(nav).count())
        assertTrue(nav.contains("PlaylistsScreen(vm = playlists, playback = playback)"))
        assertTrue(nav.contains("PlaybackScreen(vm = playback"))
        assertTrue(nav.contains("PlaybackMiniPlayer(playback"))
        assertTrue(nav.contains("composable(\"search\")"))
        assertFalse(nav.contains("NavigationBar("))
    }

    @Test
    fun serviceCallbacksDoNotMutateShuffleAndControllerDisposesItsListener() {
        val service = source("data/PlaybackService.kt")
        val eventsCallback = service.substringAfter("override fun onEvents").substringBefore("override fun onPlayerError")
        assertFalse(eventsCallback.contains("setShuffleOrder"))
        assertFalse(eventsCallback.contains("setMediaItems"))
        val close = source("data/PlaybackRepository.kt").substringAfter("fun close()")
        assertTrue(close.contains("removeListener(listener)"))
        assertTrue(close.contains("releaseFuture"))
        assertTrue(close.contains("scope.cancel()"))
    }

    @Test
    fun effectsRunOffMainAndHardwareKeysTargetMusicVolume() {
        assertTrue(source("data/NativeAudioEffects.kt").contains("Dispatchers.IO.limitedParallelism(1)"))
        assertTrue(source("MainActivity.kt").contains("volumeControlStream = android.media.AudioManager.STREAM_MUSIC"))
        assertTrue(source("ui/theme/Theme.kt").contains("PlayerPalette.scheme(settings.accentHex)"))
        assertFalse(source("ui/screens/PlaybackScreen.kt").contains("onClick = vm::restore,"))
    }

    private fun source(path: String): String = File("src/main/kotlin/com/appmuse/app/$path").readText()

    private fun track(number: Long, folder: String, volume: String = "external_primary") = LibraryTrack(
        id = "content://media/$volume/audio/media/$number", mediaStoreId = number, volume = volume,
        title = "Track $number", artist = "Artist", album = "Album", albumId = 1,
        durationMs = 180000, sizeBytes = 1024, folder = folder, displayName = "track-$number.mp3",
        artworkUri = null, dateAddedSeconds = number, dateModifiedSeconds = number,
    )
}
