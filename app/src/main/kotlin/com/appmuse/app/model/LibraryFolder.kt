package com.appmuse.app.model

import java.util.Locale

data class LibraryFolder(val key: String, val name: String, val path: String, val count: Int)

/** Music-containing directories only, with volume-qualified keys and exact paths. */
fun libraryFolderChildren(tracks: List<LibraryTrack>, parent: String?): List<LibraryFolder> {
    if (parent != null) return emptyList()
    return tracks.asSequence().filter { it.available && !it.hidden }
        .groupBy(::folderKey).map { (key, songs) ->
            val first = songs.first()
            val path = libraryFolderPath(first.volume, first.folder)
            LibraryFolder(key, path.substringAfterLast('/').ifBlank { "Music" }, path, songs.size)
        }.sortedWith(compareBy<LibraryFolder> { it.name.lowercase(Locale.ENGLISH) }.thenBy { it.path })
}

fun libraryFolderPath(volume: String, folder: String): String {
    val relative = folder.trim('/')
    val root = when {
        folder.startsWith("/storage/") -> return folder.trimEnd('/')
        volume == "external" && relative.startsWith("emulated/") -> "/storage"
        volume == "external" && relative.substringBefore('/') == volume -> "/storage"
        volume in setOf("external", "external_primary") -> "/storage/emulated/0"
        else -> "/storage/$volume"
    }
    return if (relative.isBlank()) root else "$root/$relative"
}

/** Flat directory navigation returns directly to the list of music folders. */
fun parentLibraryFolder(folder: String?): String? = null
