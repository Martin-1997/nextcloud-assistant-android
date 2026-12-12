package com.zeitlerit.ncassistant.ui.chat

import androidx.lifecycle.viewModelScope
import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.UnconfinedMainRule
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.ChatRepository
import com.zeitlerit.ncassistant.domain.AppVersion
import com.zeitlerit.ncassistant.domain.ChatRole
import com.zeitlerit.ncassistant.domain.ServerInfo
import com.zeitlerit.ncassistant.waitUntil
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test

class ChatViewModelTest {
    @get:Rule
    val main = UnconfinedMainRule()

    private val server = TestServer()
    private val chat = "/ocs/v2.php/apps/assistant/chat"

    private val viewModels = mutableListOf<androidx.lifecycle.ViewModel>()

    @After
    fun tearDown() {
        // Stop in-flight polling before the server goes away.
        viewModels.forEach { it.viewModelScope.cancel() }
        server.close()
    }

    private fun viewModel(info: ServerInfo? = null) =
        ChatViewModel(
            ChatRepository(server.api) { 1_700_000_000 },
            CapabilitiesRepository(server.api).apply { update(info) },
        ).also { viewModels += it }

    private fun message(
        id: Long,
        role: String,
        content: String,
        sessionId: Long = 5,
    ) =
        """{"id":$id,"session_id":$sessionId,"role":"$role","content":"$content","timestamp":1700000001,"ocp_task_id":0,"sources":"[]","attachments":[]}"""

    @Test
    fun `sending the first message creates a session and shows the answer`() =
        runBlocking {
            server.enqueue("GET $chat/sessions", "[]")
            server.enqueue("POST $chat/sessions", """{"session":{"id":5,"user_id":"u","title":null,"timestamp":1700000000}}""")
            server.enqueue("PUT $chat/new_message", message(10, "human", "Hello"))
            server.enqueue("GET $chat/generate", """{"taskId":77}""")
            server.enqueue("GET $chat/check_generation", message(11, "assistant", "Hi, how can I help?"))

            val vm = viewModel()
            waitUntil { !vm.state.value.sessionsLoading }
            vm.onInputChange("Hello")
            vm.send()
            waitUntil { vm.state.value.messages.size == 2 && !vm.state.value.generating }

            val state = vm.state.value
            assertEquals(5L, state.activeSessionId)
            assertEquals(listOf(ChatRole.Human, ChatRole.Assistant), state.messages.map { it.role })
            assertEquals("Hi, how can I help?", state.messages.last().content)
            assertEquals("Hello", state.activeSession?.title)
            assertEquals("", state.input)
            assertEquals(
                "77",
                server
                    .requestsTo("GET $chat/check_generation")
                    .single()
                    .requestUrl!!
                    .queryParameter("taskId"),
            )
        }

    @Test
    fun `the most recent session is opened on start`() =
        runBlocking {
            server.enqueue("GET $chat/sessions", """[{"id":1,"title":"Old","timestamp":1},{"id":2,"title":"New","timestamp":2}]""")
            server.enqueue(
                "GET $chat/messages",
                "[${message(1, "system", "prompt", 2)},${message(2, "human", "Q", 2)},${message(3, "assistant", "A", 2)}]",
            )
            server.enqueue(
                "GET $chat/check_session",
                """{"messageTaskId":null,"titleTaskId":null,"sessionTitle":"New","sessionAgencyPendingActions":null}""",
            )

            val vm = viewModel()
            waitUntil { vm.state.value.messages.size == 2 }

            assertEquals(2L, vm.state.value.activeSessionId)
            assertEquals(
                listOf("Q", "A"),
                vm.state.value.messages
                    .map { it.content },
            )
        }

    @Test
    fun `a failed generation shows an error and keeps the session usable`() =
        runBlocking {
            server.enqueue("GET $chat/sessions", "[]")
            server.enqueue("POST $chat/sessions", """{"session":{"id":5,"user_id":"u","title":null,"timestamp":1700000000}}""")
            server.enqueue("PUT $chat/new_message", message(10, "human", "Hello"))
            server.enqueue("GET $chat/generate", """{"taskId":77}""")
            server.enqueue("GET $chat/check_generation", """{"error":"task_failed_or_canceled","task_status":4}""", code = 400)

            val vm = viewModel()
            waitUntil { !vm.state.value.sessionsLoading }
            vm.onInputChange("Hello")
            vm.send()
            waitUntil { vm.state.value.error != null }

            assertNotNull(vm.state.value.error)
            assertFalse(vm.state.value.generating)
            assertEquals(1, vm.state.value.messages.size)
        }

    @Test
    fun `leaving a conversation while it is generating cancels it and unlocks sending`() =
        runBlocking {
            server.enqueue("GET $chat/sessions", "[]")
            server.enqueue("POST $chat/sessions", """{"session":{"id":5,"user_id":"u","title":null,"timestamp":1700000000}}""")
            server.enqueue("PUT $chat/new_message", message(10, "human", "Hello"))
            server.enqueue("GET $chat/generate", """{"taskId":77}""")
            server.always("GET $chat/check_generation", """{"task_status":1,"slow_pickup":false}""", code = 417)

            val vm = viewModel()
            waitUntil { !vm.state.value.sessionsLoading }
            vm.onInputChange("Hello")
            vm.send()
            waitUntil { server.requestsTo("GET $chat/check_generation").isNotEmpty() }
            vm.newConversation()
            vm.onInputChange("Next")

            val state = vm.state.value
            assertFalse(state.generating)
            assertEquals(emptyList<Any>(), state.messages)
            assertEquals(true, state.canSend)
        }

