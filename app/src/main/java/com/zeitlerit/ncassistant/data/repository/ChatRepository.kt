package com.zeitlerit.ncassistant.data.repository

import com.zeitlerit.ncassistant.data.api.ApiException
import com.zeitlerit.ncassistant.data.api.AssistantApi
import com.zeitlerit.ncassistant.data.api.dto.ChatAttachmentDto
import com.zeitlerit.ncassistant.data.api.dto.ChatMessageDto
import com.zeitlerit.ncassistant.data.api.dto.ChatSessionDto
import com.zeitlerit.ncassistant.data.api.dto.DeleteSessionsRequest
import com.zeitlerit.ncassistant.data.api.dto.GenerationProgressDto
import com.zeitlerit.ncassistant.data.api.dto.NewMessageRequest
import com.zeitlerit.ncassistant.data.api.dto.NewSessionRequest
import com.zeitlerit.ncassistant.data.api.dto.SessionCheckDto
import com.zeitlerit.ncassistant.data.api.dto.UpdateSessionRequest
import com.zeitlerit.ncassistant.data.api.extractServerError
import com.zeitlerit.ncassistant.data.api.requireSuccess
import com.zeitlerit.ncassistant.data.cache.OfflineCache
import com.zeitlerit.ncassistant.di.AppJson
import com.zeitlerit.ncassistant.domain.ChatAttachment
import com.zeitlerit.ncassistant.domain.ChatMessage
import com.zeitlerit.ncassistant.domain.ChatRole
import com.zeitlerit.ncassistant.domain.ChatSession
import com.zeitlerit.ncassistant.domain.PendingAgencyActions
import com.zeitlerit.ncassistant.domain.textOrNull
import com.zeitlerit.ncassistant.domain.toDomain
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject
import javax.inject.Singleton

/** Result of waiting for a generated chat answer. */
data class GeneratedAnswer(
    val message: ChatMessage,
    val pendingActions: PendingAgencyActions,
)

/** While an answer is being generated: the partial text (streaming) and the queue position. */
data class GenerationProgress(
    val partialText: String? = null,
    val queuePosition: Int? = null,
)

/** State of a session as reported by the server (running tasks, pending agent actions). */
data class SessionState(
    val messageTaskId: Long?,
    val titleTaskId: Long?,
    val title: String?,
    val pendingActions: PendingAgencyActions,
)

/**
 * "Chat with AI": sessions and messages are stored by the Assistant app; an
 * answer is produced by a TaskProcessing task that is started with
 * [generate]/[regenerate] and then polled with [awaitAnswer].
 */
