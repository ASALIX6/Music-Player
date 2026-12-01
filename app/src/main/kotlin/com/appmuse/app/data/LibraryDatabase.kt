package com.appmuse.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.appmuse.app.model.PlaylistRecord
import com.appmuse.app.model.PlaylistEntry
import com.appmuse.app.model.LibraryTrack
import kotlinx.coroutines.flow.Flow

@Dao
abstract class LibraryDao {
    @Query("SELECT * FROM library_tracks")
    abstract fun observeAll(): Flow<List<LibraryTrack>>

    @Query("SELECT * FROM library_tracks WHERE available = 1 AND hidden = 0")
    abstract fun observeVisible(): Flow<List<LibraryTrack>>

    @Query("SELECT * FROM library_tracks")
    abstract suspend fun all(): List<LibraryTrack>

    @Query("SELECT * FROM library_tracks WHERE id = :id LIMIT 1")
    abstract suspend fun find(id: String): LibraryTrack?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(tracks: List<LibraryTrack>)

    @Update
    abstract suspend fun update(tracks: List<LibraryTrack>)

    @Query("UPDATE library_tracks SET available = 0")
    abstract suspend fun markUnavailable()

    @Query("UPDATE library_tracks SET favorite = NOT favorite WHERE id = :id")
    abstract suspend fun toggleFavorite(id: String)

    @Query("UPDATE library_tracks SET hidden = :hidden WHERE id = :id")
    abstract suspend fun setHidden(id: String, hidden: Boolean)

    @Query("UPDATE library_tracks SET hidden = 0")
    abstract suspend fun restoreHidden()

    @Query("UPDATE library_tracks SET available = 0 WHERE id = :id")
    abstract suspend fun markRemoved(id: String)

    @Query("UPDATE library_tracks SET playCount = playCount + 1, lastPlayedMs = :now WHERE id = :id")
    abstract suspend fun recordPlay(id: String, now: Long = System.currentTimeMillis())

    /** One transaction prevents transient empty lists and preserves user-owned data. */
    @Transaction
    open suspend fun reconcile(scanned: List<LibraryTrack>) {
        val previous = all().associateBy { it.id }
        markUnavailable()
        val fresh = scanned.map { track ->
            previous[track.id]?.let { saved ->
                track.copy(favorite = saved.favorite, hidden = saved.hidden,
                    playCount = saved.playCount, lastPlayedMs = saved.lastPlayedMs)
            } ?: track
        }
        insert(fresh)
        update(fresh)
    }
}

@Database(entities = [LibraryTrack::class, PlaylistRecord::class, PlaylistEntry::class], version = 2, exportSchema = false)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun tracks(): LibraryDao
    abstract fun playlists(): PlaylistDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `nameKey` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_playlists_nameKey` ON `playlists` (`nameKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlists_updatedAt` ON `playlists` (`updatedAt`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `playlist_entries` (`playlistId` TEXT NOT NULL, `trackId` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `trackId`), FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`trackId`) REFERENCES `library_tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_entries_playlistId` ON `playlist_entries` (`playlistId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_entries_trackId` ON `playlist_entries` (`trackId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_entries_playlistId_position` ON `playlist_entries` (`playlistId`, `position`)")
            }
        }
        @Volatile private var instance: LibraryDatabase? = null
        fun get(context: Context): LibraryDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, LibraryDatabase::class.java, "asali-library.db")
                .addMigrations(MIGRATION_1_2).build().also { instance = it }
        }
    }
}
