package org.lineageos.pcclipboard

import org.json.JSONObject

/** What a copy held. */
enum class ClipKind { TEXT, IMAGE }

/**
 * One copy in the history: a text, or an image kept in the app's files ([imageFile], in
 * `files/images`). [fingerprint] tells two copies of the same thing apart from different ones.
 */
data class ClipEntry(
    val id: Long,
    val kind: ClipKind,
    val text: String,
    val imageFile: String?,
    val mimeType: String?,
    val fingerprint: String,
    val copiedAt: Long,
) {
    fun toJson(): JSONObject =
        JSONObject()
            .put("id", id)
            .put("kind", kind.name)
            .put("text", text)
            .put("imageFile", imageFile)
            .put("mimeType", mimeType)
            .put("fingerprint", fingerprint)
            .put("copiedAt", copiedAt)

    companion object {
        fun fromJson(json: JSONObject): ClipEntry =
            ClipEntry(
                id = json.getLong("id"),
                kind = ClipKind.valueOf(json.getString("kind")),
                text = json.optString("text"),
                imageFile = json.optString("imageFile").takeIf { it.isNotEmpty() },
                mimeType = json.optString("mimeType").takeIf { it.isNotEmpty() },
                fingerprint = json.getString("fingerprint"),
                copiedAt = json.getLong("copiedAt"),
            )
    }
}
