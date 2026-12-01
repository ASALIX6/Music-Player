package com.appmuse.app.data

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.appmuse.app.model.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

sealed interface DeleteFileResult {
    data object Deleted : DeleteFileResult
    data class Authorization(val sender: IntentSender, val retryAfterApproval: Boolean) : DeleteFileResult
}

/** All content-resolver and database operations stay outside the UI. */
class MediaStoreRepository(context: Context) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    val dao = LibraryDatabase.get(app).tracks()
    val tracks = dao.observeVisible()

    fun hasMusicAccess(): Boolean = ContextCompat.checkSelfPermission(app, musicPermission()) == PackageManager.PERMISSION_GRANTED

    val changes = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        resolver.registerContentObserver(Uri.parse("content://media"), true, observer)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    suspend fun scan() = withContext(Dispatchers.IO) {
        if (!hasMusicAccess()) throw SecurityException("Music access is not granted.")
        val result = mutableListOf<LibraryTrack>()
        val volumes = if (Build.VERSION.SDK_INT >= 29) MediaStore.getExternalVolumeNames(app)
            else setOf("external")
        for (volume in volumes) {
            val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.getContentUri(volume)
                else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val folderColumn = if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH
                else MediaStore.MediaColumns.DATA
            val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.DATE_MODIFIED, folderColumn)
            val selection = buildString {
                append("(${MediaStore.Audio.Media.MIME_TYPE} IN (?,?,?,?,?) OR ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ? OR ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?)")
                if (Build.VERSION.SDK_INT >= 29) append(" AND ${MediaStore.MediaColumns.IS_PENDING} = 0")
                if (Build.VERSION.SDK_INT >= 30) append(" AND ${MediaStore.MediaColumns.IS_TRASHED} = 0")
            }
            val args = arrayOf("audio/mpeg", "audio/mp3", "audio/mp4", "audio/x-m4a", "audio/m4a", "%.mp3", "%.m4a")
            val cursor = resolver.query(collection, projection, selection, args, null)
                ?: throw IllegalStateException("Android could not read music storage. Please try again.")
            cursor.use {
                val idIndex = it.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleIndex = it.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistIndex = it.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumIndex = it.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdIndex = it.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationIndex = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeIndex = it.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val nameIndex = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val addedIndex = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val modifiedIndex = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                val folderIndex = it.getColumnIndexOrThrow(folderColumn)
                while (it.moveToNext()) {
                    val id = it.getLong(idIndex)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val name = it.getString(nameIndex).orEmpty()
                    val rawFolder = it.getString(folderIndex).orEmpty()
                    val folder = if (Build.VERSION.SDK_INT >= 29) rawFolder.trim('/')
                        else rawFolder.substringBeforeLast('/', "")
                    val albumId = it.getLong(albumIdIndex)
                    result += LibraryTrack(
                        id = uri.toString(), mediaStoreId = id, volume = volume,
                        title = metadata(it.getString(titleIndex), name.substringBeforeLast('.').ifBlank { "Untitled audio" }),
                        artist = metadata(it.getString(artistIndex), "Unknown artist"),
                        album = metadata(it.getString(albumIndex), "Unknown album"),
                        albumId = albumId, durationMs = it.getLong(durationIndex).coerceAtLeast(0),
                        sizeBytes = it.getLong(sizeIndex).coerceAtLeast(0), folder = folder,
                        displayName = name,
                        artworkUri = if (albumId > 0) ContentUris.withAppendedId(Uri.parse("content://media/$volume/audio/albumart"), albumId).toString() else null,
                        dateAddedSeconds = it.getLong(addedIndex), dateModifiedSeconds = it.getLong(modifiedIndex),
                    )
                }
            }
        }
        // Never overwrite the saved library after a partial or permission-revoked scan.
        if (!hasMusicAccess()) throw SecurityException("Music access was removed.")
        dao.reconcile(result.distinctBy { it.id })
    }

    suspend fun favorite(track: LibraryTrack) = dao.toggleFavorite(track.id)
    suspend fun hide(track: LibraryTrack) = dao.setHidden(track.id, true)
    suspend fun restoreHidden() = dao.restoreHidden()

    suspend fun deleteFile(track: LibraryTrack): DeleteFileResult = withContext(Dispatchers.IO) {
        val uri = Uri.parse(track.id)
        if (Build.VERSION.SDK_INT >= 30) {
            DeleteFileResult.Authorization(MediaStore.createDeleteRequest(resolver, listOf(uri)).intentSender, false)
        } else {
            try {
                val deleted = resolver.delete(uri, null, null)
                if (deleted == 0) throw IllegalStateException("The file is no longer available. Refresh your library.")
                dao.markRemoved(track.id)
                DeleteFileResult.Deleted
            } catch (error: SecurityException) {
                if (Build.VERSION.SDK_INT == 29 && error is RecoverableSecurityException) {
                    DeleteFileResult.Authorization(error.userAction.actionIntent.intentSender, true)
                } else throw error
            }
        }
    }

    suspend fun confirmDeleted(track: LibraryTrack) = withContext(Dispatchers.IO) {
        // The result is authoritative only after the provider no longer contains the row.
        val cursor = resolver.query(Uri.parse(track.id), arrayOf(MediaStore.Audio.Media._ID), null, null, null)
        val exists = cursor?.use { it.moveToFirst() } ?: false
        if (exists) throw IllegalStateException("The file was not deleted. It remains in your library.")
        dao.markRemoved(track.id)
    }

    companion object {
        fun musicPermission(): String = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE

        private fun metadata(value: String?, fallback: String): String =
            value?.trim()?.takeUnless { it.isEmpty() || it == "<unknown>" } ?: fallback
    }
}
