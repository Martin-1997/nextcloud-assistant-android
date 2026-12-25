package com.zeitlerit.ncassistant.data.cache

import com.zeitlerit.ncassistant.data.api.dto.CapabilitiesData
import com.zeitlerit.ncassistant.data.api.dto.ChatMessageDto
import com.zeitlerit.ncassistant.data.api.dto.ChatSessionDto
import com.zeitlerit.ncassistant.data.api.dto.TaskDto
import com.zeitlerit.ncassistant.data.api.dto.TaskTypesData
import com.zeitlerit.ncassistant.data.auth.Credentials

/** The last known server data of the signed-in account, to show something at once and when offline. */
interface OfflineCache {
    /**
     * The cache of the account signed in right now. Get it before a request, so
     * that a response arriving after a sign-out or account change isn't stored.
     */
    fun current(): AccountCache

    /** Deletes everything stored for the account (sign-out). Returns at once. */
    fun delete(credentials: Credentials)

    /** Deletes data of accounts other than [credentials], e.g. if the app was killed during [delete]. */
    suspend fun retainOnly(credentials: Credentials?)

    companion object {
        /** Stores nothing: for tests that don't care. */
        val None =
            object : OfflineCache {
                override fun current(): AccountCache = EmptyAccountCache

                override fun delete(credentials: Credentials) = Unit

                override suspend fun retainOnly(credentials: Credentials?) = Unit
            }
    }
}

/**
 * Cached server data of one account. Never throws: a broken cache must not break
 * the app, so failed reads return nothing and failed writes are skipped.
 */
interface AccountCache {
    suspend fun sessions(): List<ChatSessionDto>

    /** Replaces the list; messages of conversations that no longer exist are deleted. */
    suspend fun saveSessions(sessions: List<ChatSessionDto>)

    suspend fun updateSession(
        id: Long,
        change: (ChatSessionDto) -> ChatSessionDto,
    )

    suspend fun messages(sessionId: Long): List<ChatMessageDto>

    suspend fun saveMessages(
        sessionId: Long,
        messages: List<ChatMessageDto>,
    )

    /** Adds or replaces one message. */
    suspend fun saveMessage(message: ChatMessageDto)

    suspend fun deleteMessage(id: Long)

    suspend fun tasks(typeId: String): List<TaskDto>

    suspend fun saveTasks(
        typeId: String,
        tasks: List<TaskDto>,
    )

    suspend fun deleteTask(id: Long)

    suspend fun taskTypes(): TaskTypesData?

    suspend fun saveTaskTypes(types: TaskTypesData)

    suspend fun capabilities(): CapabilitiesData?

    suspend fun saveCapabilities(capabilities: CapabilitiesData)
}

/** Nobody is signed in, or caching is off. */
internal object EmptyAccountCache : AccountCache {
    override suspend fun sessions() = emptyList<ChatSessionDto>()

    override suspend fun saveSessions(sessions: List<ChatSessionDto>) = Unit

    override suspend fun updateSession(
        id: Long,
        change: (ChatSessionDto) -> ChatSessionDto,
    ) = Unit

    override suspend fun messages(sessionId: Long) = emptyList<ChatMessageDto>()

    override suspend fun saveMessages(
        sessionId: Long,
        messages: List<ChatMessageDto>,
    ) = Unit

    override suspend fun saveMessage(message: ChatMessageDto) = Unit

    override suspend fun deleteMessage(id: Long) = Unit

    override suspend fun tasks(typeId: String) = emptyList<TaskDto>()

    override suspend fun saveTasks(
        typeId: String,
        tasks: List<TaskDto>,
    ) = Unit

    override suspend fun deleteTask(id: Long) = Unit

    override suspend fun taskTypes(): TaskTypesData? = null

    override suspend fun saveTaskTypes(types: TaskTypesData) = Unit

    override suspend fun capabilities(): CapabilitiesData? = null

    override suspend fun saveCapabilities(capabilities: CapabilitiesData) = Unit
}
