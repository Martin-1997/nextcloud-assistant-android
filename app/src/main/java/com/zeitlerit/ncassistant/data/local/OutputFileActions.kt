package com.zeitlerit.ncassistant.data.local

import android.net.Uri
import android.webkit.MimeTypeMap
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import javax.inject.Inject

/** An output file in the shared cache, ready to be opened by or shared with another app. */
data class CachedOutputFile(
    val uri: Uri,
    val mimeType: String?,
)

/** What can be done with a file a task produced: preview, open/share, save to Nextcloud, public link. */
class OutputFileActions
    @Inject
    constructor(
        private val repository: TaskRepository,
        private val localFiles: LocalFileAccess,
    ) {
        /** A scaled-down image, or null if there is none. */
        suspend fun preview(
            taskId: Long,
            fileId: Long,
        ): ByteArray? = runCatching { repository.outputFilePreview(taskId, fileId) }.getOrNull()

        /** Downloads the file into the shared cache, streamed straight to disk. */
        suspend fun download(
            taskId: Long,
            fileId: Long,
        ): CachedOutputFile =
            repository.downloadOutputFile(taskId, fileId) { file ->
                // The server sends e.g. "3-157" without an extension; viewers need one.
                val base = file.fileName ?: "assistant-$taskId-$fileId"
                val name = if ('.' in base) base else base + extensionFor(file.mimeType)
                CachedOutputFile(
                    uri = localFiles.cache(name, file.content),
                    mimeType = file.mimeType ?: LocalFiles.mimeTypeFor(name),
                )
            }

        /** Copies the file into the user's Nextcloud; returns its path if the server reports one. */
        suspend fun saveToNextcloud(
            taskId: Long,
            fileId: Long,
        ): String? = repository.saveOutputFile(taskId, fileId)

        /** Creates a public share link on [serverUrl]. */
        suspend fun createShareLink(
            taskId: Long,
            fileId: Long,
            serverUrl: String,
        ): String = "$serverUrl/index.php/s/${repository.shareOutputFile(taskId, fileId)}"
    }

/**
 * Extensions that must not depend on the device's MIME table: common output types
 * it may lack, or for which it may return a less usual extension (`.jpeg`, `.jfif`).
 */
private val knownExtensions =
    mapOf(
        "image/jpeg" to "jpg",
        "image/webp" to "webp",
        "audio/mpeg" to "mp3",
        "audio/wav" to "wav",
        "audio/x-wav" to "wav",
        "audio/wave" to "wav",
        "audio/flac" to "flac",
        "audio/ogg" to "ogg",
        "audio/opus" to "opus",
        "text/plain" to "txt",
        "text/markdown" to "md",
    )

/** The file extension for a MIME type including the dot, or "" if unknown. */
internal fun extensionFor(mimeType: String?): String {
    val mime = mimeType?.substringBefore(';')?.trim()?.lowercase() ?: return ""
    val extension = knownExtensions[mime] ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
    return extension?.let { ".$it" }.orEmpty()
}
