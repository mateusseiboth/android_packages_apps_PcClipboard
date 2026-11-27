package org.lineageos.pcclipboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.core.content.FileProvider
import java.io.File

/** Puts a history entry back on the clipboard. */
object ClipCopier {
    private const val AUTHORITY = "org.lineageos.pcclipboard.files"

    private val CLIPS: Map<ClipKind, (Context, ClipEntry) -> ClipData> =
        mapOf(
            ClipKind.TEXT to { _, entry -> ClipData.newPlainText("", entry.text) },
            ClipKind.IMAGE to { context, entry ->
                val file = File(HistoryStore.get(context).imagesDir, entry.imageFile!!)
                ClipData.newUri(context.contentResolver, "", FileProvider.getUriForFile(context, AUTHORITY, file))
            },
        )

    fun copy(context: Context, entry: ClipEntry) {
        val clip = CLIPS.getValue(entry.kind)(context, entry)
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }
}
