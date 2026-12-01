package com.appmuse.app.ui

import com.appmuse.app.model.LibrarySection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicNavigationContractTest {
    @Test
    fun sevenDistinctViewsRemainReachableWithoutDuplicateLibraryTab() {
        assertEquals(
            listOf("Recently Added", "Favorites", "Most Played", "Tracks", "Albums", "Folders", "Playlists"),
            MusicTab.entries.map { it.label },
        )
        assertEquals(7, MusicTab.entries.map { it.route }.distinct().size)
        assertEquals(LibrarySection.entries.toSet(), MusicTab.entries.mapNotNull { it.section }.toSet())
    }

    @Test
    fun recentlyAddedRemainsTheDefaultLibraryDestination() {
        val initial = MusicTab.entries.first()
        assertEquals("library", initial.route)
        assertEquals(LibrarySection.RECENT, initial.section)
    }

    @Test
    fun playlistsHasItsOwnDestinationAndSettingsStaysSeparate() {
        assertEquals("playlists", MusicTab.Playlists.route)
        assertNull(MusicTab.Playlists.section)
        assertTrue(MusicTab.entries.none { it.route in setOf("settings", "appearance", "audio_settings") })
    }
}