    @Test
    fun `a failed regenerate keeps the previous answer`() =
        runBlocking {
            server.enqueue("GET $chat/sessions", """[{"id":2,"title":"New","timestamp":2}]""")
            server.enqueue("GET $chat/messages", "[${message(2, "human", "Q", 2)},${message(3, "assistant", "A", 2)}]")
            server.enqueue(
                "GET $chat/check_session",
                """{"messageTaskId":null,"titleTaskId":null,"sessionTitle":"New","sessionAgencyPendingActions":null}""",
            )
            server.enqueue("GET $chat/regenerate", """{"error":"boom"}""", code = 500)

            val vm = viewModel()
            waitUntil { vm.state.value.messages.size == 2 }
            vm.regenerate(
                vm.state.value.messages
                    .last(),
            )
            waitUntil { vm.state.value.error != null }

            assertEquals(
                listOf("Q", "A"),
                vm.state.value.messages
                    .map { it.content },
            )
            assertFalse(vm.state.value.generating)
        }

    private val nc33 = ServerInfo(33, AppVersion(3, 5, 2))
    private val nc35 = ServerInfo(35, AppVersion(4, 2, 0))

    private fun enqueueRunningAnswer() {
        server.enqueue("GET $chat/sessions", "[]")
        server.enqueue("POST $chat/sessions", """{"session":{"id":5,"user_id":"u","title":null,"timestamp":1700000000}}""")
        server.enqueue("PUT $chat/new_message", message(10, "human", "Hello"))
        server.enqueue("GET $chat/generate", """{"taskId":77}""")
        server.always(
            "GET $chat/check_generation",
            """{"task_status":2,"slow_pickup":false,"task_output":{"output":"Hel"}}""",
            code = 417,
        )
    }

    @Test
    fun `on Assistant 4_2 the partial answer streams in and generation can be stopped`() =
        runBlocking {
            enqueueRunningAnswer()
            server.enqueue("POST /ocs/v2.php/taskprocessing/tasks/77/cancel", TestServer.ocs("{}"))
            val vm = viewModel(nc35)
            waitUntil {
                !vm.state.value.sessionsLoading &&
                    vm.state.value.features
                        .isNotEmpty()
            }
            vm.onInputChange("Hello")
            vm.send()
            waitUntil { vm.state.value.partialAnswer == "Hel" }
            assertEquals(77L, vm.state.value.generationTaskId)

            vm.cancelGeneration()
            waitUntil { server.requestsTo("POST /ocs/v2.php/taskprocessing/tasks/77/cancel").isNotEmpty() }
            assertFalse(vm.state.value.generating)
            assertEquals(null, vm.state.value.partialAnswer)
        }

    @Test
    fun `on Assistant 3_5 there is no streaming and no stop`() =
        runBlocking {
            enqueueRunningAnswer()
            val vm = viewModel(nc33)
            waitUntil {
                !vm.state.value.sessionsLoading &&
                    vm.state.value.features
                        .isNotEmpty()
            }
            vm.onInputChange("Hello")
            vm.send()
            waitUntil { server.requestsTo("GET $chat/check_generation").size >= 2 }

            assertEquals(null, vm.state.value.partialAnswer)
            vm.cancelGeneration()
            assertEquals(true, vm.state.value.generating)
            assertEquals(emptyList<Any>(), server.requestsTo("POST /ocs/v2.php/taskprocessing/tasks/77/cancel"))
        }

    @Test
    fun `bulk deletion is only offered on Assistant 4_1 and later`() =
        runBlocking {
            server.always("GET $chat/sessions", """[{"id":1,"title":"A","timestamp":1},{"id":2,"title":"B","timestamp":2}]""")
            server.always("GET $chat/messages", "[]")
            server.always("GET $chat/check_session", """{"messageTaskId":null,"titleTaskId":null,"sessionTitle":"B"}""")
            server.enqueue("DELETE $chat/sessions", "[]")

            val old = viewModel(nc33)
            waitUntil {
                old.state.value.sessions.size == 2 &&
                    old.state.value.features
                        .isNotEmpty()
            }
            old.toggleSessionSelection(
                old.state.value.sessions
                    .first(),
            )
            assertEquals(emptySet<Long>(), old.state.value.selectedSessionIds)

            val vm = viewModel(nc35)
            waitUntil {
                vm.state.value.sessions.size == 2 &&
                    vm.state.value.features
                        .isNotEmpty()
            }
            vm.state.value.sessions
                .forEach(vm::toggleSessionSelection)
            vm.deleteSelectedSessions()
            waitUntil {
                vm.state.value.sessions
                    .isEmpty()
            }
            val body =
                server
                    .requestsTo("DELETE $chat/sessions")
                    .single()
                    .body
                    .readUtf8()
            assertEquals("""{"sessionIds":[2,1]}""", body)
        }

    @Test
    fun `deleting the active session starts a new conversation`() =
        runBlocking {
            server.enqueue("GET $chat/sessions", """[{"id":2,"title":"New","timestamp":2}]""")
            server.enqueue("GET $chat/messages", "[]")
            server.enqueue("GET $chat/check_session", """{"messageTaskId":null,"titleTaskId":null,"sessionTitle":"New"}""")
            server.enqueue("DELETE $chat/sessions/2", "")

            val vm = viewModel()
            waitUntil { vm.state.value.activeSessionId == 2L && !vm.state.value.messagesLoading }
            vm.deleteSession(
                vm.state.value.sessions
                    .single(),
            )
            waitUntil {
                vm.state.value.sessions
                    .isEmpty()
            }

            assertEquals(null, vm.state.value.activeSessionId)
        }
}
