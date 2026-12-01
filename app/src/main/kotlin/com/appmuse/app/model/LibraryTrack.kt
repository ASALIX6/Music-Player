package com.appmuse.app.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Locale

/** Device URI, rather than a row number alone, keeps removable volumes distinct. */
@Entity(tableName = "library_tracks", indices = [Index("dateAddedSeconds"), Index("albumId"), Index("folder"), Index("available")])
data class LibraryTrack(
    @PrimaryKey val id: String,
    val mediaStoreId: Long,
    val volume: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val sizeBytes: Long,
    val folder: String,
    val displayName: String,
    val artworkUri: String?,
    val dateAddedSeconds: Long,
    val dateModifiedSeconds: Long,
    val favorite: Boolean = false,
    val hidden: Boolean = false,
    val playCount: Long = 0,
    val lastPlayedMs: Long? = null,
    val available: Boolean = true,
)

enum class LibrarySection(val label: String) {
    RECENT("Recently Added"), FAVORITES("Favorites"), MOST_PLAYED("Most Played"),
    TRACKS("Tracks"), ALBUMS("Albums"), FOLDERS("Folders"),
}

enum class TrackSort(val label: String) {
    TITLE("Title A–Z"), ARTIST("Artist A–Z"), RECENT("Recently added"), DURATION("Longest first"),
}

/** Pure library projection, shared by the UI and portable tests. */
fun libraryTracks(tracks: List<LibraryTrack>, section: LibrarySection, sort: TrackSort): List<LibraryTrack> {
    val visible = tracks.filter { it.available && !it.hidden }
    return when (section) {
        LibrarySection.RECENT -> visible.sortedByDescending { it.dateAddedSeconds }
        LibrarySection.FAVORITES -> visible.filter { it.favorite }.sortedBy { it.title.lowercase(Locale.ENGLISH) }
        LibrarySection.MOST_PLAYED -> visible.filter { it.playCount > 0 }
            .sortedWith(compareByDescending<LibraryTrack> { it.playCount }.thenBy { it.title.lowercase(Locale.ENGLISH) })
        else -> when (sort) {
            TrackSort.TITLE -> visible.sortedBy { it.title.lowercase(Locale.ENGLISH) }
            TrackSort.ARTIST -> visible.sortedWith(compareBy<LibraryTrack> { it.artist.lowercase(Locale.ENGLISH) }.thenBy { it.title.lowercase(Locale.ENGLISH) })
            TrackSort.RECENT -> visible.sortedByDescending { it.dateAddedSeconds }
            TrackSort.DURATION -> visible.sortedByDescending { it.durationMs }
        }
    }
}

fun albumKey(track: LibraryTrack): String = "${track.volume}:${track.albumId}:${track.album}"
fun folderKey(track: LibraryTrack): String = "${track.volume}|${track.folder.trim('/')}"
fun formatTrackDuration(durationMs: Long): String {
    val seconds = durationMs.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) String.format(Locale.ENGLISH, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.ENGLISH, "%d:%02d", seconds / 60, seconds % 60)
}
