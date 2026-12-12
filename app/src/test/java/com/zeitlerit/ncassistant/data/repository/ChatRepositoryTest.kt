package com.zeitlerit.ncassistant.data.repository

import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.data.api.ApiException
import com.zeitlerit.ncassistant.domain.ChatRole
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ChatRepositoryTest {
    private val server = TestServer()
    private val repository = ChatRepository(server.api) { 1_700_000_000 }

    @After
    fun tearDown() = server.close()

    private val chat = "/ocs/v2.php/apps/assistant/chat"

    private fun message(
        id: Long,
        role: String,
        content: String,
    ) =
        """{"id":$id,"session_id":1,"role":"$role","content":"$content","timestamp":1700000001,"ocp_task_id":0,"sources":"[]","attachments":[]}"""

    @Test
    fun `sessions are parsed from the real server format`() =
        runBlocking {
            server.enqueue("GET $chat/sessions", TestServer.fixture("chat_sessions.json"))
            val sessions = repository.sessions()
            assertEquals(1L, sessions.single().id)
            assertTrue(sessions.single().title!!.isNotBlank())
            assertEquals(1_700_000_000L, sessions.single().timestamp)
        }

    @Test
    fun `create session sends the timestamp`() =
        runBlocking {
            server.enqueue(
                "POST $chat/sessions",
                """{"session":{"id":5,"user_id":"u","title":null,"timestamp":1700000000,"agency_conversation_token":null,"agency_pending_actions":null}}""",
            )
            val session = repository.createSession()
            assertEquals(5L, session.id)
            val body =
                Json
                    .parseToJsonElement(
                        server.requests
                            .single()
                            .body
                            .readUtf8(),
                    ).jsonObject
            assertEquals("1700000000", body["timestamp"]!!.jsonPrimitive.content)
        }

    @Test
    fun `remembering a session updates it via the RESTful route`() =
        runBlocking {
            server.enqueue("PUT $chat/sessions/7", "[]")
            repository.setRemembered(7, true)
            val body =
                Json
                    .parseToJsonElement(
                        server.requests
                            .single()
                            .body
                            .readUtf8(),
                    ).jsonObject
            assertEquals("true", body["is_remembered"]!!.jsonPrimitive.content)
            assertEquals(null, body["title"])
        }

    @Test
    fun `remembered sessions expose their summary`() =
        runBlocking {
            server.enqueue(
                "GET $chat/sessions",
                """[{"id":1,"title":"T","timestamp":1,"summary":"Likes hiking","is_remembered":true,"is_summary_up_to_date":true}]""",
            )
            val session = repository.sessions().single()
            assertEquals(true, session.isRemembered)
            assertEquals("Likes hiking", session.summary)
        }

    @Test
    fun `the context agent is detected from the core task types`() =
        runBlocking {
            server.enqueue(
                "GET /ocs/v2.php/taskprocessing/tasktypes",
                TestServer.ocs("""{"types":{"core:text2text":{},"core:contextagent:interaction":{}}}"""),
            )
            server.enqueue("GET /ocs/v2.php/taskprocessing/tasktypes", TestServer.ocs("""{"types":{"core:text2text":{}}}"""))
            assertEquals(true, repository.agencyAvailable())
            assertEquals(false, repository.agencyAvailable())
        }

    @Test
    fun `messages are paged and the system prompt is hidden`() =
        runBlocking {
            val firstPage =
                (1..ChatRepository.PAGE_SIZE).joinToString(",", "[", "]") {
                    message(
                        it.toLong(),
                        if (it ==
                            1
                        ) {
                            "system"
                        } else {
                            "human"
                        },
                        "m$it",
                    )
                }
            server.enqueue("GET $chat/messages", firstPage)
            server.enqueue("GET $chat/messages", "[${message(100, "assistant", "last")}]")

            val messages = repository.messages(1)

            assertEquals(ChatRepository.PAGE_SIZE, messages.size)
            assertFalse(messages.any { it.role == ChatRole.System })
            assertEquals("last", messages.last().content)
            assertEquals(listOf("0", "50"), server.requestsTo("GET $chat/messages").map { it.requestUrl!!.queryParameter("cursor") })
        }

    @Test
    fun `send message marks the first human message`() =
        runBlocking {
            server.enqueue("PUT $chat/new_message", message(2, "human", "Hi"))
            val sent = repository.sendMessage(1, "Hi", firstHumanMessage = true)
            assertEquals(ChatRole.Human, sent.role)
            val body =
                Json
                    .parseToJsonElement(
                        server.requests
                            .single()
                            .body
                            .readUtf8(),
                    ).jsonObject
            assertEquals("human", body["role"]!!.jsonPrimitive.content)
            assertEquals("true", body["firstHumanMessage"]!!.jsonPrimitive.content)
            assertEquals("1700000000", body["timestamp"]!!.jsonPrimitive.content)
        }

    @Test
    fun `awaitAnswer keeps polling while the server answers 417`() =
        runBlocking {
            server.enqueue("GET $chat/check_generation", """{"task_status":1,"slow_pickup":false}""", code = 417)
            server.enqueue("GET $chat/check_generation", """{"task_status":2,"slow_pickup":false}""", code = 417)
            server.enqueue(
                "GET $chat/check_generation",
                """{"id":3,"session_id":1,"role":"assistant","content":"Answer","timestamp":1,"ocp_task_id":1,"sources":"[]","attachments":[],"sessionAgencyPendingActions":null}""",
            )

            val answer = repository.awaitAnswer(1, 1, intervalMillis = 1)

            assertEquals("Answer", answer.message.content)
            assertTrue(answer.pendingActions.isEmpty)
            assertEquals(3, server.requests.size)
        }

    @Test
    fun `awaitAnswer exposes pending agency actions`() =
        runBlocking {
            server.enqueue(
                "GET $chat/check_generation",
                """{"id":3,"session_id":1,"role":"assistant","content":"Shall I?","timestamp":1,"ocp_task_id":1,"sources":"[]","attachments":[],
                   "sessionAgencyPendingActions":[{"name":"Send an email","args":{"to":"bob@example.com"}}]}""",
            )
            val answer = repository.awaitAnswer(1, 1, intervalMillis = 1)
            assertEquals(listOf("Send an email (to: bob@example.com)"), answer.pendingActions.actions)
        }

    @Test
    fun `awaitAnswer fails when the task failed`() =
        runBlocking {
            server.enqueue("GET $chat/check_generation", """{"error":"task_failed_or_canceled","task_status":4}""", code = 400)
            try {
                repository.awaitAnswer(1, 1, intervalMillis = 1)
                fail("expected ApiException")
            } catch (e: ApiException) {
                assertEquals("Generating the answer failed or was cancelled", e.message)
            }
        }

    @Test
    fun `awaitAnswer shows the user facing error message when the server sends one`() =
        runBlocking {
            server.enqueue(
                "GET $chat/check_generation",
                """{"error":"task_failed_or_canceled","task_status":4,"userFacingErrorMessage":"The model is overloaded"}""",
                code = 400,
            )
            try {
                repository.awaitAnswer(1, 1, intervalMillis = 1)
                fail("expected ApiException")
            } catch (e: ApiException) {
                assertEquals("The model is overloaded", e.message)
            }
        }

    @Test
    fun `attachments use the server's file_id key`() =
        runBlocking {
            server.enqueue(
                "GET $chat/check_generation",
                """{"id":3,"session_id":1,"role":"assistant","content":"","timestamp":1,"ocp_task_id":1,"sources":"[]",
                   "attachments":[{"type":"Audio","file_id":42,"remote_audio_id":"x"}],"sessionAgencyPendingActions":null}""",
            )
            val answer = repository.awaitAnswer(1, 1, intervalMillis = 1)
            assertEquals(3L, answer.message.id)
        }

    @Test
    fun `generate passes the agency confirmation`() =
        runBlocking {
            server.always("GET $chat/generate", """{"taskId":42}""")
            assertEquals(42L, repository.generate(1))
            assertEquals(42L, repository.generate(1, agencyConfirm = true))
            val urls = server.requests.map { it.requestUrl!! }
            assertEquals(null, urls[0].queryParameter("agencyConfirm"))
            assertEquals("1", urls[1].queryParameter("agencyConfirm"))
        }

    @Test
    fun `generateTitle polls the title task`() =
        runBlocking {
            server.enqueue("GET $chat/generate_title", """{"taskId":8}""")
            server.enqueue("GET $chat/check_title_generation", """{"task_status":1}""", code = 417)
            server.enqueue("GET $chat/check_title_generation", """{"result":"A nice title"}""")
            assertEquals("A nice title", repository.generateTitle(1, intervalMillis = 1))
        }

    @Test
    fun `session state reports running tasks`() =
        runBlocking {
            server.enqueue(
                "GET $chat/check_session",
                """{"messageTaskId":9,"titleTaskId":null,"sessionTitle":"T","sessionAgencyPendingActions":null}""",
            )
            val state = repository.sessionState(1)
            assertEquals(9L, state.messageTaskId)
            assertEquals("T", state.title)
        }
}
