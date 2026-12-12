package com.zeitlerit.ncassistant.data.api.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/*
 * PHP serializes an empty associative array as `[]` instead of `{}`, so every
 * map-shaped field coming from the server is kept as a raw [JsonElement] here
 * and converted in [com.zeitlerit.ncassistant.domain.TaskTypeMapper].
 */

@Serializable
data class TaskTypesData(
    val types: List<TaskTypeDto>,
)

@Serializable
data class TaskTypeDto(
    val id: String,
    val name: String,
    val description: String = "",
    val priority: Int = 1000,
    val inputShape: JsonElement? = null,
    val inputShapeEnumValues: JsonElement? = null,
    val inputShapeDefaults: JsonElement? = null,
    val optionalInputShape: JsonElement? = null,
    val optionalInputShapeEnumValues: JsonElement? = null,
    val optionalInputShapeDefaults: JsonElement? = null,
    val outputShape: JsonElement? = null,
    val optionalOutputShape: JsonElement? = null,
    /** Assistant 3.3+: grouping used by the web UI's task type list. */
    val category: TaskCategoryDto? = null,
    /** Assistant 3.4+: name of the provider that will process tasks of this type. */
    val preferredProviderName: String? = null,
)

@Serializable
data class TaskCategoryDto(
    val id: String,
    val name: String,
)

/** GET .../task/{id}/notify: all fields are null when no notification was requested. */
@Serializable
data class NotifyStateDto(
    val id: Long? = null,
)

@Serializable
data class TasksData(
    val tasks: List<TaskDto>,
)

@Serializable
data class TaskData(
    val task: TaskDto,
)

@Serializable
data class TaskDto(
    val id: Long,
    val type: String,
    val status: String,
    val userId: String? = null,
    val appId: String? = null,
    val customId: String? = null,
    val input: JsonElement? = null,
    val output: JsonElement? = null,
    val progress: Double? = null,
    val lastUpdated: Long? = null,
    val scheduledAt: Long? = null,
    val startedAt: Long? = null,
    val endedAt: Long? = null,
    val completionExpectedAt: Long? = null,
    val errorMessage: String? = null,
    /** NC33+: the provider's failure reason, meant for display. NC32 sends no error text. */
    val userFacingErrorMessage: String? = null,
)

@Serializable
data class ScheduleTaskRequest(
    val input: Map<String, JsonElement>,
    val type: String,
    val appId: String = "assistant",
    val customId: String = "",
)

@Serializable
data class UploadedFileData(
    val fileId: Long,
    val filePath: String,
)

@Serializable
data class ParsedTextData(
    val parsedText: String,
)

@Serializable
data class FileShareData(
    val shareToken: String,
)

@Serializable
data class SavedFileData(
    val fileId: Long? = null,
    val path: String? = null,
)

@Serializable
data class CoreTaskTypesData(
    val types: kotlinx.serialization.json.JsonObject = kotlinx.serialization.json.JsonObject(emptyMap()),
)
