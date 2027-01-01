package com.zeitlerit.ncassistant.data.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

class ApiException(
    message: String,
    val code: Int? = null,
) : Exception(message)

/** Throws [ApiException] with the server's error message for a non-2xx response. */
fun <T> Response<T>.requireSuccess(): Response<T> {
    if (isSuccessful) return this
    throw ApiException(errorBody()?.string()?.let(::extractServerError) ?: "Request failed (HTTP ${code()})", code())
}

/**
 * Pulls a human-readable message out of the error formats Nextcloud uses:
 * `{"error": "..."}`, an OCS envelope with `ocs.data.message`/`ocs.meta.message`
 * or a bare string. Returns null if nothing usable is found.
 */
fun extractServerError(raw: String): String? {
    val element = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
    if (element == null) return raw.takeIf { it.isNotBlank() && it.length < MAX_PLAIN_ERROR_LENGTH }
    val obj = element as? JsonObject ?: return (element as? JsonPrimitive)?.contentOrNullSafe()
    val ocs = obj["ocs"] as? JsonObject
    val data = ocs?.get("data")
    val candidates =
        listOf(
            obj["error"],
            (data as? JsonObject)?.get("message"),
            (data as? JsonObject)?.get("error"),
            data as? JsonPrimitive,
            (ocs?.get("meta") as? JsonObject)?.get("message"),
        )
    return candidates.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNullSafe()?.takeIf(String::isNotBlank) }
}

private const val MAX_PLAIN_ERROR_LENGTH = 300

private fun JsonPrimitive.contentOrNullSafe(): String? = if (isString) content else null

/**
 * Maps any exception from the network layer to a message suitable for the UI.
 * Can be called repeatedly: `MutableStateFlow.update` runs its block again if
 * the state changed meanwhile, so the error body is only peeked at, not consumed.
 */
fun Throwable.userMessage(): String =
    when (this) {
        is ApiException -> message ?: "Request failed"
        is HttpException ->
            response()
                ?.errorBody()
                ?.source()
                ?.peek()
                ?.readUtf8()
                ?.let(::extractServerError)
                ?: "Request failed (HTTP ${code()})"
        is IOException -> "Network error: ${message ?: "server not reachable"}"
        else -> message ?: javaClass.simpleName
    }
