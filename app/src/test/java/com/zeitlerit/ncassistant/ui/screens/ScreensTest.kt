package com.zeitlerit.ncassistant.ui.screens

import android.Manifest
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.TestServer.Companion.ocs
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.ChatRepository
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import com.zeitlerit.ncassistant.domain.AppVersion
import com.zeitlerit.ncassistant.domain.ServerInfo
import com.zeitlerit.ncassistant.fakes.FakeLocalFiles
import com.zeitlerit.ncassistant.fakes.FakeVoiceRecorder
import com.zeitlerit.ncassistant.ui.chat.ChatScreen
import com.zeitlerit.ncassistant.ui.chat.ChatViewModel
import com.zeitlerit.ncassistant.ui.task.TaskScreen
import com.zeitlerit.ncassistant.ui.task.TaskViewModel
import com.zeitlerit.ncassistant.ui.theme.AssistantTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Renders the real screens on the JVM (Robolectric) against a [TestServer]. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val server = TestServer()

    // Newest maintained pair: every feature on.

    private val capabilities by lazy { CapabilitiesRepository(server.api).apply { update(ServerInfo(35, AppVersion(4, 2, 0))) } }

    @After
    fun tearDown() = server.close()

    private val types =
        runBlocking {
            server.enqueue("GET /ocs/v2.php/apps/assistant/api/v1/task-types", TestServer.fixture("task_types.json"))
            TaskRepository(server.api).taskTypes()
        }

    @Test
    fun taskScreenRunsATaskAndShowsTheResult() {
        val type = types.first { it.id == "core:text2text" }
        server.always("GET /ocs/v2.php/apps/assistant/api/v1/tasks", ocs("""{"tasks":[]}"""))
        server.enqueue(
            "POST /ocs/v2.php/taskprocessing/schedule",
            ocs(
                """{"task":{"id":7,"type":"core:text2text","status":"STATUS_SCHEDULED","appId":"assistant","input":{"input":"Hi"},"output":null}}""",
            ),
        )
        server.always(
            "GET /ocs/v2.php/taskprocessing/task/7",
            ocs(
                """{"task":{"id":7,"type":"core:text2text","status":"STATUS_SUCCESSFUL","appId":"assistant","input":{"input":"Hi"},"output":{"output":"Generated answer"}}}""",
            ),
        )
        val vm = TaskViewModel(TaskRepository(server.api), FakeLocalFiles(), FakeVoiceRecorder(), capabilities)

        compose.setContent {
            AssistantTheme {
                TaskScreen(type = type, serverUrl = "https://cloud.example.com", shared = null, onSharedConsumed = {
                }, onOpenDrawer = {}, viewModel = vm)
            }
        }

        compose.onNodeWithText("Generate text").assertExists()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("field-input"))).performTextInput("Hi")
        compose.onNodeWithTag("task-form").performScrollToNode(hasTestTag("run-task"))
        compose.onNodeWithTag("run-task").performClick()
        compose.onNodeWithTag("task-form").performScrollToNode(hasTestTag("task-result"))
        compose.waitUntilExactlyOneExists(hasText("Generated answer", substring = true), TIMEOUT)
    }

    @Test
    fun taskScreenOpenedToRecordStartsOnce() {
        val type = types.first { it.id == "core:audio2text" }
        server.always("GET /ocs/v2.php/apps/assistant/api/v1/tasks", ocs("""{"tasks":[]}"""))
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val vm = TaskViewModel(TaskRepository(server.api), FakeLocalFiles(), FakeVoiceRecorder(), capabilities)
        var startRecording by mutableStateOf(true)
        var started = 0

        compose.setContent {
            AssistantTheme {
                TaskScreen(
                    type = type,
                    serverUrl = "",
                    shared = null,
                    onSharedConsumed = {},
                    onOpenDrawer = {},
                    startRecording = startRecording,
                    onStartedRecording = {
                        startRecording = false
                        started++
                    },
                    viewModel = vm,
                )
            }
        }

        compose.waitUntil(TIMEOUT) { vm.state.value.recordingField == "input" }
        assertEquals(1, started)
        vm.cancelRecording()
        compose.waitForIdle()
        assertNull(vm.state.value.recordingField)
    }

    @Test
    fun taskScreenShowsEnumOptionsOfTranslate() {
        val type = types.first { it.id == "core:text2text:translate" }
        server.always("GET /ocs/v2.php/apps/assistant/api/v1/tasks", ocs("""{"tasks":[]}"""))
        val vm = TaskViewModel(TaskRepository(server.api), FakeLocalFiles(), FakeVoiceRecorder(), capabilities)

        compose.setContent {
            AssistantTheme {
                TaskScreen(type = type, serverUrl = "", shared = null, onSharedConsumed = {}, onOpenDrawer = {}, viewModel = vm)
            }
        }

        compose.onNodeWithTag("provider-name").assertExists()
        compose.onNodeWithTag("task-form").performScrollToNode(hasTestTag("field-origin_language"))
        compose.onNodeWithTag("field-origin_language").assertExists()
        compose.onNodeWithTag("task-form").performScrollToNode(hasTestTag("field-target_language"))
        compose.onNodeWithTag("field-target_language").assertExists()
    }

    @Test
    fun chatScreenSendsAMessageAndShowsTheAnswer() {
        val chat = "/ocs/v2.php/apps/assistant/chat"
        server.always("GET $chat/sessions", "[]")
        server.enqueue("POST $chat/sessions", """{"session":{"id":5,"user_id":"u","title":null,"timestamp":1700000000}}""")
        server.enqueue(
            "PUT $chat/new_message",
            """{"id":10,"session_id":5,"role":"human","content":"Hello","timestamp":1700000001,"ocp_task_id":0,"sources":"[]","attachments":[]}""",
        )
        server.enqueue("GET $chat/generate", """{"taskId":77}""")
        server.enqueue(
            "GET $chat/check_generation",
            """{"id":11,"session_id":5,"role":"assistant","content":"Hi there!","timestamp":1700000002,"ocp_task_id":77,"sources":"[]","attachments":[]}""",
        )
        val vm = ChatViewModel(ChatRepository(server.api) { 1_700_000_000 }, capabilities)

        compose.setContent { AssistantTheme { ChatScreen(onOpenDrawer = {}, viewModel = vm) } }

        compose.waitUntilExactlyOneExists(hasText("Ask the assistant anything."), TIMEOUT)
        compose.onNodeWithTag("chat-input").performTextInput("Hello")
        compose.onNodeWithTag("chat-send").performClick()
        compose.waitUntilExactlyOneExists(hasText("Hi there!"), TIMEOUT)
        compose.onNodeWithTag("message-human").assertExists()
    }

    private fun startGeneratingChat(info: ServerInfo) {
        val chat = "/ocs/v2.php/apps/assistant/chat"
        server.always("GET $chat/sessions", "[]")
        server.enqueue("POST $chat/sessions", """{"session":{"id":5,"user_id":"u","title":null,"timestamp":1700000000}}""")
        server.enqueue(
            "PUT $chat/new_message",
            """{"id":10,"session_id":5,"role":"human","content":"Hello","timestamp":1700000001,"ocp_task_id":0,"sources":"[]","attachments":[]}""",
        )
        server.enqueue("GET $chat/generate", """{"taskId":77}""")
        server.always("GET $chat/check_generation", """{"task_status":2,"slow_pickup":false,"task_output":{"output":"Hel"}}""", code = 417)
        val caps = CapabilitiesRepository(server.api).apply { update(info) }
        val vm = ChatViewModel(ChatRepository(server.api) { 1_700_000_000 }, caps)
        compose.setContent { AssistantTheme { ChatScreen(onOpenDrawer = {}, viewModel = vm) } }
        compose.waitUntilExactlyOneExists(hasText("Ask the assistant anything."), TIMEOUT)
        compose.onNodeWithTag("chat-input").performTextInput("Hello")
        compose.onNodeWithTag("chat-send").performClick()
        compose.waitUntilExactlyOneExists(hasTestTag("chat-typing"), TIMEOUT)
    }

    @Test
    fun chatStreamsAndCanBeStoppedOnAssistant42() {
        startGeneratingChat(ServerInfo(35, AppVersion(4, 2, 0)))
        compose.waitUntilExactlyOneExists(hasTestTag("chat-partial"), TIMEOUT)
        compose.onNodeWithTag("chat-stop").assertExists()
    }

    @Test
    fun chatHasNoStopOnAssistant35() {
        // Ignoring partial output on 3.x is covered by ChatViewModelTest.
        startGeneratingChat(ServerInfo(33, AppVersion(3, 5, 2)))
        compose.onNodeWithTag("chat-status").assertExists()
        compose.onNodeWithTag("chat-stop").assertDoesNotExist()
        compose.onNodeWithTag("chat-send").assertExists()
    }

    private companion object {
        const val TIMEOUT = 10_000L
    }
}
