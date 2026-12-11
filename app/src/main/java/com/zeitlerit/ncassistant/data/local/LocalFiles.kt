package com.zeitlerit.ncassistant.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

class LocalFile(
    val name: String,
    val mimeType: String?,
    val bytes: ByteArray,
)

/** Local file access needed by the task screen (interface so tests can fake it). */
interface LocalFileAccess {
    suspend fun read(uri: Uri): LocalFile

    suspend fun readFile(file: File): LocalFile

    /** Writes [bytes] to the shared cache and returns a content URI other apps can read. */
    suspend fun cache(
        fileName: String,
        bytes: ByteArray,
    ): Uri
}

/** Reads user-picked content URIs and exposes downloaded files to other apps. */
@Singleton
class LocalFiles
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : LocalFileAccess {
        override suspend fun read(uri: Uri): LocalFile =
            withContext(Dispatchers.IO) {
                val resolver = context.contentResolver
                val name =
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    } ?: uri.lastPathSegment ?: "file"
                val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Cannot read $uri")
                LocalFile(name, resolver.getType(uri), bytes)
            }

        override suspend fun readFile(file: File): LocalFile =
            withContext(Dispatchers.IO) {
                LocalFile(file.name, mimeTypeFor(file.name), file.readBytes())
            }

        /** Directory for audio recordings and other temporary files. */
        fun tempDir(): File = File(context.cacheDir, "tmp").apply { mkdirs() }

        override suspend fun cache(
            fileName: String,
            bytes: ByteArray,
        ): Uri =
            withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "shared").apply { mkdirs() }
                val file = File(dir, fileName.replace(Regex("[/\\\\]"), "_"))
                file.writeBytes(bytes)
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }

        companion object {
            fun mimeTypeFor(fileName: String): String? =
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileName.substringAfterLast('.', "").lowercase())
        }
    }
