package com.zeitlerit.ncassistant.data.cache

import android.util.Log
import androidx.room.withTransaction
import com.zeitlerit.ncassistant.data.api.dto.CapabilitiesData
import com.zeitlerit.ncassistant.data.api.dto.ChatMessageDto
import com.zeitlerit.ncassistant.data.api.dto.ChatSessionDto
import com.zeitlerit.ncassistant.data.api.dto.TaskDto
import com.zeitlerit.ncassistant.data.api.dto.TaskTypesData
import com.zeitlerit.ncassistant.data.auth.CredentialStorage
import com.zeitlerit.ncassistant.data.auth.Credentials
import com.zeitlerit.ncassistant.di.AppJson
import com.zeitlerit.ncassistant.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** [OfflineCache] in the app's private storage. */
@Singleton
class RoomOfflineCache
    @Inject
    constructor(
        private val database: CacheDatabase,
        private val credentialStorage: CredentialStorage,
        @ApplicationScope private val scope: CoroutineScope,
    ) : OfflineCache {
        private val dao get() = database.dao()

        override fun current(): AccountCache = credentialStorage.load()?.let { RoomAccountCache(it.cacheKey) } ?: EmptyAccountCache

        override fun delete(credentials: Credentials) {
            scope.launch { guarded(Unit) { dao.deleteAccount(credentials.cacheKey) } }
        }

        override suspend fun retainOnly(credentials: Credentials?) =
            guarded(Unit) { (dao.accounts() - setOfNotNull(credentials?.cacheKey)).forEach { dao.deleteAccount(it) } }

        /** Not the password, so that a new login with the same account finds its data. */
        private val Credentials.cacheKey get() = "$username@$serverUrl"

        @Suppress("TooManyFunctions") // one pair per kind of data
        private inner class RoomAccountCache(
            private val account: String,
        ) : AccountCache {
            override suspend fun sessions() = read<ChatSessionDto>(SESSION)

            override suspend fun saveSessions(sessions: List<ChatSessionDto>) =
                write {
                    replace(SESSION, NO_PARENT, sessions.map { item(SESSION, NO_PARENT, it.id, it) })
                    val existing = sessions.map { it.id.toString() }.toSet()
                    (dao.parents(account, MESSAGE) - existing).forEach { dao.deleteGroup(account, MESSAGE, it) }
                }

            override suspend fun updateSession(
                id: Long,
                change: (ChatSessionDto) -> ChatSessionDto,
            ) = write {
                sessions().firstOrNull { it.id == id }?.let { dao.put(listOf(item(SESSION, NO_PARENT, id, change(it)))) }
            }

            override suspend fun messages(sessionId: Long) = read<ChatMessageDto>(MESSAGE, sessionId.toString())

            override suspend fun saveMessages(
                sessionId: Long,
                messages: List<ChatMessageDto>,
            ) = write { replace(MESSAGE, sessionId.toString(), messages.map { item(MESSAGE, sessionId.toString(), it.id, it) }) }

            override suspend fun saveMessage(message: ChatMessageDto) =
                write { dao.put(listOf(item(MESSAGE, message.sessionId.toString(), message.id, message))) }

            override suspend fun deleteMessage(id: Long) = write { dao.deleteItem(account, MESSAGE, id) }

            override suspend fun tasks(typeId: String) = read<TaskDto>(TASK, typeId)

            override suspend fun saveTasks(
                typeId: String,
                tasks: List<TaskDto>,
            ) = write { replace(TASK, typeId, tasks.map { item(TASK, typeId, it.id, it) }) }

            override suspend fun deleteTask(id: Long) = write { dao.deleteItem(account, TASK, id) }

            override suspend fun taskTypes() = read<TaskTypesData>(TASK_TYPES).firstOrNull()

            override suspend fun saveTaskTypes(types: TaskTypesData) = write { dao.put(listOf(item(TASK_TYPES, NO_PARENT, 0, types))) }

            override suspend fun capabilities() = read<CapabilitiesData>(CAPABILITIES).firstOrNull()

            override suspend fun saveCapabilities(capabilities: CapabilitiesData) =
                write { dao.put(listOf(item(CAPABILITIES, NO_PARENT, 0, capabilities))) }

            private suspend inline fun <reified T> read(
                kind: String,
                parent: String = NO_PARENT,
            ): List<T> = guarded(emptyList()) { dao.items(account, kind, parent).map { AppJson.decodeFromString<T>(it) } }

            /**
             * Runs in a transaction and only while the account is still signed in. A sign-out
             * removes the credentials first and the data after, so nothing can be left behind.
             */
            private suspend fun write(block: suspend () -> Unit) =
                guarded(Unit) {
                    database.withTransaction { if (credentialStorage.load()?.cacheKey == account) block() }
                }

            private suspend fun replace(
                kind: String,
                parent: String,
                items: List<CachedItem>,
            ) {
                dao.deleteGroup(account, kind, parent)
                dao.put(items)
            }

            private inline fun <reified T> item(
                kind: String,
                parent: String,
                id: Long,
                value: T,
            ) = CachedItem(account, kind, parent, id, AppJson.encodeToString(value))
        }

        private inline fun <T> guarded(
            fallback: T,
            block: () -> T,
        ): T =
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (
                // Disk full, damaged database, JSON of an older version: go on without the cache.
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Log.w("OfflineCache", "Cache access failed: ${e.javaClass.name}")
                fallback
            }

        private companion object {
            const val SESSION = "session"
            const val MESSAGE = "message"
            const val TASK = "task"
            const val TASK_TYPES = "task_types"
            const val CAPABILITIES = "capabilities"
            const val NO_PARENT = ""
        }
    }
