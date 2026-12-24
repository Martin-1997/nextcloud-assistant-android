package com.zeitlerit.ncassistant.data.api

import okhttp3.MediaType
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.InputStream

/**
 * A request body read from a stream while it is sent, so an upload never has to
 * fit into memory. [open] is called for each attempt (OkHttp may retry a request).
 * Without a known [length] the body is sent chunked.
 */
class InputStreamRequestBody(
    private val contentType: MediaType?,
    private val length: Long?,
    private val open: () -> InputStream,
) : RequestBody() {
    override fun contentType(): MediaType? = contentType

    override fun contentLength(): Long = length ?: -1

    override fun writeTo(sink: BufferedSink) {
        open().source().use { sink.writeAll(it) }
    }
}
