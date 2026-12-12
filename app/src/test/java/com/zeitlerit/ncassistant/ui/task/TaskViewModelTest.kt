package com.zeitlerit.ncassistant.ui.task

import androidx.lifecycle.viewModelScope
import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.TestServer.Companion.ocs
import com.zeitlerit.ncassistant.UnconfinedMainRule
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import com.zeitlerit.ncassistant.domain.FieldValue
import com.zeitlerit.ncassistant.domain.ShapeField
import com.zeitlerit.ncassistant.domain.ShapeType
import com.zeitlerit.ncassistant.domain.TaskStatus
import com.zeitlerit.ncassistant.domain.TaskType
import com.zeitlerit.ncassistant.fakes.FakeLocalFiles
import com.zeitlerit.ncassistant.fakes.FakeVoiceRecorder
import com.zeitlerit.ncassistant.waitUntil
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * [TaskViewModel] with a real [TaskRepository] against a [TestServer]. The
 * Android-only collaborators (file access, recorder) are not touched here.
 */
class TaskViewModelTest {
    @get:Rule
    val main = UnconfinedMainRule()

    private val server = TestServer()

    private val viewModels = mutableListOf<androidx.lifecycle.ViewModel>()

    @After
    fun tearDown() {
        // Stop in-flight polling before the server goes away.
        viewModels.forEach { it.viewModelScope.cancel() }
        server.close()
    }

    private val type =
        TaskType(
            id = "core:text2text",
            name = "Free text",
            description = "",
            priority = 1,
            inputs = listOf(ShapeField("input", "Input", "", ShapeType.Text)),
            optionalInputs = emptyList(),
            outputs = listOf(ShapeField("output", "Output", "", ShapeType.Text)),
            optionalOutputs = emptyList(),
        )

    private fun viewModel() =
        TaskViewModel(TaskRepository(server.api), FakeLocalFiles(), FakeVoiceRecorder(), CapabilitiesRepository(server.api)).also {
            viewModels +=
                it
        }

    private fun task(
        status: String,
        output: String = "null",
    ) = """{"id":7,"type":"core:text2text","status":"$status","appId":"assistant","input":{"input":"hi"},"output":$output}"""

    @Test
    fun `submitting an empty form marks the required field`() =
        runBlocking {
            server.always("GET /ocs/v2.php/apps/assistant/api/v1/tasks", ocs("""{"tasks":[]}"""))
            val vm = viewModel()
            vm.bind(type)
            vm.submit()
            assertEquals(setOf("input"), vm.state.value.invalidKeys)
            assertTrue(server.requestsTo("POST /ocs/v2.php/taskprocessing/schedule").isEmpty())
        }

    @Test
    fun `a task is scheduled, followed until done and the history refreshed`() =
        runBlocking {
            server.always("GET /ocs/v2.php/apps/assistant/api/v1/tasks", ocs("""{"tasks":[]}"""))
            server.enqueue("POST /ocs/v2.php/taskprocessing/schedule", ocs("""{"task":${task("STATUS_SCHEDULED")}}"""))
            server.enqueue(
                "GET /ocs/v2.php/taskprocessing/task/7",
                ocs("""{"task":${task("STATUS_SUCCESSFUL", """{"output":"result"}""")}}"""),
            )

            val vm = viewModel()
            vm.bind(type)
            vm.setValue("input", FieldValue.Text("hi"))
            vm.submit()
            waitUntil {
                vm.state.value.currentTask
                    ?.status == TaskStatus.Successful
            }

            assertEquals(
                "\"result\"",
                vm.state.value.currentTask!!
                    .output["output"]
                    .toString(),
            )
            waitUntil { server.requestsTo("GET /ocs/v2.php/apps/assistant/api/v1/tasks").size >= 2 }
        }

    @Test
    fun `deleting a history entry removes it`() =
        runBlocking {
            server.enqueue("GET /ocs/v2.php/apps/assistant/api/v1/tasks", ocs("""{"tasks":[${task("STATUS_SUCCESSFUL")}]}"""))
            server.enqueue("DELETE /ocs/v2.php/taskprocessing/task/7", ocs("[]"))

            val vm = viewModel()
            vm.bind(type)
            waitUntil { vm.state.value.history.size == 1 }
            vm.open(
                vm.state.value.history
                    .single(),
            )
            assertEquals(FieldValue.Text("hi"), vm.state.value.values["input"])
            vm.delete(
                vm.state.value.history
                    .single(),
            )
            waitUntil {
                vm.state.value.history
                    .isEmpty()
            }
            assertNull(vm.state.value.currentTask)
        }
}
