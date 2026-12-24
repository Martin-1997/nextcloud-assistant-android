package com.zeitlerit.ncassistant.live

import com.zeitlerit.ncassistant.data.api.AssistantApi
import com.zeitlerit.ncassistant.data.auth.CredentialStorage
import com.zeitlerit.ncassistant.data.auth.Credentials
import com.zeitlerit.ncassistant.data.network.AuthInterceptor
import com.zeitlerit.ncassistant.data.network.SsoNetworkClient
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.ChatRepository
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import com.zeitlerit.ncassistant.di.PLACEHOLDER_BASE_URL
import com.zeitlerit.ncassistant.di.buildRetrofit
import com.zeitlerit.ncassistant.domain.Feature
import com.zeitlerit.ncassistant.domain.FieldValue
import com.zeitlerit.ncassistant.domain.SupportWindow
import com.zeitlerit.ncassistant.domain.TaskForm
import com.zeitlerit.ncassistant.domain.TaskStatus
import com.zeitlerit.ncassistant.domain.fileIds
import com.zeitlerit.ncassistant.domain.textOrNull
import com.zeitlerit.ncassistant.fakes.FakeCredentialStore
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.util.Base64

/**
 * End-to-end tests of the whole network stack (AuthInterceptor, Retrofit,
 * DTOs, repositories) against a real Nextcloud with the Assistant app and the
 * fake "testing" AI providers — see docker/docker-compose.yml.
 *
 * Skipped unless NC_TEST_URL is set, e.g.:
 *   NC_TEST_URL=http://localhost:18081 NC_TEST_USER=testuser NC_TEST_PASSWORD='Assistant-Test-2026!' ./gradlew testDebugUnitTest
 */
class LiveServerTest {
    companion object {
        private val serverUrl = System.getenv("NC_TEST_URL").orEmpty()
        private lateinit var api: AssistantApi

        @JvmStatic
        @BeforeClass
        fun setUp() {
            if (serverUrl.isBlank()) return
            val credentials = Credentials(serverUrl, System.getenv("NC_TEST_USER")!!, appPassword())
            val store: CredentialStorage = FakeCredentialStore().apply { save(credentials) }
            // SsoNetworkClient is never used for Basic-auth credentials.
            val interceptor = AuthInterceptor(store, SsoNetworkClient(android.content.ContextWrapper(null))) {}
            api =
                buildRetrofit(
                    PLACEHOLDER_BASE_URL,
                    OkHttpClient.Builder().addInterceptor(interceptor).build(),
                ).create(AssistantApi::class.java)
        }

        /** Exchanges the login password for an app password, like Login Flow v2 does. */
        private fun appPassword(): String {
            val basic =
                Base64.getEncoder().encodeToString(
                    "${System.getenv("NC_TEST_USER")}:${System.getenv("NC_TEST_PASSWORD")}".toByteArray(),
                )
            val request =
                Request
                    .Builder()
                    .url("$serverUrl/ocs/v2.php/core/getapppassword")
                    .header("Authorization", "Basic $basic")
                    .header("OCS-APIRequest", "true")
                    .header("Accept", "application/json")
                    .build()
            val body = OkHttpClient().newCall(request).execute().use { it.body.string() }
            return Json
                .parseToJsonElement(body)
                .jsonObject["ocs"]!!
                .jsonObject["data"]!!
                .jsonObject["apppassword"]!!
                .jsonPrimitive.content
        }
    }

    private fun requireServer() = assumeTrue("NC_TEST_URL not set", serverUrl.isNotBlank())

    @Test
    fun `task types include chat and text generation`() =
        runBlocking {
            requireServer()
            val types = TaskRepository(api).taskTypes()
            val ids = types.map { it.id }
            assertTrue("chatty-llm" in ids)
            assertTrue("core:text2text" in ids)
            assertTrue("core:text2image" in ids)
            // Assistant 3.x (NC 33+): categories and provider names.
            assertEquals("chat", types.first { it.isChat }.categoryId)
            assertTrue(types.all { it.categoryName != null })
            assertNotNull(types.first { it.id == "core:text2text" }.providerName)
        }

    @Test
    fun `theming colors are read from capabilities`() =
        runBlocking {
            requireServer()
            val theme = CapabilitiesRepository(api)
            theme.refresh()
            assertNotNull(theme.colors.value?.primaryHex)
            val info = theme.serverInfo.value!!
            // The server under test is one of the maintained majors, with a usable Assistant.
            assertTrue(info.serverMajor in SupportWindow.MAINTAINED_MAJORS)
            assertTrue(info.isAssistantUsable)
        }

