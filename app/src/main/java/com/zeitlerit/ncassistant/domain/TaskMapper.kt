package com.zeitlerit.ncassistant.domain

import com.zeitlerit.ncassistant.data.api.dto.TaskDto
import com.zeitlerit.ncassistant.data.api.dto.TaskTypeDto
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * PHP encodes empty associative arrays as `[]`, so a JSON array (or null) is
 * treated as an empty map; anything else that is not an object is ignored.
 */
internal fun JsonElement?.asMap(): Map<String, JsonElement> = (this as? JsonObject) ?: emptyMap()

private fun JsonElement.stringField(key: String): String? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull

private fun parseEnumOptions(raw: JsonElement?): List<EnumOption> =
    (raw as? JsonArray)?.mapNotNull { option ->
        val name = option.stringField("name") ?: return@mapNotNull null
        val value = option.stringField("value") ?: return@mapNotNull null
        EnumOption(name, value)
    } ?: emptyList()

private fun parseShape(
    shape: JsonElement?,
    enumValues: JsonElement?,
    defaults: JsonElement?,
    optional: Boolean,
): List<ShapeField> {
    val enums = enumValues.asMap()
    val defaultValues = defaults.asMap()
    return shape.asMap().map { (key, descriptor) ->
        ShapeField(
            key = key,
            name = descriptor.stringField("name") ?: key,
            description = descriptor.stringField("description").orEmpty(),
            type = ShapeType.fromServer(descriptor.stringField("type").orEmpty()),
            optional = optional,
            enumOptions = parseEnumOptions(enums[key]),
            default = defaultValues[key],
        )
    }
}

fun TaskTypeDto.toDomain(): TaskType =
    TaskType(
        id = id,
        name = name,
        description = description,
        priority = priority,
        inputs = parseShape(inputShape, inputShapeEnumValues, inputShapeDefaults, optional = false),
        optionalInputs = parseShape(optionalInputShape, optionalInputShapeEnumValues, optionalInputShapeDefaults, optional = true),
        outputs = parseShape(outputShape, null, null, optional = false),
        optionalOutputs = parseShape(optionalOutputShape, null, null, optional = true),
        categoryId = category?.id ?: "other",
        categoryName = category?.name,
        providerName = preferredProviderName?.takeIf { it.isNotBlank() },
    )

fun TaskDto.toDomain(): Task =
    Task(
        id = id,
        typeId = type,
        status = TaskStatus.fromServer(status),
        input = input.asMap(),
        output = output.asMap(),
        progress = progress,
        scheduledAt = scheduledAt,
        endedAt = endedAt,
        completionExpectedAt = completionExpectedAt,
        appId = appId,
        errorMessage = userFacingErrorMessage?.takeIf { it.isNotBlank() } ?: errorMessage,
    )

/** Task types sorted the way the web UI shows them (lower priority first). */
fun List<TaskType>.sortedForDisplay(): List<TaskType> = sortedWith(compareBy<TaskType> { it.priority }.thenBy { it.name.lowercase() })
