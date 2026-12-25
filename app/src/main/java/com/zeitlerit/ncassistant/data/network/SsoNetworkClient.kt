package com.zeitlerit.ncassistant.data.network

import android.content.Context
import com.google.gson.Gson
import com.nextcloud.android.sso.AccountImporter
import com.nextcloud.android.sso.QueryParam
import com.nextcloud.android.sso.aidl.NextcloudRequest
import com.nextcloud.android.sso.api.NextcloudAPI
import com.nextcloud.android.sso.exceptions.NextcloudFilesAppAccountNotFoundException
import com.nextcloud.android.sso.exceptions.NextcloudFilesAppAccountPermissionNotGrantedException
import com.nextcloud.android.sso.exceptions.NextcloudHttpRequestFailedException
import com.nextcloud.android.sso.exceptions.NoCurrentAccountSelectedException
import com.nextcloud.android.sso.exceptions.TokenMismatchException
import com.nextcloud.android.sso.helper.SingleAccountHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.buffer
import okio.sink
import okio.source
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Executes requests through the Nextcloud Files app's AIDL relay instead of
 * direct HTTP. [com.zeitlerit.ncassistant.data.auth.Credentials.appPassword]
 * isn't a usable server credential when
 * [com.zeitlerit.ncassistant.data.auth.Credentials.isSso] is true — see that
 * class's kdoc — so [AuthInterceptor] delegates to this instead of Basic
 * Auth for SSO-authenticated sessions.
 *
 * NextcloudAPI is kept open across calls per the library's own guidance
 * (rebinding its backing service on every request is expensive) and rebuilt
 * only if the account's token changes.
 */
@Singleton
class SsoNetworkClient
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val gson = Gson()

        private val lock = Any()

        // Guarded by [lock]. Token and client by account name; a re-granted
        // account with a new token gets a new client.
        private val clients = mutableMapOf<String, Pair<String, NextcloudAPI>>()

        /** [accountName] null: a login from before the app stored the name, see Credentials.ssoAccountName. */
        private fun apiFor(accountName: String?): NextcloudAPI =
            synchronized(lock) {
                val account =
                    if (accountName == null) {
                        SingleAccountHelper.getCurrentSingleSignOnAccount(context)
                    } else {
                        AccountImporter.getSingleSignOnAccount(context, accountName)
                    }
                clients[account.name]?.let { (token, api) -> if (token == account.token) return api }
                // A replaced client may still be serving an in-flight call on
                // another thread, so it is not closed here.
                NextcloudAPI(context, account, gson).also { clients[account.name] = account.token to it }
            }

        /** Closes the AIDL client of one account, or of all (sign-out). */
        fun reset(accountName: String? = null) {
            synchronized(lock) {
                val names = if (accountName == null) clients.keys.toList() else listOf(accountName)
                names.forEach { name -> clients.remove(name)?.let { (_, api) -> runCatching { api.close() } } }
            }
        }

        fun execute(
            request: Request,
            accountName: String? = null,
        ): Response =
            try {
                val spoolDir = File(context.cacheDir, "tmp")
                buildSsoResponse(request, apiFor(accountName).performNetworkRequestV2(buildNextcloudRequest(request, spoolDir)))
            } catch (e: NextcloudHttpRequestFailedException) {
                buildSsoErrorResponse(request, e.statusCode, e.message)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                buildSsoErrorResponse(request, ssoFailureStatus(e), e.message)
            }
    }

private const val HTTP_OK = 200
private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_BAD_GATEWAY = 502

/**
 * The status for an exception from the AIDL relay itself. The account being gone
 * from the Files app, or its token no longer matching, means the session is no
 * longer valid: reported as 401 so the app signs out (see SessionMonitor).
 * Anything else (the Files app service not responding, a malformed request, …)
 * is not a real HTTP status; callers treat any non-2xx as a generic failure.
 */
internal fun ssoFailureStatus(e: Exception): Int =
    when (e) {
        is NextcloudFilesAppAccountNotFoundException,
        is NoCurrentAccountSelectedException,
        is TokenMismatchException,
        is NextcloudFilesAppAccountPermissionNotGrantedException,
        -> HTTP_UNAUTHORIZED
        else -> HTTP_BAD_GATEWAY
    }

