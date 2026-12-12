package com.zeitlerit.ncassistant.domain

import com.zeitlerit.ncassistant.data.api.dto.ChatMessageDto
import com.zeitlerit.ncassistant.data.api.dto.ChatSessionDto
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

data class ChatSession(
    val id: Long,
    val title: String?,
    val timestamp: Long?,
    /** "Remember this": the session's summary is taken into account in every new conversation. */
    val isRemembered: Boolean = false,
    /** What the assistant remembers from this session (generated in the background). */
    val summary: String? = null,
)

enum class ChatRole {
    Human,
    Assistant,
    System,
    ;

    val serverValue: String get() = name.lowercase()

    companion object {
        fun fromServer(value: String): ChatRole = entries.firstOrNull { it.serverValue == value } ?: Assistant
    }
}

data class ChatAttachment(
    val type: String,
    val fileId: Long,
)

data class ChatMessage(
    val id: Long,
    val sessionId: Long,
    val role: ChatRole,
    val content: String,
    val timestamp: Long,
    val attachments: List<ChatAttachment> = emptyList(),
    val reasoning: String? = null,
)

/**
 * Actions the Context Agent wants to perform (e.g. send an e-mail), which the
 * user has to confirm or reject. The server sends a list of `{name, args}`
 * objects; [actions] holds one human readable line per action.
 */
data class PendingAgencyActions(
    val actions: List<String>,
) {
    val isEmpty: Boolean get() = actions.isEmpty()

    companion object {
        fun from(element: JsonElement?): PendingAgencyActions {
            val entries: List<Pair<String, JsonElement>> =
                when (element) {
                    is JsonArray -> element.mapIndexed { i, value -> i.toString() to value }
                    is JsonObject -> element.entries.map { it.key to it.value }
                    else -> emptyList()
                }
            return PendingAgencyActions(entries.map { (key, value) -> describe(key, value) })
        }

        private fun describe(
            key: String,
            value: JsonElement,
        ): String {
            val obj = value as? JsonObject
            val title = obj?.get("title")?.primitiveContent() ?: obj?.get("name")?.primitiveContent() ?: key
            val args = (obj?.get("args") as? JsonObject)?.entries?.joinToString(", ") { "${it.key}: ${it.value.displayText()}" }
            return if (args.isNullOrBlank()) title else "$title ($args)"
        }
    }
}

fun ChatSessionDto.toDomain() =
    ChatSession(id = id, title = title, timestamp = timestamp, isRemembered = isRemembered, summary = summary?.takeIf { it.isNotBlank() })

fun ChatMessageDto.toDomain() =
    ChatMessage(
        id = id,
        sessionId = sessionId,
        role = ChatRole.fromServer(role),
        content = content,
        timestamp = timestamp,
        attachments = attachments.map { ChatAttachment(it.type, it.fileId) },
        reasoning = reasoning?.takeIf { it.isNotBlank() },
    )
