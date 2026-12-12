package com.zeitlerit.ncassistant.ui.chat

import androidx.lifecycle.viewModelScope
import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.UnconfinedMainRule
import com.zeitlerit.ncassistant.data.repository.ChatRepository
import com.zeitlerit.ncassistant.domain.ChatRole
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

    private fun viewModel() = ChatViewModel(ChatRepository(server.api) { 1_700_000_000 }).also { viewModels += it }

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
            server.enqueue("PUT $chat/new_session", """{"session":{"id":5,"user_id":"u","title":null,"timestamp":1700000000}}""")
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
            server.enqueue("PUT $chat/new_session", """{"session":{"id":5,"user_id":"u","title":null,"timestamp":1700000000}}""")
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
            server.enqueue("PUT $chat/new_session", """{"session":{"id":5,"user_id":"u","title":null,"timestamp":1700000000}}""")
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

    @Test
    fun `deleting the active session starts a new conversation`() =
        runBlocking {
            server.enqueue("GET $chat/sessions", """[{"id":2,"title":"New","timestamp":2}]""")
            server.enqueue("GET $chat/messages", "[]")
            server.enqueue("GET $chat/check_session", """{"messageTaskId":null,"titleTaskId":null,"sessionTitle":"New"}""")
            server.enqueue("DELETE $chat/delete_session", "")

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
