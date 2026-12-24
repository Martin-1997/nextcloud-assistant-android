package com.zeitlerit.ncassistant.fakes

import android.net.Uri
import com.zeitlerit.ncassistant.data.local.LocalFile
import com.zeitlerit.ncassistant.data.local.LocalFileAccess
import com.zeitlerit.ncassistant.data.local.VoiceRecorder
import java.io.File

class FakeLocalFiles(
    private val files: Map<Uri, LocalFile> = emptyMap(),
) : LocalFileAccess {
    override suspend fun read(uri: Uri): LocalFile = files[uri] ?: error("no file for $uri")

    override suspend fun readFile(file: File): LocalFile = LocalFile(file.name, null, file.length()) { file.inputStream() }

    /** What [cache] received, by file name. */
    val cached = mutableMapOf<String, ByteArray>()

    override suspend fun cache(
        fileName: String,
        content: java.io.InputStream,
    ): Uri {
        cached[fileName] = content.readBytes()
        return Uri.EMPTY
    }
}

class FakeVoiceRecorder : VoiceRecorder {
    var started = false

    override fun start() {
        started = true
    }

    override fun stop(): File? = null

    var cancelled = false

    override fun cancel() {
        cancelled = true
        started = false
    }
}
