package org.lineageos.pcclipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import java.io.File
import java.security.MessageDigest

/** A copy read from the clipboard, before it goes into the history. */
sealed interface CapturedClip {
    val fingerprint: String

    data class Text(val text: String, override val fingerprint: String) : CapturedClip

    /** [file] is a temporary copy of the image, in the images folder. */
    data class Image(val file: File, val mimeType: String, override val fingerprint: String) : CapturedClip
}

/** Turns the clipboard's content into a [CapturedClip]. */
object ClipReader {
    /** Images bigger than this stay out of the history. */
    private const val MAX_IMAGE_BYTES = 32L * 1024 * 1024
    /** Texts keep this many characters at most. */
    private const val MAX_TEXT_CHARS = 100_000

    /** What [clip] holds; null when it is empty or marked sensitive (a password, for example). */
    fun read(context: Context, clip: ClipData, imagesDir: File): CapturedClip? {
        if (isSensitive(clip.description) || clip.itemCount == 0) return null
        val item = clip.getItemAt(0)
        val mimeType = item.uri?.let { context.contentResolver.getType(it) } ?: firstMimeType(clip.description)
        val image = item.uri?.takeIf { mimeType?.startsWith("image/") == true }?.let {
            readImage(context, it, mimeType!!, imagesDir)
        }
        return image ?: readText(context, item)
    }

    private fun isSensitive(description: ClipDescription): Boolean =
        description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true

    private fun firstMimeType(description: ClipDescription): String? =
        description.takeIf { it.mimeTypeCount > 0 }?.getMimeType(0)

    private fun readText(context: Context, item: ClipData.Item): CapturedClip.Text? {
        val text = (item.text ?: item.coerceToText(context))?.toString()?.take(MAX_TEXT_CHARS)
        return text?.takeIf { it.isNotBlank() }?.let {
            CapturedClip.Text(it, "t:" + sha256(it.toByteArray()))
        }
    }

    private fun readImage(context: Context, uri: Uri, mimeType: String, imagesDir: File): CapturedClip.Image? {
        imagesDir.mkdirs()
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "img"
        val file = File.createTempFile("copy", ".$extension", imagesDir)
        val digest = MessageDigest.getInstance("SHA-256")
        val size = runCatching {
            context.contentResolver.openInputStream(uri)!!.use { input ->
                file.outputStream().use { output -> copyCounting(input, output, digest) }
            }
        }.getOrDefault(-1L)
        if (size <= 0 || size > MAX_IMAGE_BYTES) {
            file.delete()
            return null
        }
        return CapturedClip.Image(file, mimeType, "i:" + digest.digest().toHex())
    }

    /** Copies at most one byte over the limit, so a huge image stops early. */
    private fun copyCounting(
        input: java.io.InputStream,
        output: java.io.OutputStream,
        digest: MessageDigest,
    ): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (total <= MAX_IMAGE_BYTES) {
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            digest.update(buffer, 0, read)
            total += read
        }
        return total
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
