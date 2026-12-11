package com.zeitlerit.ncassistant.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

// Helpers for reading task input/output values, which are arbitrary JSON.

/** Text value of a field, or null for non-text JSON. */
fun JsonElement.textOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

/** File IDs contained in a file-typed field value (single ID or list of IDs). */
fun JsonElement.fileIds(): List<Long> =
    when (this) {
        is JsonArray -> mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.toLongOrNull() }
        is JsonPrimitive -> listOfNotNull(contentOrNull?.toLongOrNull())
        else -> emptyList()
    }

/** Human readable rendering of any value (used for history previews). */
fun JsonElement.displayText(): String =
    when (this) {
        is JsonPrimitive -> contentOrNull.orEmpty()
        is JsonArray -> joinToString("\n") { it.displayText() }
        is JsonObject -> entries.joinToString("\n") { "${it.key}: ${it.value.displayText()}" }
    }

internal fun JsonElement.primitiveContent(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
