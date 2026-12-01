package com.appmuse.app.model

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import java.util.Locale

@Entity(tableName = "playlists", indices = [Index(value = ["nameKey"], unique = true), Index("updatedAt")])
data class PlaylistRecord(
    @PrimaryKey val id: String,
    val name: String,
    val nameKey: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "playlist_entries",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(entity = PlaylistRecord::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = LibraryTrack::class, parentColumns = ["id"], childColumns = ["trackId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("playlistId"), Index("trackId"), Index(value = ["playlistId", "position"])],
)
data class PlaylistEntry(val playlistId: String, val trackId: String, val position: Int)

data class SavedPlaylist(
    @Embedded val record: PlaylistRecord,
    @Relation(parentColumn = "id", entityColumn = "playlistId") val entries: List<PlaylistEntry>,
)

data class PlaylistSong(val trackId: String, val track: LibraryTrack?) {
    val playable: Boolean get() = track?.let { it.available && !it.hidden } == true
}

data class PlaylistContent(val record: PlaylistRecord, val songs: List<PlaylistSong>) {
    val playableTracks: List<LibraryTrack> get() = songs.filter { it.playable }.mapNotNull { it.track }
}

data class PlaylistSnapshot(val playlists: List<PlaylistContent>, val tracks: List<LibraryTrack>)

fun normalizedPlaylistName(input: String): String {
    val name = input.trim()
    require(name.isNotEmpty()) { "Enter a playlist name." }
    require(name.length <= 80) { "Use 80 characters or fewer." }
    return name
}

fun playlistNameKey(input: String): String = normalizedPlaylistName(input).lowercase(Locale.ROOT)

fun resolvePlaylists(saved: List<SavedPlaylist>, tracks: List<LibraryTrack>): List<PlaylistContent> {
    val byId = tracks.associateBy { it.id }
    return saved.map { playlist ->
        PlaylistContent(playlist.record, playlist.entries.sortedBy { it.position }.map { PlaylistSong(it.trackId, byId[it.trackId]) })
    }
}

fun reorderedPlaylistIds(ids: List<String>, trackId: String, offset: Int): List<String> {
    val index = ids.indexOf(trackId)
    val target = index + offset
    require(index >= 0 && target in ids.indices) { "This song cannot be moved further." }
    return ids.toMutableList().apply { add(target, removeAt(index)) }
}
