package com.zeitlerit.ncassistant.domain

import kotlinx.serialization.json.JsonElement

/** Mirrors `OCP\TaskProcessing\EShapeType`. */
enum class ShapeType {
    Number,
    Text,
    Image,
    Audio,
    Video,
    File,
    Enum,
    ListOfNumbers,
    ListOfTexts,
    ListOfImages,
    ListOfAudios,
    ListOfVideos,
    ListOfFiles,
    Unknown,
    ;

    val isList: Boolean get() = name.startsWith("ListOf")

    /** Types whose values are Nextcloud file IDs. */
    val isFile: Boolean
        get() = this in setOf(Image, Audio, Video, File, ListOfImages, ListOfAudios, ListOfVideos, ListOfFiles)

    /** For a list type, the type of its elements; otherwise the type itself. */
    val elementType: ShapeType
        get() =
            when (this) {
                ListOfNumbers -> Number
                ListOfTexts -> Text
                ListOfImages -> Image
                ListOfAudios -> Audio
                ListOfVideos -> Video
                ListOfFiles -> File
                else -> this
            }

    /** MIME filter for the system file picker. */
    val mimeFilter: String
        get() =
            when (elementType) {
                Image -> "image/*"
                Audio -> "audio/*"
                Video -> "video/*"
                else -> "*/*"
            }

    companion object {
        fun fromServer(value: String): ShapeType = entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: Unknown
    }
}

data class EnumOption(
    val name: String,
    val value: String,
)

data class ShapeField(
    val key: String,
    val name: String,
    val description: String,
    val type: ShapeType,
    val optional: Boolean = false,
    val enumOptions: List<EnumOption> = emptyList(),
    val default: JsonElement? = null,
)

data class TaskType(
    val id: String,
    val name: String,
    val description: String,
    val priority: Int,
    val inputs: List<ShapeField>,
    val optionalInputs: List<ShapeField>,
    val outputs: List<ShapeField>,
    val optionalOutputs: List<ShapeField>,
    /** Category (assistant 3.3+) for grouping in the task list, e.g. "text" / "Work with text". */
    val categoryId: String = "other",
    val categoryName: String? = null,
    /** Provider that will process this task type (assistant 3.4+). */
    val providerName: String? = null,
) {
    val isChat: Boolean get() = id == CHAT_TASK_TYPE_ID

    val allOutputs: List<ShapeField> get() = outputs + optionalOutputs

    companion object {
        /** Virtual task type the Assistant app adds for its "Chat with AI" UI. */
        const val CHAT_TASK_TYPE_ID = "chatty-llm"
    }
}

enum class TaskStatus {
    Unknown,
    Scheduled,
    Running,
    Successful,
    Failed,
    Cancelled,
    ;

    val isFinished: Boolean get() = this == Successful || this == Failed || this == Cancelled

    companion object {
        /** Server sends e.g. `STATUS_SUCCESSFUL`. */
        fun fromServer(value: String): TaskStatus =
            when (value.removePrefix("STATUS_").uppercase()) {
                "SCHEDULED" -> Scheduled
                "RUNNING" -> Running
                "SUCCESSFUL" -> Successful
                "FAILED" -> Failed
                "CANCELLED" -> Cancelled
                else -> Unknown
            }
    }
}

data class Task(
    val id: Long,
    val typeId: String,
    val status: TaskStatus,
    val input: Map<String, JsonElement>,
    val output: Map<String, JsonElement>,
    val progress: Double?,
    val scheduledAt: Long?,
    val endedAt: Long?,
    val completionExpectedAt: Long?,
    val appId: String?,
    val errorMessage: String?,
)
