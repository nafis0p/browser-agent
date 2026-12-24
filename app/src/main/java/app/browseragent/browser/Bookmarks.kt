package app.browseragent.browser

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** A bookmarked page. folderId is null when it is not in a folder. */
@Serializable
data class Bookmark(
    val id: String,
    val title: String,
    val url: String,
    val time: Long,
    val folderId: String? = null,
)

/** A folder of bookmarks. */
@Serializable
data class BookmarkFolder(
    val id: String,
    val name: String,
    val time: Long,
)

/**
 * The bookmarks and their folders, kept in two small files. Use get() to reach the one shared
 * instance. All changes must be made on the main thread (the lists are observed by the screens).
 */
class Bookmarks private constructor(context: Context) {
    private val file = File(context.filesDir, "bookmarks.json")
    private val foldersFile = File(context.filesDir, "bookmark_folders.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val ser = ListSerializer(Bookmark.serializer())
    private val folderSer = ListSerializer(BookmarkFolder.serializer())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null

    /** Newest first. */
    val items = mutableStateListOf<Bookmark>()

    /** Folders in the order they were made. */
    val folders = mutableStateListOf<BookmarkFolder>()

    init {
        items.addAll(runCatching { json.decodeFromString(ser, file.readText()) }.getOrDefault(emptyList()))
        folders.addAll(runCatching { json.decodeFromString(folderSer, foldersFile.readText()) }.getOrDefault(emptyList()))
        // A bookmark whose folder is gone is kept, outside any folder.
        val valid = folders.map { it.id }.toSet()
        for (i in items.indices) {
            val fid = items[i].folderId
            if (fid != null && fid !in valid) items[i] = items[i].copy(folderId = null)
        }
    }

    // Two addresses that differ only by a trailing slash or a fragment are the same page.
    private fun key(url: String): String = url.substringBefore('#').trimEnd('/')

    private fun cleanFolderName(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(40)

    fun find(url: String): Bookmark? {
        val k = key(url)
        return items.firstOrNull { key(it.url) == k }
    }

    fun isBookmarked(url: String): Boolean = find(url) != null

    fun add(title: String, url: String, folderId: String? = null) {
        if (url.isBlank() || find(url) != null) return
        val fid = folderId?.takeIf { id -> folders.any { it.id == id } }
        items.add(
            0,
            Bookmark(
                UUID.randomUUID().toString(),
                title.trim().ifBlank { url },
                url,
                System.currentTimeMillis(),
                fid,
            ),
        )
        save()
    }

    fun remove(id: String) {
        items.removeAll { it.id == id }
        save()
    }

    fun edit(id: String, title: String, url: String) {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0 || url.isBlank()) return
        items[i] = items[i].copy(title = title.trim().ifBlank { url }, url = url.trim())
        save()
    }

    /** Puts a bookmark in a folder, or takes it out of every folder when folderId is null. */
    fun move(id: String, folderId: String?) {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0) return
        val fid = folderId?.takeIf { id2 -> folders.any { it.id == id2 } }
        if (items[i].folderId == fid) return
        items[i] = items[i].copy(folderId = fid)
        save()
    }

    /** Adds the page, or removes it when it is already bookmarked. Returns true when it is bookmarked now. */
    fun toggle(title: String, url: String, folderId: String? = null): Boolean {
        val existing = find(url)
        if (existing != null) {
            remove(existing.id)
            return false
        }
        add(title, url, folderId)
        return true
    }

    /** Makes a new folder. Returns null when the name is empty or already used. */
    fun addFolder(raw: String): BookmarkFolder? {
        val name = cleanFolderName(raw)
        if (name.isEmpty() || folders.any { it.name.equals(name, ignoreCase = true) }) return null
        val folder = BookmarkFolder(UUID.randomUUID().toString(), name, System.currentTimeMillis())
        folders.add(folder)
        save()
        return folder
    }

    /** Renames a folder. Returns false when the name is empty or already used by another folder. */
    fun renameFolder(id: String, raw: String): Boolean {
        val name = cleanFolderName(raw)
        if (name.isEmpty()) return false
        if (folders.any { it.id != id && it.name.equals(name, ignoreCase = true) }) return false
        val i = folders.indexOfFirst { it.id == id }
        if (i < 0) return false
        if (folders[i].name == name) return true
        folders[i] = folders[i].copy(name = name)
        save()
        return true
    }

    /** Deletes a folder; the bookmarks in it stay, outside any folder. */
    fun deleteFolder(id: String) {
        if (folders.removeAll { it.id == id }) {
            for (i in items.indices) {
                if (items[i].folderId == id) items[i] = items[i].copy(folderId = null)
            }
            save()
        }
    }

    fun folderOf(bookmark: Bookmark): BookmarkFolder? =
        bookmark.folderId?.let { id -> folders.firstOrNull { it.id == id } }

    private fun save() {
        val marks = items.toList()
        val dirs = folders.toList()
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(300)
            runCatching { file.writeText(json.encodeToString(ser, marks)) }
            runCatching { foldersFile.writeText(json.encodeToString(folderSer, dirs)) }
        }
    }

    companion object {
        @Volatile
        private var instance: Bookmarks? = null

        fun get(context: Context): Bookmarks =
            instance ?: synchronized(this) {
                instance ?: Bookmarks(context.applicationContext).also { instance = it }
            }
    }
}