/** Pure OkHttp Request → NextcloudRequest conversion, split out from
 *  [SsoNetworkClient.execute] so it's directly unit-testable without a real
 *  Context/AIDL connection (see that class's kdoc for why those can't run
 *  in a plain JVM test).
 *
 * Query parameters are passed via [NextcloudRequest]'s structured
 * `parameter`/[QueryParam] mechanism, not appended to the `url` string —
 * confirmed live against a real device that the Files app's own
 * OwnCloudClient only reads query parameters from that structured field
 * and silently drops anything appended after "?" directly in `url` (the
 * library's own Retrofit integration, NextcloudRetrofitServiceMethod,
 * does the same: it builds `url` from just the path and passes @Query
 * parameters separately).
 *
 * A binary body (uploads) is spooled to a temporary file in [spoolDir] rather
 * than held in memory, and the file is deleted once the relay has read it.
 */
internal fun buildNextcloudRequest(
    request: Request,
    spoolDir: File? = null,
): NextcloudRequest {
    val queryParams =
        (0 until request.url.querySize).map { i ->
            QueryParam(request.url.queryParameterName(i), request.url.queryParameterValue(i) ?: "")
        }
    val builder =
        NextcloudRequest
            .Builder()
            .setMethod(request.method)
            .setUrl(request.url.encodedPath)
            .setParameter(queryParams)
            .setHeader(request.headers.toMultimap())
    // Multipart uploads are binary: a String body would corrupt them.
    if (request.hasBinaryBody()) {
        builder.setRequestBodyAsStream(request.bodyAsStream(spoolDir))
    } else {
        request.bodyAsUtf8String()?.let(builder::setRequestBody)
    }
    return builder.build()
}

/** Pure success-path mapping from the AIDL relay's result back to a real
 *  OkHttp Response — see [buildNextcloudRequest]'s kdoc for why this is
 *  split out. Always HTTP 200: the AIDL relay's Response type doesn't carry
 *  a status code on success (only body + headers), matching how the
 *  library's own Retrofit2Helper treats any non-exception result. */
internal fun buildSsoResponse(
    request: Request,
    result: com.nextcloud.android.sso.api.Response,
): Response {
    val headers = result.plainHeaders.associate { it.name to it.value }.toHeaders()
    val contentType = result.getPlainHeader("Content-Type")?.value?.toMediaTypeOrNull()
    return Response
        .Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(HTTP_OK)
        .message("OK")
        .headers(headers)
        // Streamed: a large download is never held in memory as a whole.
        .body(
            result.body
                .source()
                .buffer()
                .asResponseBody(contentType),
        ).build()
}

/** Pure failure-path mapping — see [buildNextcloudRequest]'s kdoc for why
 *  this is split out. */
internal fun buildSsoErrorResponse(
    request: Request,
    code: Int,
    message: String?,
): Response =
    Response
        .Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(message ?: "HTTP $code")
        .body((message ?: "").toResponseBody(null))
        .build()

internal fun Request.hasBinaryBody(): Boolean {
    val type = body?.contentType() ?: return false
    return type.type == "multipart" || type.type == "image" || type.type == "audio" || type.subtype == "octet-stream"
}

private fun Request.bodyAsStream(spoolDir: File?): InputStream {
    spoolDir?.mkdirs()
    val file = File.createTempFile("sso-upload-", ".tmp", spoolDir)
    try {
        file.sink().buffer().use { sink -> body?.writeTo(sink) }
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        file.delete()
        throw e
    }
    return DeleteOnCloseInputStream(file)
}

/** Reads [file] and deletes it when closed (the relay closes it after sending). */
private class DeleteOnCloseInputStream(
    private val file: File,
) : FileInputStream(file) {
    override fun close() {
        try {
            super.close()
        } finally {
            file.delete()
        }
    }
}

private fun Request.bodyAsUtf8String(): String? {
    val requestBody = body ?: return null
    val buffer = Buffer()
    requestBody.writeTo(buffer)
    return buffer.readUtf8()
}