    @Test
    fun `a text task runs to completion and shows up in the history`() =
        runBlocking {
            requireServer()
            val repo = TaskRepository(api)
            val type = repo.taskTypes().first { it.id == "core:text2text" }
            val values = TaskForm.initialValues(type) + ("input" to FieldValue.Text("Write a haiku"))
            val scheduled = repo.schedule(type.id, TaskForm.buildInput(type, values))
            repo.notifyWhenReady(scheduled.id)
            val notifyRequested = repo.isNotifyRequested(scheduled.id)
            repo.cancelNotify(scheduled.id)
            val done = withTimeout(60_000) { repo.observe(scheduled.id, intervalMillis = 500).last() }

            assertEquals(TaskStatus.Successful, done.status)
            assertTrue(done.output["output"]!!.textOrNull()!!.contains("Write a haiku"))
            assertTrue(repo.tasks(type.id).any { it.id == scheduled.id })
            // The worker may have finished the task before the request was stored, so only check when it was.
            if (notifyRequested) assertFalse(repo.isNotifyRequested(scheduled.id))

            repo.delete(scheduled.id)
            assertTrue(repo.tasks(type.id).none { it.id == scheduled.id })
        }

    @Test
    fun `an image task produces a downloadable image`() =
        runBlocking {
            requireServer()
            val repo = TaskRepository(api)
            val type = repo.taskTypes().first { it.id == "core:text2image" }
            val values = TaskForm.initialValues(type) + mapOf("input" to FieldValue.Text("a cat"), "numberOfImages" to FieldValue.Text("1"))
            val scheduled = repo.schedule(type.id, TaskForm.buildInput(type, values))
            val done = withTimeout(60_000) { repo.observe(scheduled.id, intervalMillis = 500).last() }
            assertEquals(TaskStatus.Successful, done.status)

            val fileId = done.output["images"]!!.fileIds().single()
            val preview = repo.outputFilePreview(done.id, fileId)
            assertTrue(preview.isNotEmpty())
            val (mimeType, size) = repo.downloadOutputFile(done.id, fileId) { it.mimeType to it.content.readBytes().size }
            assertEquals("image/png", mimeType)
            assertTrue(size > 0)
            assertTrue(repo.shareOutputFile(done.id, fileId).isNotBlank())
            assertNotNull(repo.saveOutputFile(done.id, fileId))
        }

    @Test
    fun `files can be uploaded and parsed`() =
        runBlocking {
            requireServer()
            val repo = TaskRepository(api)
            val fileId = repo.uploadInputFile("notes.txt", "text/plain", "Meeting notes: ship it".toByteArray())
            assertEquals("Meeting notes: ship it", repo.parseTextFromFile(fileId).trim())
        }

    @Test
    fun `a chat conversation produces an answer and a title`() =
        runBlocking {
            requireServer()
            val chat = ChatRepository(api) { System.currentTimeMillis() / 1000 }
            val session = chat.createSession()
            try {
                chat.sendMessage(session.id, "Hello assistant", firstHumanMessage = true)
                val taskId = chat.generate(session.id)
                val answer = withTimeout(60_000) { chat.awaitAnswer(session.id, taskId, intervalMillis = 500) }
                assertTrue(answer.message.content.contains("Hello assistant"))

                val messages = chat.messages(session.id)
                assertEquals(2, messages.size)
                assertTrue(chat.sessions().any { it.id == session.id && it.title == "Hello assistant" })

                val title = withTimeout(60_000) { chat.generateTitle(session.id, intervalMillis = 500) }
                assertTrue(title.isNotBlank())

                val regenerated = chat.regenerate(session.id, answer.message.id)
                withTimeout(60_000) { chat.awaitAnswer(session.id, regenerated, intervalMillis = 500) }
                assertEquals(2, chat.messages(session.id).size)

                chat.renameSession(session.id, "Renamed")
                assertTrue(chat.sessions().any { it.id == session.id && it.title == "Renamed" })

                // Memories
                chat.setRemembered(session.id, true)
                assertTrue(chat.sessions().single { it.id == session.id }.isRemembered)
                chat.setRemembered(session.id, false)
                assertFalse(chat.sessions().single { it.id == session.id }.isRemembered)
            } finally {
                chat.deleteSession(session.id)
            }
            assertTrue(chat.sessions().none { it.id == session.id })
        }

    /** Endpoints that only some Assistant versions have are used exactly when the server reports them. */
    @Test
    fun `version dependent chat features match the server`() =
        runBlocking {
            requireServer()
            val capabilities = CapabilitiesRepository(api).apply { refresh() }
            val info = capabilities.serverInfo.value!!
            println("Live server: Nextcloud ${info.serverMajor}, Assistant ${info.assistantVersion}, features ${info.enabledFeatures}")
            assertEquals(SupportWindow.STABLE_ASSISTANT[info.serverMajor]?.major, info.assistantVersion?.major)

            val chat = ChatRepository(api) { System.currentTimeMillis() / 1000 }
            val sessions = listOf(chat.createSession("One"), chat.createSession("Two")).map { it.id }
            if (info.supports(Feature.ChatBulkDelete)) {
                chat.deleteSessions(sessions)
            } else {
                sessions.forEach { chat.deleteSession(it) }
            }
            assertTrue(chat.sessions().none { it.id in sessions })
        }
}
