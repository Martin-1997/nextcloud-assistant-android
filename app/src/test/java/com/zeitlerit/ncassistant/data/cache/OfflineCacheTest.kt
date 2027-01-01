package com.zeitlerit.ncassistant.data.cache

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.TestServer.Companion.ocs
import com.zeitlerit.ncassistant.UnconfinedMainRule
import com.zeitlerit.ncassistant.data.auth.AuthRepository
import com.zeitlerit.ncassistant.data.auth.Credentials
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.ChatRepository
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import com.zeitlerit.ncassistant.domain.Feature
import com.zeitlerit.ncassistant.domain.TaskStatus
import com.zeitlerit.ncassistant.fakes.FakeCredentialStore
import com.zeitlerit.ncassistant.fakes.FakeLocalFiles
import com.zeitlerit.ncassistant.fakes.FakeSsoAccountManager
import com.zeitlerit.ncassistant.fakes.FakeVoiceRecorder
import com.zeitlerit.ncassistant.ui.chat.ChatViewModel
import com.zeitlerit.ncassistant.ui.main.MainViewModel
import com.zeitlerit.ncassistant.ui.task.TaskViewModel
import com.zeitlerit.ncassistant.waitUntil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The repositories and view models with a real (in-memory) database, online and then without a server. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class OfflineCacheTest {
    @get:Rule
    val main = UnconfinedMainRule()

    private val alice = Credentials("https://cloud.example.com", "alice", "pw")
    private val bob = Credentials("https://cloud.example.com", "bob", "pw")

    private val server = TestServer()
    private val credentialStore = FakeCredentialStore().apply { save(alice) }
    private val database =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), CacheDatabase::class.java).build()
    private val cache = RoomOfflineCache(database, credentialStore, CoroutineScope(Dispatchers.Unconfined))
    private val auth = AuthRepository(credentialStore, FakeSsoAccountManager(), offlineCache = cache)

    private val chatRepository = ChatRepository(server.api, cache = cache) { 1_700_000_000 }
    private val taskRepository = TaskRepository(server.api, cache)
    private val viewModels = mutableListOf<ViewModel>()

    @After
    fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        server.close()
        database.close()
    }

    /** From now on every request fails to connect. */
    private fun goOffline() = server.close()

    private fun message(
        id: Long,
        role: String = "human",
        sessionId: Long = 5,
    ) = """{"id":$id,"session_id":$sessionId,"role":"$role","content":"Message $id","timestamp":1700000001,"attachments":[]}"""

    private fun serveChat() {
        server.always("GET $CHAT/sessions", """[{"id":5,"title":"Clouds","timestamp":2},{"id":4,"title":"Rain","timestamp":1}]""")
        server.always("GET $CHAT/messages", "[${message(1, "system")},${message(2)},${message(3, "assistant")}]")
        server.always("GET $CHAT/check_session", """{"messageTaskId":null,"titleTaskId":null,"sessionTitle":"Clouds"}""")
    }

    private fun chatViewModel() = ChatViewModel(chatRepository, CapabilitiesRepository(server.api, cache)).also { viewModels += it }

    @Test
    fun `offline the last conversation is shown read-only`() =
        runBlocking {
            serveChat()
            val online = chatViewModel()
            waitUntil { online.state.value.messages.size == 2 && !online.state.value.messagesLoading }
            assertFalse(online.state.value.offline)
            goOffline()

            val vm = chatViewModel()
            waitUntil { vm.state.value.offline && !vm.state.value.messagesLoading }

            val state = vm.state.value
            assertEquals(listOf("Clouds", "Rain"), state.sessions.map { it.title })
            assertEquals(listOf("Message 2", "Message 3"), state.messages.map { it.content })
            assertNull(state.error)
            vm.onInputChange("Hello")
            assertFalse(vm.state.value.canSend)
            vm.send()
            assertEquals("Hello", vm.state.value.input)
        }

    @Test
    fun `without saved conversations a network error is still an error`() =
        runBlocking {
            goOffline()
            val vm = chatViewModel()
            waitUntil { !vm.state.value.sessionsLoading }

            assertFalse(vm.state.value.offline)
            assertTrue(
                vm.state.value.error!!
                    .startsWith("Network error"),
            )
        }

    @Test
    fun `reconnecting refreshes the conversation and allows sending again`() =
        runBlocking {
            serveChat()
            chatRepository.sessions()
            chatRepository.messages(5)
            val dead = TestServer().apply { close() }
            // Same cache, but the first attempts go to a server that is down.
            val offlineOnly = ChatRepository(dead.api, cache = cache) { 1_700_000_000 }
            val vm = ChatViewModel(offlineOnly, CapabilitiesRepository(dead.api, cache)).also { viewModels += it }
            waitUntil { vm.state.value.offline }
            vm.reconnect()
            waitUntil { vm.state.value.offline && !vm.state.value.messagesLoading }
            assertEquals(2, vm.state.value.messages.size)

            val online = chatViewModel()
            waitUntil { online.state.value.messages.size == 2 && !online.state.value.messagesLoading }
            online.onInputChange("Hello")
            assertTrue(online.state.value.canSend)
        }

    @Test
    fun `changes made in the app are saved without loading everything again`() =
        runBlocking {
            serveChat()
            chatRepository.sessions()
            chatRepository.messages(5)
            server.enqueue("PUT $CHAT/new_message", message(6))
            server.enqueue("GET $CHAT/check_generation", message(7, "assistant"))
            server.enqueue("DELETE $CHAT/messages/2", "[]")
            server.enqueue("PUT $CHAT/sessions/4", "[]")

            chatRepository.sendMessage(5, "Message 6", firstHumanMessage = false)
            chatRepository.awaitAnswer(5, 77)
            chatRepository.renameSession(4, "Storm")

            assertEquals(listOf(2L, 3L, 6L, 7L), chatRepository.cachedMessages(5).map { it.id })
            assertEquals(listOf("Clouds", "Storm"), chatRepository.cachedSessions().map { it.title })
        }

    @Test
    fun `messages of a deleted conversation go with it`() =
        runBlocking {
            serveChat()
            chatRepository.sessions()
            chatRepository.messages(5)
            server.always("GET $CHAT/sessions", """[{"id":4,"title":"Rain","timestamp":1}]""")

            chatRepository.sessions()

            assertEquals(emptyList<Any>(), chatRepository.cachedMessages(5))
        }

    @Test
    fun `offline the app starts with the known task types, features and results`() =
        runBlocking {
            server.always("GET $ASSISTANT/task-types", TestServer.fixture("task_types.json"))
            server.always(
                "GET /ocs/v2.php/cloud/capabilities",
                ocs("""{"version":{"major":35},"capabilities":{"theming":{"color":"#00679e"},"assistant":{"version":"4.2.0"}}}"""),
            )
            server.always("GET $ASSISTANT/tasks", ocs("""{"tasks":[$TASK]}"""))
            CapabilitiesRepository(server.api, cache).refresh()
            taskRepository.taskTypes()
            taskRepository.tasks("core:text2text")
            goOffline()

            val capabilities = CapabilitiesRepository(server.api, cache)
            val mainViewModel = MainViewModel(taskRepository, auth, capabilities, server.api).also { viewModels += it }
            waitUntil {
                mainViewModel.state.value.taskTypes
                    .isNotEmpty() &&
                    capabilities.serverInfo.value != null
            }
            assertTrue(capabilities.serverInfo.value!!.supports(Feature.ChatMarkdown))
            assertEquals("#00679e", capabilities.colors.value?.primaryHex)

            val type =
                mainViewModel.state.value.taskTypes
                    .first { it.id == "core:text2text" }
            val vm = TaskViewModel(taskRepository, FakeLocalFiles(), FakeVoiceRecorder(), capabilities).also { viewModels += it }
            vm.bind(type)
            waitUntil { !vm.state.value.historyLoading }
            vm.open(
                vm.state.value.history
                    .single(),
            )
            assertEquals(
                TaskStatus.Successful,
                vm.state.value.currentTask
                    ?.status,
            )
            assertEquals(
                "\"A poem\"",
                vm.state.value.currentTask!!
                    .output["output"]
                    .toString(),
            )
        }

    @Test
    fun `signing out deletes the account's data and only that`() =
        runBlocking {
            serveChat()
            chatRepository.sessions()
            credentialStore.save(bob)
            chatRepository.sessions()

            auth.signOut()

            waitUntil { runBlocking { database.dao().accounts() } == listOf("alice@https://cloud.example.com") }
            // The remaining account is the active one now.
            assertEquals(listOf("Clouds", "Rain"), chatRepository.cachedSessions().map { it.title })
        }

    @Test
    fun `a response that arrives after the sign-out or for another account is not stored`() =
        runBlocking {
            val before = cache.current()
            credentialStore.clear()
            before.saveSessions(emptyList())
            before.saveCapabilities(CAPABILITIES)
            credentialStore.save(bob)
            before.saveCapabilities(CAPABILITIES)

            assertEquals(emptyList<String>(), database.dao().accounts())
        }

    @Test
    fun `data left by an interrupted sign-out is deleted at the next start`() =
        runBlocking {
            cache.current().saveCapabilities(CAPABILITIES)
            credentialStore.save(bob)
            cache.current().saveCapabilities(CAPABILITIES)

            // The inactive account is still signed in.
            cache.retainOnly(credentialStore.accounts())
            assertEquals(setOf(alice.accountId, bob.accountId), database.dao().accounts().toSet())

            cache.retainOnly(listOf(bob))
            assertEquals(listOf("bob@https://cloud.example.com"), database.dao().accounts())

            cache.retainOnly(emptyList())
            assertEquals(emptyList<String>(), database.dao().accounts())
        }

    @Test
    fun `an unreadable entry counts as not cached`() =
        runBlocking {
            database.dao().put(listOf(CachedItem("alice@https://cloud.example.com", "session", "", 1, "not json")))

            assertEquals(emptyList<Any>(), chatRepository.cachedSessions())
        }

    private companion object {
        const val CHAT = "/ocs/v2.php/apps/assistant/chat"
        const val ASSISTANT = "/ocs/v2.php/apps/assistant/api/v1"
        const val TASK =
            """{"id":7,"type":"core:text2text","status":"STATUS_SUCCESSFUL","appId":"assistant","input":{"input":"hi"},"output":{"output":"A poem"}}"""
        val CAPABILITIES =
            com.zeitlerit.ncassistant.data.api.dto.CapabilitiesData(
                com.zeitlerit.ncassistant.data.api.dto
                    .Capabilities(),
            )
    }
}
