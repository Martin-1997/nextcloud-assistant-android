package com.zeitlerit.ncassistant.ui.share

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.TestServer.Companion.ocs
import com.zeitlerit.ncassistant.UnconfinedMainRule
import com.zeitlerit.ncassistant.data.local.LocalFile
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import com.zeitlerit.ncassistant.domain.FieldValue
import com.zeitlerit.ncassistant.domain.SharedKind
import com.zeitlerit.ncassistant.domain.TaskType
import com.zeitlerit.ncassistant.fakes.FakeLocalFiles
import com.zeitlerit.ncassistant.fakes.FakeVoiceRecorder
import com.zeitlerit.ncassistant.ui.task.TaskViewModel
import com.zeitlerit.ncassistant.waitUntil
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SharedContentTest {
    @get:Rule
    val main = UnconfinedMainRule()

    private val server = TestServer()
    private var viewModel: TaskViewModel? = null

    private val photo = Uri.parse("content://gallery/photo.jpg")
    private val pdf = Uri.parse("content://files/report.pdf")

    @After
    fun tearDown() {
        viewModel?.viewModelScope?.cancel()
        server.close()
    }

    @Test
    fun `a shared image is read from ACTION_SEND`() {
        val intent = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, photo)
        val shared = SharedContent.fromIntent(intent)!!
        assertEquals(listOf(photo), shared.files)
        assertEquals(SharedKind.Image, shared.kind)
        assertNull(shared.text)
    }

    @Test
    fun `several shared files are read from ACTION_SEND_MULTIPLE`() {
        val second = Uri.parse("content://gallery/second.jpg")
        val intent =
            Intent(Intent.ACTION_SEND_MULTIPLE)
                .setType("image/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(photo, second))
        assertEquals(listOf(photo, second), SharedContent.fromIntent(intent)!!.files)
    }

    @Test
    fun `shared text still works, other intents and empty shares are ignored`() {
        val text = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Summarize me")
        assertEquals(SharedContent(text = "Summarize me", mimeType = "text/plain"), SharedContent.fromIntent(text))
        assertNull(SharedContent.fromIntent(Intent(Intent.ACTION_MAIN)))
        assertNull(SharedContent.fromIntent(Intent(Intent.ACTION_SEND).setType("text/plain")))
    }

    @Test
    fun `shared content survives the saved instance state`() {
        val shared = SharedContent(text = "caption", files = listOf(photo, pdf), mimeType = "*/*")
        assertEquals(shared, SharedContent.fromBundle(shared.toBundle()))
    }

    private fun taskViewModel(files: Map<Uri, LocalFile>) =
        TaskViewModel(TaskRepository(server.api), FakeLocalFiles(files), FakeVoiceRecorder(), CapabilitiesRepository(server.api))
            .also { viewModel = it }

    private fun type(id: String): TaskType =
        runBlocking {
            server.enqueue("GET /ocs/v2.php/apps/assistant/api/v1/task-types", TestServer.fixture("task_types.json"))
            TaskRepository(server.api).taskTypes().first { it.id == id }
        }

    @Test
    fun `a shared image is uploaded into the OCR task's image field`() =
        runBlocking {
            server.always("GET /ocs/v2.php/apps/assistant/api/v1/tasks", ocs("""{"tasks":[]}"""))
            server.enqueue("POST /ocs/v2.php/apps/assistant/api/v1/input-file", TestServer.fixture("input_file.json"))
            val ocr = type("core:image2text:ocr")
            val vm = taskViewModel(mapOf(photo to LocalFile("photo.jpg", "image/jpeg", byteArrayOf(1, 2, 3))))
            vm.bind(ocr)

            vm.prefill(SharedContent(files = listOf(photo), mimeType = "image/jpeg"))

            val key = ocr.inputs.first().key
            waitUntil {
                vm.state.value.values[key] is FieldValue.Files &&
                    vm.state.value.busyFields
                        .isEmpty()
            }
            assertEquals(listOf(161L), (vm.state.value.values[key] as FieldValue.Files).files.map { it.fileId })
        }

    @Test
    fun `a shared PDF's text is imported into the summary input`() =
        runBlocking {
            server.always("GET /ocs/v2.php/apps/assistant/api/v1/tasks", ocs("""{"tasks":[]}"""))
            server.enqueue("POST /ocs/v2.php/apps/assistant/api/v1/input-file", TestServer.fixture("input_file.json"))
            server.enqueue("POST /ocs/v2.php/apps/assistant/api/v1/parse-file", ocs("""{"parsedText":"The report's text"}"""))
            val vm = taskViewModel(mapOf(pdf to LocalFile("report.pdf", "application/pdf", byteArrayOf(1))))
            vm.bind(type("core:text2text:summary"))

            vm.prefill(SharedContent(files = listOf(pdf), mimeType = "application/pdf"))

            waitUntil { (vm.state.value.values["input"] as? FieldValue.Text)?.value == "The report's text" }
        }
}
