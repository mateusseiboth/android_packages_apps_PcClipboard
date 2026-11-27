package org.lineageos.pcclipboard

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * The clipboard history of the person using the app, newest first, in `files/history.json` with
 * the images in `files/images`. One per process: the service writes it, the panel reads it.
 */
class HistoryStore private constructor(context: Context) {
    private val historyFile = File(context.filesDir, "history.json")
    val imagesDir = File(context.filesDir, "images")
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val entriesFlow = MutableStateFlow(load())
    val entries: StateFlow<List<ClipEntry>> = entriesFlow.asStateFlow()

    private val limitFlow = MutableStateFlow(settings.getInt(KEY_LIMIT, DEFAULT_LIMIT))
    val limit: StateFlow<Int> = limitFlow.asStateFlow()

    /** Puts [clip] on top; a copy of something already there moves it up instead. */
    suspend fun record(clip: CapturedClip) = change { list ->
        val existing = list.firstOrNull { it.fingerprint == clip.fingerprint }
        existing?.let { (clip as? CapturedClip.Image)?.file?.delete() }
        val entry = existing?.copy(copiedAt = System.currentTimeMillis()) ?: newEntry(clip)
        listOf(entry) + list.filter { it.id != entry.id }
    }

    suspend fun remove(id: Long) = change { list -> list.filter { it.id != id } }

    suspend fun clear() = change { emptyList() }

    suspend fun setLimit(limit: Int) {
        settings.edit().putInt(KEY_LIMIT, limit).apply()
        limitFlow.value = limit
        change { it }
    }

    private suspend fun change(edit: (List<ClipEntry>) -> List<ClipEntry>) =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val kept = edit(entriesFlow.value).take(limitFlow.value)
                deleteUnusedImages(kept)
                save(kept)
                entriesFlow.value = kept
            }
        }

    private fun newEntry(clip: CapturedClip): ClipEntry {
        val id = System.nanoTime()
        val now = System.currentTimeMillis()
        return when (clip) {
            is CapturedClip.Text -> ClipEntry(id, ClipKind.TEXT, clip.text, null, "text/plain", clip.fingerprint, now)
            is CapturedClip.Image -> {
                val name = "$id.${clip.file.extension}"
                clip.file.renameTo(File(imagesDir, name))
                ClipEntry(id, ClipKind.IMAGE, "", name, clip.mimeType, clip.fingerprint, now)
            }
        }
    }

    /** Images of removed entries, and temporary copies a crash left behind. */
    private fun deleteUnusedImages(kept: List<ClipEntry>) {
        val used = kept.mapNotNull { it.imageFile }.toSet()
        imagesDir.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    private fun load(): List<ClipEntry> =
        runCatching {
            val array = JSONArray(historyFile.readText())
            (0 until array.length()).map { ClipEntry.fromJson(array.getJSONObject(it)) }
        }.getOrDefault(emptyList())

    private fun save(list: List<ClipEntry>) {
        val array = JSONArray()
        list.forEach { array.put(it.toJson()) }
        val temporary = File(historyFile.parentFile, "history.json.tmp")
        temporary.writeText(array.toString())
        temporary.renameTo(historyFile)
    }

    companion object {
        const val KEY_LIMIT = "history_size"
        const val DEFAULT_LIMIT = 25
        val LIMITS = listOf(10, 25, 50, 100)

        @Volatile private var instance: HistoryStore? = null

        fun get(context: Context): HistoryStore =
            instance ?: synchronized(this) {
                instance ?: HistoryStore(context.applicationContext).also { instance = it }
            }
    }
}
