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
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A local file to upload. Its content is read through [open] while it is sent,
 * so large files never have to fit into memory.
 */
class LocalFile(
    val name: String,
    val mimeType: String?,
    /** Size in bytes, if known. */
    val size: Long?,
    /** Opens the content; may be called more than once (e.g. when a request is retried). */
    val open: () -> InputStream,
) {
    /** A file whose content is already in memory (small files, tests). */
    constructor(name: String, mimeType: String?, bytes: ByteArray) :
        this(name, mimeType, bytes.size.toLong(), { bytes.inputStream() })
}

/** Local file access needed by the task screen (interface so tests can fake it). */
interface LocalFileAccess {
    suspend fun read(uri: Uri): LocalFile

    suspend fun readFile(file: File): LocalFile

    /** Copies [content] to the shared cache and returns a content URI other apps can read. */
    suspend fun cache(
        fileName: String,
        content: InputStream,
    ): Uri
}

/**
 * Files the app keeps in its cache: task outputs opened or shared with other
 * apps, and audio recordings. They hold the user's AI inputs and outputs.
 */
interface CachedFiles {
    /** Deletes files older than [maxAgeMillis] (left over from earlier sessions or crashes). */
    fun deleteStale(maxAgeMillis: Long = STALE_AFTER_MILLIS)

    /** Deletes all of them (sign-out). */
    fun deleteAll()

    companion object {
        const val STALE_AFTER_MILLIS = 24 * 60 * 60 * 1_000L

        /** Keeps nothing to delete: for tests that don't care. */
        val None =
            object : CachedFiles {
                override fun deleteStale(maxAgeMillis: Long) = Unit

                override fun deleteAll() = Unit
            }
    }
}

/** Reads user-picked content URIs and exposes downloaded files to other apps. */
@Singleton
class LocalFiles
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : LocalFileAccess,
        CachedFiles {
        override suspend fun read(uri: Uri): LocalFile =
            withContext(Dispatchers.IO) {
                val resolver = context.contentResolver
                var name: String? = null
                var size: Long? = null
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        name = cursor.getString(0)
                        // Providers may not know the size; then the upload is sent without a length.
                        size = if (cursor.isNull(1)) null else cursor.getLong(1).takeIf { it > 0 }
                    }
                }
                // Fail now, not halfway through the upload, if the file can't be read.
                resolver.openInputStream(uri)?.close() ?: error("Cannot read $uri")
                LocalFile(name ?: uri.lastPathSegment ?: "file", resolver.getType(uri), size) {
                    resolver.openInputStream(uri) ?: error("Cannot read $uri")
                }
            }

        override suspend fun readFile(file: File): LocalFile =
            withContext(Dispatchers.IO) {
                LocalFile(file.name, mimeTypeFor(file.name), file.length()) { file.inputStream() }
            }

        /** Directory for audio recordings and other temporary files. */
        fun tempDir(): File = File(context.cacheDir, TEMP_DIR).apply { mkdirs() }

        private fun cacheDirs() = listOf(File(context.cacheDir, TEMP_DIR), File(context.cacheDir, SHARED_DIR))

        override fun deleteStale(maxAgeMillis: Long) {
            val cutoff = System.currentTimeMillis() - maxAgeMillis
            cacheDirs().forEach { dir ->
                dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
            }
        }

        override fun deleteAll() {
            cacheDirs().forEach { it.deleteRecursively() }
        }

        override suspend fun cache(
            fileName: String,
            content: InputStream,
        ): Uri =
            withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, SHARED_DIR).apply { mkdirs() }
                val file = File(dir, fileName.replace(Regex("[/\\\\]"), "_"))
                try {
                    file.outputStream().use { content.copyTo(it) }
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    // No half-written file for other apps to open.
                    file.delete()
                    throw e
                }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }

        companion object {
            private const val TEMP_DIR = "tmp"
            private const val SHARED_DIR = "shared"

            fun mimeTypeFor(fileName: String): String? =
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileName.substringAfterLast('.', "").lowercase())
        }
    }
