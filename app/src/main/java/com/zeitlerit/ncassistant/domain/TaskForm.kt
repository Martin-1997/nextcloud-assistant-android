package com.zeitlerit.ncassistant.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A file that was uploaded to the server as task input. */
data class UploadedFile(
    val fileId: Long,
    val name: String,
)

/** Current value of one form field. */
sealed interface FieldValue {
    data class Text(
        val value: String = "",
    ) : FieldValue

    data class Texts(
        val values: List<String> = listOf(""),
    ) : FieldValue

    data class Files(
        val files: List<UploadedFile> = emptyList(),
    ) : FieldValue

    val isEmpty: Boolean
        get() =
            when (this) {
                is Text -> value.isBlank()
                is Texts -> values.all { it.isBlank() }
                is Files -> files.isEmpty()
            }
}

/**
 * Turns task type shape descriptors into an editable form and back into the
 * `input` object expected by `taskprocessing/schedule`.
 */
object TaskForm {
    fun initialValues(type: TaskType): Map<String, FieldValue> =
        (type.inputs + type.optionalInputs).associate { it.key to initialValue(it) }

    fun initialValue(field: ShapeField): FieldValue =
        when {
            field.type.isFile -> FieldValue.Files()
            field.type == ShapeType.ListOfTexts || field.type == ShapeType.ListOfNumbers -> FieldValue.Texts()
            else -> FieldValue.Text(defaultText(field))
        }

    private fun defaultText(field: ShapeField): String {
        val default = (field.default as? JsonPrimitive)?.contentOrNull
        if (default != null) return default
        if (field.type == ShapeType.Enum) {
            return field.enumOptions
                .firstOrNull()
                ?.value
                .orEmpty()
        }
        return ""
    }

    /** Values from an existing task (to re-run or edit it). Unknown keys are ignored. */
    fun valuesFromTask(
        type: TaskType,
        task: Task,
    ): Map<String, FieldValue> {
        val values = initialValues(type).toMutableMap()
        for (field in type.inputs + type.optionalInputs) {
            val raw = task.input[field.key] ?: continue
            values[field.key] =
                when {
                    field.type.isFile -> FieldValue.Files(raw.fileIds().map { UploadedFile(it, "#$it") })
                    field.type.isList -> FieldValue.Texts((raw as? JsonArray)?.map { it.displayText() } ?: listOf(raw.displayText()))
                    else -> FieldValue.Text(raw.displayText())
                }
        }
        return values
    }

    /** Keys of required fields that are still empty. */
    fun missingRequired(
        type: TaskType,
        values: Map<String, FieldValue>,
    ): List<String> = type.inputs.filter { values[it.key]?.isEmpty != false }.map { it.key }

    /** Keys whose value cannot be converted to the field's type (e.g. "abc" for a number). */
    fun invalidFields(
        type: TaskType,
        values: Map<String, FieldValue>,
    ): List<String> =
        (type.inputs + type.optionalInputs)
            .filter { field ->
                val value = values[field.key] ?: return@filter false
                when {
                    field.type == ShapeType.Number ->
                        (value as? FieldValue.Text)?.value?.takeIf { it.isNotBlank() }?.let {
                            parseNumber(it) ==
                                null
                        }
                            ?: false
                    field.type == ShapeType.ListOfNumbers ->
                        (value as? FieldValue.Texts)?.values?.filter { it.isNotBlank() }?.any { parseNumber(it) == null } ?: false
                    else -> false
                }
            }.map { it.key }

    /** Builds the schedule request input. Empty optional fields are left out. */
    fun buildInput(
        type: TaskType,
        values: Map<String, FieldValue>,
    ): Map<String, JsonElement> {
        val fields = type.inputs + type.optionalInputs
        return fields
            .mapNotNull { field ->
                val value = values[field.key]?.takeUnless { it.isEmpty } ?: return@mapNotNull null
                toJson(field, value)?.let { field.key to it }
            }.toMap(LinkedHashMap())
    }

    private fun toJson(
        field: ShapeField,
        value: FieldValue,
    ): JsonElement? =
        when (value) {
            is FieldValue.Text ->
                when (field.type) {
                    ShapeType.Number -> parseNumber(value.value)?.let(::JsonPrimitive)
                    else -> JsonPrimitive(value.value)
                }
            is FieldValue.Texts -> {
                val items = value.values.filter { it.isNotBlank() }
                if (field.type == ShapeType.ListOfNumbers) {
                    JsonArray(items.mapNotNull { parseNumber(it)?.let(::JsonPrimitive) })
                } else {
                    JsonArray(items.map(::JsonPrimitive))
                }
            }
            is FieldValue.Files ->
                if (field.type.isList) {
                    JsonArray(value.files.map { JsonPrimitive(it.fileId) })
                } else {
                    value.files.firstOrNull()?.let { JsonPrimitive(it.fileId) }
                }
        }

    internal fun parseNumber(text: String): Number? {
        val trimmed = text.trim()
        return trimmed.toLongOrNull() ?: trimmed.replace(',', '.').toDoubleOrNull()
    }
}
