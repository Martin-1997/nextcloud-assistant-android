package com.zeitlerit.ncassistant.data.repository

import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.TestServer.Companion.ocs
import com.zeitlerit.ncassistant.data.api.ApiException
import com.zeitlerit.ncassistant.domain.TaskStatus
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TaskRepositoryTest {
    private val server = TestServer()
    private val repository = TaskRepository(server.api)

    @After
    fun tearDown() = server.close()

    private fun task(
        id: Long,
        status: String,
        output: String = "null",
        appId: String = "assistant",
    ) =
        """{"id":$id,"type":"core:text2text","status":"$status","userId":"u","appId":"$appId","input":{"input":"hi"},"output":$output,"customId":""}"""

    @Test
    fun `task types come back sorted for display`() =
        runBlocking {
            server.enqueue("GET /ocs/v2.php/apps/assistant/api/v1/task-types", TestServer.fixture("task_types.json"))
            val types = repository.taskTypes()
            assertEquals(types.sortedBy { it.priority }.map { it.priority }, types.map { it.priority })
            assertTrue(types.size > 5)
        }

    @Test
    fun `task types carry category and provider (assistant 3_x)`() =
        runBlocking {
            server.enqueue("GET /ocs/v2.php/apps/assistant/api/v1/task-types", TestServer.fixture("task_types.json"))
            val types = repository.taskTypes().associateBy { it.id }
            assertEquals("chat", types.getValue("chatty-llm").categoryId)
            assertEquals("Work with images", types.getValue("core:text2image").categoryName)
            assertEquals("Fake text2text summary task processing provider", types.getValue("core:text2text:summary").providerName)
        }

    @Test
    fun `notify state is read from the assistant API`() =
        runBlocking {
            server.enqueue(
                "GET /ocs/v2.php/apps/assistant/api/v1/task/5/notify",
                TestServer.ocs("""{"id":null,"ocp_task_id":null,"timestamp":null}"""),
            )
            server.enqueue(
                "GET /ocs/v2.php/apps/assistant/api/v1/task/5/notify",
                TestServer.ocs("""{"id":3,"ocp_task_id":5,"timestamp":1}"""),
            )
            assertEquals(false, repository.isNotifyRequested(5))
            assertEquals(true, repository.isNotifyRequested(5))
        }

    @Test
    fun `schedule posts type, input and app id`() =
        runBlocking {
            server.enqueue("POST /ocs/v2.php/taskprocessing/schedule", ocs("""{"task":${task(7, "STATUS_SCHEDULED")}}"""))

            val task = repository.schedule("core:text2text", mapOf("input" to JsonPrimitive("hi")))

            assertEquals(7L, task.id)
            assertEquals(TaskStatus.Scheduled, task.status)
            val body =
                Json
                    .parseToJsonElement(
                        server
                            .requestsTo("POST /ocs/v2.php/taskprocessing/schedule")
                            .single()
                            .body
                            .readUtf8(),
                    ).jsonObject
            assertEquals("core:text2text", body["type"]!!.jsonPrimitive.content)
            assertEquals("assistant", body["appId"]!!.jsonPrimitive.content)
            assertEquals("hi", body["input"]!!.jsonObject["input"]!!.jsonPrimitive.content)
        }

    @Test
    fun `observe polls until the task is finished`() =
        runBlocking {
            val route = "GET /ocs/v2.php/taskprocessing/task/7"
            server.enqueue(route, ocs("""{"task":${task(7, "STATUS_SCHEDULED")}}"""))
            server.enqueue(route, ocs("""{"task":${task(7, "STATUS_RUNNING")}}"""))
            server.enqueue(route, ocs("""{"task":${task(7, "STATUS_SUCCESSFUL", """{"output":"done"}""")}}"""))

            val states = repository.observe(7, intervalMillis = 1).toList()

            assertEquals(listOf(TaskStatus.Scheduled, TaskStatus.Running, TaskStatus.Successful), states.map { it.status })
            assertEquals(
                "done",
                states
                    .last()
                    .output["output"]!!
                    .jsonPrimitive.content,
            )
        }

    @Test
    fun `history is filtered to assistant tasks and sorted newest first`() =
        runBlocking {
            server.enqueue(
                "GET /ocs/v2.php/apps/assistant/api/v1/tasks",
                ocs(
                    """{"tasks":[${task(
                        1,
                        "STATUS_SUCCESSFUL",
                    )},${task(3, "STATUS_SUCCESSFUL")},${task(2, "STATUS_SUCCESSFUL", appId = "assistant:chatty-llm")}]}""",
                ),
            )

            val tasks = repository.tasks("core:text2text")

            assertEquals(listOf(3L, 1L), tasks.map { it.id })
            assertEquals(
                "core:text2text",
                server.requests
                    .single()
                    .requestUrl!!
                    .queryParameter("taskTypeId"),
            )
        }

    @Test
    fun `upload sends multipart data and returns the file id`() =
        runBlocking {
            server.enqueue("POST /ocs/v2.php/apps/assistant/api/v1/input-file", TestServer.fixture("input_file.json"))

            val id = repository.uploadInputFile("in.txt", "text/plain", "hello".toByteArray())

            assertEquals(161L, id)
            val request = server.requests.single()
            assertEquals("in.txt", request.requestUrl!!.queryParameter("filename"))
            assertTrue(request.getHeader("Content-Type")!!.startsWith("multipart/form-data"))
            val body = request.body.readUtf8()
            assertTrue(body.contains("name=\"data\"; filename=\"in.txt\""))
            assertTrue(body.contains("hello"))
        }

    @Test
    fun `parse file returns the extracted text`() =
        runBlocking {
            server.enqueue("POST /ocs/v2.php/apps/assistant/api/v1/parse-file", ocs("""{"parsedText":"hello\n"}"""))
            assertEquals("hello\n", repository.parseTextFromFile(161))
        }

    @Test
    fun `save and share output files`() =
        runBlocking {
            server.enqueue(
                "POST /ocs/v2.php/apps/assistant/api/v1/task/3/file/157/save",
                ocs("""{"fileId":162,"path":"/Assistant/x.png"}"""),
            )
            server.enqueue("POST /ocs/v2.php/apps/assistant/api/v1/task/3/file/157/share", ocs("""{"shareToken":"abc"}"""))
            assertEquals("/Assistant/x.png", repository.saveOutputFile(3, 157))
            assertEquals("abc", repository.shareOutputFile(3, 157))
        }

    @Test
    fun `cancel failure surfaces the server error message`() =
        runBlocking {
            server.enqueue(
                "POST /ocs/v2.php/taskprocessing/tasks/9/cancel",
                """{"ocs":{"meta":{"status":"failure","statuscode":404,"message":""},"data":{"message":"Task not found"}}}""",
                code = 404,
            )
            try {
                repository.cancel(9)
                fail("expected ApiException")
            } catch (e: ApiException) {
                assertEquals("Task not found", e.message)
                assertEquals(404, e.code)
            }
        }

    @Test
    fun `content disposition file names are parsed`() {
        assertEquals("3-157", parseContentDispositionFileName("attachment; filename=3-157"))
        assertEquals("a b.png", parseContentDispositionFileName("attachment; filename=\"a b.png\""))
        assertEquals("ä.png", parseContentDispositionFileName("attachment; filename*=UTF-8''%C3%A4.png"))
        assertNull(parseContentDispositionFileName(null))
    }

    @Test
    fun `an upload of unknown size is streamed chunked`() =
        runBlocking {
            server.enqueue("POST /ocs/v2.php/apps/assistant/api/v1/input-file", TestServer.fixture("input_file.json"))
            val content = ByteArray(300_000) { (it % 251).toByte() }
            var opened = 0

            val id =
                repository.uploadInputFile("big.bin", "application/octet-stream", size = null) {
                    opened++
                    content.inputStream()
                }

            assertEquals(161L, id)
            assertEquals(1, opened)
            val request = server.requests.single()
            assertEquals("chunked", request.getHeader("Transfer-Encoding"))
            val body = request.body.readByteArray()
            assertTrue(body.size > content.size)
            assertTrue("the file content is in the multipart body", body.indexOf(content) >= 0)
        }

    @Test
    fun `a download is handed over as a stream with its name and type`() =
        runBlocking {
            val content = ByteArray(200_000) { (it % 7).toByte() }
            server.enqueueRaw(
                "GET /ocs/v2.php/apps/assistant/api/v1/task/3/output-file/157/download",
                MockResponse()
                    .setHeader("Content-Type", "image/png")
                    .setHeader("Content-Disposition", "attachment; filename=\"result.png\"")
                    .setBody(Buffer().write(content)),
            )

            val (name, type, bytes) =
                repository.downloadOutputFile(3, 157) { Triple(it.fileName, it.mimeType, it.content.readBytes()) }

            assertEquals("result.png", name)
            assertEquals("image/png", type)
            assertTrue(content.contentEquals(bytes))
        }

    @Test
    fun `a failed download throws instead of handing over the error page`() =
        runBlocking {
            server.enqueue("GET /ocs/v2.php/apps/assistant/api/v1/task/3/output-file/157/download", """{"error":"Not found"}""", 404)
            try {
                repository.downloadOutputFile(3, 157) { fail("must not be called") }
                fail("expected an exception")
            } catch (e: ApiException) {
                assertEquals(404, e.code)
            }
        }
}

private fun ByteArray.indexOf(other: ByteArray): Int =
    (0..size - other.size).firstOrNull { start -> other.indices.all { this[start + it] == other[it] } } ?: -1
