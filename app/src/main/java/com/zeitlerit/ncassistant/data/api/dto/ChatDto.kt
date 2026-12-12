package com.zeitlerit.ncassistant.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/* The assistant's chat endpoints are OCS routes that return plain JSON
 * (no OCS envelope). Shapes verified against assistant 3.5 on NC 33. */

@Serializable
data class ChatSessionDto(
    val id: Long,
    @SerialName("user_id") val userId: String? = null,
    val title: String? = null,
    val timestamp: Long? = null,
    @SerialName("agency_conversation_token") val agencyConversationToken: String? = null,
    @SerialName("agency_pending_actions") val agencyPendingActions: String? = null,
    /** Memories (assistant 3.1+): a remembered session's summary is used in every new conversation. */
    val summary: String? = null,
    @SerialName("is_remembered") val isRemembered: Boolean = false,
)

@Serializable
data class NewSessionResponse(
    val session: ChatSessionDto,
)

@Serializable
data class ChatAttachmentDto(
    val type: String,
    @SerialName("file_id") val fileId: Long,
)

@Serializable
data class ChatMessageDto(
    val id: Long,
    @SerialName("session_id") val sessionId: Long,
    val role: String,
    val content: String,
    val timestamp: Long,
    @SerialName("ocp_task_id") val ocpTaskId: Long? = null,
    val sources: String? = null,
    val attachments: List<ChatAttachmentDto> = emptyList(),
    val sessionAgencyPendingActions: JsonElement? = null,
    /** Assistant 4.0+: the model's reasoning, if the provider returns it. */
    val reasoning: String? = null,
)

/** 417 from check_generation: still working; `task_output` holds the partial output while running. */
@Serializable
data class GenerationProgressDto(
    @SerialName("task_status") val taskStatus: Int? = null,
    @SerialName("slow_pickup") val slowPickup: Boolean = false,
    @SerialName("task_output") val taskOutput: JsonElement? = null,
)

/** DELETE /chat/sessions (Assistant 4.1+). */
@Serializable
data class DeleteSessionsRequest(
    val sessionIds: List<Long>,
)

@Serializable
data class NewMessageRequest(
    val sessionId: Long,
    val role: String,
    val content: String,
    val timestamp: Long,
    val attachments: List<ChatAttachmentDto>? = null,
    val firstHumanMessage: Boolean = false,
)

@Serializable
data class NewSessionRequest(
    val timestamp: Long,
    val title: String? = null,
)

/** PUT /chat/sessions/{id}: only the non-null fields are changed. */
@Serializable
data class UpdateSessionRequest(
    val title: String? = null,
    @SerialName("is_remembered") val isRemembered: Boolean? = null,
)

@Serializable
data class TaskIdResponse(
    val taskId: Long,
)

@Serializable
data class TitleResponse(
    val result: String,
)

@Serializable
data class SessionCheckDto(
    val messageTaskId: Long? = null,
    val titleTaskId: Long? = null,
    val sessionTitle: String? = null,
    val sessionAgencyPendingActions: JsonElement? = null,
)

/** Body of a 417 ("not ready yet") or 400 response from the check_* endpoints. */
@Serializable
data class TaskPendingDto(
    @SerialName("task_status") val taskStatus: Int? = null,
    @SerialName("slow_pickup") val slowPickup: Boolean = false,
    val error: String? = null,
)
