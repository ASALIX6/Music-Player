package com.appmuse.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.appmuse.app.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID

@Dao
abstract class PlaylistDao {
    @Transaction
    @Query("SELECT * FROM playlists ORDER BY updatedAt DESC, name ASC")
    abstract fun observe(): Flow<List<SavedPlaylist>>

    @Query("SELECT * FROM playlists WHERE id = :id LIMIT 1")
    abstract suspend fun find(id: String): PlaylistRecord?

    @Query("SELECT * FROM playlists WHERE nameKey = :key LIMIT 1")
    abstract suspend fun findName(key: String): PlaylistRecord?

    @Query("SELECT * FROM playlist_entries WHERE playlistId = :id ORDER BY position ASC")
    abstract suspend fun entries(id: String): List<PlaylistEntry>

    @Insert
    abstract suspend fun insert(record: PlaylistRecord)

    @Insert
    abstract suspend fun insertEntries(entries: List<PlaylistEntry>)

    @Query("DELETE FROM playlist_entries WHERE playlistId = :id")
    abstract suspend fun clearEntries(id: String)

    @Query("UPDATE playlists SET name = :name, nameKey = :key, updatedAt = :now WHERE id = :id")
    abstract suspend fun rename(id: String, name: String, key: String, now: Long)

    @Query("DELETE FROM playlists WHERE id = :id")
    abstract suspend fun delete(id: String)

    @Transaction
    open suspend fun save(id: String?, input: String, trackIds: List<String>): String {
        val name = normalizedPlaylistName(input)
        val key = playlistNameKey(name)
        require(findName(key)?.id.let { it == null || it == id }) { "A playlist with this name already exists." }
        val now = System.currentTimeMillis()
        val target = id ?: UUID.randomUUID().toString()
        if (id == null) insert(PlaylistRecord(target, name, key, now, now))
        else {
            require(find(id) != null) { "This playlist no longer exists." }
            rename(id, name, key, now)
            clearEntries(id)
        }
        val unique = trackIds.distinct()
        if (unique.isNotEmpty()) insertEntries(unique.mapIndexed { position, trackId -> PlaylistEntry(target, trackId, position) })
        return target
    }

    @Transaction
    open suspend fun move(id: String, trackId: String, offset: Int) {
        val record = requireNotNull(find(id)) { "This playlist no longer exists." }
        save(id, record.name, reorderedPlaylistIds(entries(id).map { it.trackId }, trackId, offset))
    }

    @Transaction
    open suspend fun removeSong(id: String, trackId: String) {
        val record = requireNotNull(find(id)) { "This playlist no longer exists." }
        save(id, record.name, entries(id).map { it.trackId }.filterNot { it == trackId })
    }
}

/** Playlists reference the existing local library; music files are never mutated. */
class PlaylistRepository(context: Context) {
    private val database = LibraryDatabase.get(context)
    private val dao = database.playlists()
    val snapshots: Flow<PlaylistSnapshot> = combine(dao.observe(), database.tracks().observeAll()) { playlists, tracks ->
        PlaylistSnapshot(resolvePlaylists(playlists, tracks), tracks.filter { it.available && !it.hidden })
    }

    suspend fun save(id: String?, name: String, trackIds: List<String>): String {
        val known = database.tracks().all().map { it.id }.toSet()
        require(trackIds.all { it in known }) { "Some songs are no longer in the library. Reopen this playlist and try again." }
        return dao.save(id, name, trackIds)
    }
    suspend fun delete(id: String) = dao.delete(id)
    suspend fun remove(id: String, trackId: String) = dao.removeSong(id, trackId)
    suspend fun move(id: String, trackId: String, offset: Int) = dao.move(id, trackId, offset)
}
