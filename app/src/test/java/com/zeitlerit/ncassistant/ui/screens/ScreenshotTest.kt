package com.zeitlerit.ncassistant.ui.screens

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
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
import com.zeitlerit.ncassistant.ui.login.LoginScreen
import com.zeitlerit.ncassistant.ui.task.TaskScreen
import com.zeitlerit.ncassistant.ui.task.TaskViewModel
import com.zeitlerit.ncassistant.ui.theme.AssistantTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders screens to PNGs in build/screenshots for visual review (and the
 * store listing). Only runs with -Dscreenshots=true / SCREENSHOTS=true.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val server = TestServer()

    // Newest maintained pair: every feature on.

    private val capabilities by lazy { CapabilitiesRepository(server.api).apply { update(ServerInfo(35, AppVersion(4, 2, 0))) } }

    @After
    fun tearDown() = server.close()

    private fun save(name: String) {
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name${locale?.let { "-$it" }.orEmpty()}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** SCREENSHOT_LOCALE=ru (etc.) renders the screens in that language, to check translated layouts. */
    private val locale: String? = System.getenv("SCREENSHOT_LOCALE")?.takeIf { it.isNotBlank() }

    private fun enabled() {
        assumeTrue(System.getenv("SCREENSHOTS") == "true")
        locale?.let { RuntimeEnvironment.setQualifiers("+$it") }
    }

    @Test
    fun chat() {
        enabled()
        val chat = "/ocs/v2.php/apps/assistant/chat"
        server.always("GET $chat/sessions", """[{"id":5,"title":"Trip to Lisbon","timestamp":1700000000,"is_remembered":true}]""")
        server.always(
            "GET $chat/messages",
            """[{"id":10,"session_id":5,"role":"human","content":"Plan a 3 day trip to Lisbon","timestamp":1,"attachments":[]},
               {"id":11,"session_id":5,"role":"assistant","content":"Here is a plan:\n\n1. **Day 1:** Alfama and the castle\n2. **Day 2:** Belém and the *LX Factory*\n3. **Day 3:** a day trip to Sintra\n\nTake tram `28` early to avoid the queues.","timestamp":2,"attachments":[]}]""",
        )
        server.always("GET $chat/check_session", """{"messageTaskId":null,"titleTaskId":null,"sessionTitle":"Trip to Lisbon"}""")
        val vm = ChatViewModel(ChatRepository(server.api) { 1_700_000_000 }, capabilities)
        compose.setContent { AssistantTheme { ChatScreen(onOpenDrawer = {}, viewModel = vm) } }
        compose.waitUntilExactlyOneExists(hasText("Alfama", substring = true), 10_000)
        save("chat")
    }

    @Test
    fun task() {
        enabled()
        val type =
            runBlocking {
                server.enqueue("GET /ocs/v2.php/apps/assistant/api/v1/task-types", TestServer.fixture("task_types.json"))
                TaskRepository(server.api).taskTypes().first { it.id == "core:text2text:translate" }
            }
        server.always(
            "GET /ocs/v2.php/apps/assistant/api/v1/tasks",
            ocs(
                """{"tasks":[{"id":3,"type":"core:text2text:translate","status":"STATUS_SUCCESSFUL","appId":"assistant","scheduledAt":1700000000,
                   "input":{"input":"Good morning"},"output":{"output":"Guten Morgen"}}]}""",
            ),
        )
        val vm = TaskViewModel(TaskRepository(server.api), FakeLocalFiles(), FakeVoiceRecorder(), capabilities)
        compose.setContent {
            AssistantTheme {
                TaskScreen(
                    type = type,
                    serverUrl = "",
                    sharedText = null,
                    onSharedTextConsumed = {},
                    onOpenDrawer = {},
                    viewModel = vm,
                )
            }
        }
        compose.waitUntilExactlyOneExists(hasText("Good morning"), 10_000)
        compose.runOnIdle {
            vm.open(
                vm.state.value.history
                    .single(),
            )
        }
        compose.waitUntilAtLeastOneExists(hasText("Guten Morgen"), 10_000)
        save("task")
    }

    @Test
    fun login() {
        enabled()
        compose.setContent { AssistantTheme { LoginScreen(onLoginSuccess = {}, viewModel = LoginPreview.viewModel()) } }
        save("login")
    }
}