@Singleton
class ChatRepository
    @Inject
    constructor(
        private val api: AssistantApi,
        private val foreground: AppForeground = AppForeground.Always,
        private val cache: OfflineCache = OfflineCache.None,
        private val clock: Clock,
    ) {
        suspend fun sessions(): List<ChatSession> {
            val account = cache.current()
            val sessions = api.chatSessions()
            account.saveSessions(sessions)
            return sessions.toSessionList()
        }

        /** The conversations as of the last successful [sessions]; empty if there was none. */
        suspend fun cachedSessions(): List<ChatSession> = cache.current().sessions().toSessionList()

        private fun List<ChatSessionDto>.toSessionList() = map { it.toDomain() }.sortedByDescending { it.timestamp ?: 0 }

        suspend fun createSession(title: String? = null): ChatSession =
            api.newChatSession(NewSessionRequest(clock.nowSeconds(), title)).session.toDomain()

        suspend fun renameSession(
            sessionId: Long,
            title: String,
        ) {
            val account = cache.current()
            api.updateChatSession(sessionId, UpdateSessionRequest(title = title)).requireSuccess()
            account.updateSession(sessionId) { it.copy(title = title) }
        }

        /** Memories: include (or stop including) this session's insights in all future conversations. */
        suspend fun setRemembered(
            sessionId: Long,
            remembered: Boolean,
        ) {
            val account = cache.current()
            api.updateChatSession(sessionId, UpdateSessionRequest(isRemembered = remembered)).requireSuccess()
            account.updateSession(sessionId) { it.copy(isRemembered = remembered) }
        }

        /** Stops generating an answer (Assistant 4.1+ offers this in the web UI). */
        suspend fun cancelGeneration(taskId: Long) {
            api.cancelTask(taskId).requireSuccess()
        }

        /** Deletes several conversations in one request (Assistant 4.1+). */
        suspend fun deleteSessions(sessionIds: List<Long>) {
            api.deleteChatSessions(DeleteSessionsRequest(sessionIds)).requireSuccess()
        }

        private suspend fun progressOf(
            taskId: Long,
            raw: String?,
            withQueuePosition: Boolean,
        ): GenerationProgress {
            val dto = raw?.let { runCatching { AppJson.decodeFromString<GenerationProgressDto>(it) }.getOrNull() }
            val partial = (dto?.taskOutput as? JsonObject)?.get("output")?.textOrNull()?.takeIf { it.isNotBlank() }
            val position =
                if (withQueuePosition && dto?.taskStatus == TASK_STATUS_SCHEDULED) {
                    runCatching { api.taskQueuePosition(taskId).ocs.data }.getOrNull()
                } else {
                    null
                }
            return GenerationProgress(partial, position)
        }

        /** Whether the Context Agent can act on the user's behalf (enables tool suggestions). */
        suspend fun agencyAvailable(): Boolean =
            AGENCY_TASK_TYPE in
                api
                    .coreTaskTypes()
                    .ocs.data.types

        suspend fun deleteSession(sessionId: Long) {
            api.deleteChatSession(sessionId).requireSuccess()
        }

        /** Messages oldest first, without the hidden system prompt. */
        suspend fun messages(sessionId: Long): List<ChatMessage> {
            val account = cache.current()
            val all = mutableListOf<ChatMessageDto>()
            var cursor = 0
            while (true) {
                val page = api.chatMessages(sessionId, PAGE_SIZE, cursor)
                all += page
                if (page.size < PAGE_SIZE) break
                cursor += page.size
            }
            account.saveMessages(sessionId, all)
            return all.toMessageList()
        }

        /** The messages as of the last time they were loaded or changed in the app; empty if never. */
        suspend fun cachedMessages(sessionId: Long): List<ChatMessage> = cache.current().messages(sessionId).toMessageList()

        private fun List<ChatMessageDto>.toMessageList() = map { it.toDomain() }.filter { it.role != ChatRole.System }.sortedBy { it.id }

        suspend fun sendMessage(
            sessionId: Long,
            content: String,
            firstHumanMessage: Boolean,
            attachments: List<ChatAttachment> = emptyList(),
        ): ChatMessage {
            val account = cache.current()
            val message =
                api.newChatMessage(
                    NewMessageRequest(
                        sessionId = sessionId,
                        role = ChatRole.Human.serverValue,
                        content = content,
                        timestamp = clock.nowSeconds(),
                        attachments = attachments.map { ChatAttachmentDto(it.type, it.fileId) }.ifEmpty { null },
                        firstHumanMessage = firstHumanMessage,
                    ),
                )
            account.saveMessage(message)
            return message.toDomain()
        }

        suspend fun deleteMessage(
            sessionId: Long,
            messageId: Long,
        ) {
            val account = cache.current()
            api.deleteChatMessage(messageId, sessionId).requireSuccess()
            account.deleteMessage(messageId)
        }

        /** Starts generating an answer. [agencyConfirm]: true/false to accept/reject pending agent actions. */
        suspend fun generate(
            sessionId: Long,
            agencyConfirm: Boolean? = null,
        ): Long = api.generateChatResponse(sessionId, agencyConfirm?.let { if (it) 1 else 0 }).taskId

        /** Deletes the given assistant message server-side and generates a new one. */
        suspend fun regenerate(
            sessionId: Long,
            messageId: Long,
        ): Long {
            val account = cache.current()
            val taskId = api.regenerateChatResponse(sessionId, messageId).taskId
            account.deleteMessage(messageId)
            return taskId
        }

        /**
         * Polls until the answer for [taskId] is stored, failing on task failure.
         * [onProgress] receives the partial output while the task runs and, if
         * [withQueuePosition] (NC 35+), the queue position while it waits.
         * Polls back off while neither changes and pause while the app is in the background.
         */
        suspend fun awaitAnswer(
            sessionId: Long,
            taskId: Long,
            intervalMillis: Long = POLL_INTERVAL_MS,
            withQueuePosition: Boolean = false,
            onProgress: (GenerationProgress) -> Unit = {},
        ): GeneratedAnswer {
            val account = cache.current()
            val pollDelay = PollDelay(intervalMillis)
            while (true) {
                val response = api.checkChatGeneration(taskId, sessionId)
                val body = response.body()
                if (response.isSuccessful && body != null) {
                    account.saveMessage(body)
                    return GeneratedAnswer(body.toDomain(), PendingAgencyActions.from(body.sessionAgencyPendingActions))
                }
                if (response.code() != HTTP_EXPECTATION_FAILED) {
                    val raw = response.errorBody()?.string()
                    val message = raw?.let(::userFacingError) ?: errorText(raw?.let(::extractServerError))
                    throw ApiException(message, response.code())
                }
                val progress = progressOf(taskId, response.errorBody()?.string(), withQueuePosition)
                onProgress(progress)
                foreground.awaitNextPoll(pollDelay, progress)
            }
        }

        suspend fun sessionState(sessionId: Long): SessionState = api.checkChatSession(sessionId).toState()

        /** Generates a title for the session and returns it (also stored server-side). */
        suspend fun generateTitle(
            sessionId: Long,
            intervalMillis: Long = POLL_INTERVAL_MS,
        ): String {
            val taskId = api.generateChatTitle(sessionId).taskId
            return awaitTitle(sessionId, taskId, intervalMillis)
        }

        suspend fun awaitTitle(
            sessionId: Long,
            taskId: Long,
            intervalMillis: Long = POLL_INTERVAL_MS,
        ): String {
            val pollDelay = PollDelay(intervalMillis)
            while (true) {
                val response = api.checkChatTitleGeneration(taskId, sessionId)
                val body = response.body()
                if (response.isSuccessful && body != null) return body.result
                if (response.code() != HTTP_EXPECTATION_FAILED) {
                    throw ApiException(errorText(response.errorBody()?.string()?.let(::extractServerError)), response.code())
                }
                foreground.awaitNextPoll(pollDelay, null)
            }
        }

        private fun errorText(serverError: String?): String =
            when (serverError) {
                null, "unknown_error" -> "The assistant could not generate an answer"
                "task_failed_or_canceled" -> "Generating the answer failed or was cancelled"
                "task_not_found" -> "The generation task no longer exists"
                else -> serverError
            }

        private fun SessionCheckDto.toState() =
            SessionState(
                messageTaskId = messageTaskId,
                titleTaskId = titleTaskId,
                title = sessionTitle,
                pendingActions = PendingAgencyActions.from(sessionAgencyPendingActions),
            )

        companion object {
            const val AGENCY_TASK_TYPE = "core:contextagent:interaction"
            const val TASK_STATUS_SCHEDULED = 1
            const val PAGE_SIZE = 50
            const val POLL_INTERVAL_MS = 2_000L
            private const val HTTP_EXPECTATION_FAILED = 417
        }
    }

/** Injected so tests can control timestamps. */
fun interface Clock {
    fun nowSeconds(): Long
}

/** Newer Assistant versions add a displayable `userFacingErrorMessage` to failed-generation responses. */
internal fun userFacingError(raw: String): String? =
    runCatching {
        (
            com.zeitlerit.ncassistant.di.AppJson
                .parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
        )?.get("userFacingErrorMessage")
            ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            ?.takeIf { it.isNotBlank() }
    }.getOrNull()
