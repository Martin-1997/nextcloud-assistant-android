package com.zeitlerit.ncassistant.data.local

import android.webkit.MimeTypeMap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.TestServer.Companion.ocs
import com.zeitlerit.ncassistant.data.api.ApiException
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import com.zeitlerit.ncassistant.fakes.FakeLocalFiles
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class OutputFileActionsTest {
    private val server = TestServer()
    private val localFiles = FakeLocalFiles()
    private val actions = OutputFileActions(TaskRepository(server.api), localFiles)

    @After
    fun tearDown() = server.close()

    private fun downloadReturns(
        fileName: String?,
        mimeType: String?,
    ) {
        val response = MockResponse().setBody("content")
        fileName?.let { response.setHeader("Content-Disposition", "attachment; filename=\"$it\"") }
        mimeType?.let { response.setHeader("Content-Type", it) }
        server.enqueueRaw("GET $FILE/download", response)
    }

    @Test
    fun `a file without an extension gets one from its type`() =
        runBlocking {
            downloadReturns("3-157", "image/png")
            shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("png", "image/png")

            val file = actions.download(3, 157)

            assertEquals("image/png", file.mimeType)
            assertArrayEquals("content".toByteArray(), localFiles.cached["3-157.png"])
        }

    @Test
    fun `an existing extension is kept`() =
        runBlocking {
            downloadReturns("speech.mp3", "audio/mpeg")

            actions.download(3, 157)

            assertEquals(setOf("speech.mp3"), localFiles.cached.keys)
        }

    @Test
    fun `a file the server does not name is named after the task`() =
        runBlocking {
            downloadReturns(null, "audio/wav")

            actions.download(3, 157)

            assertEquals(setOf("assistant-3-157.wav"), localFiles.cached.keys)
        }

    @Test
    fun `without a type from the server it is derived from the name`() =
        runBlocking {
            downloadReturns("result.pdf", null)
            shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("pdf", "application/pdf")

            assertEquals("application/pdf", actions.download(3, 157).mimeType)
        }

    @Test
    fun `a failed download caches nothing`() =
        runBlocking {
            server.enqueue("GET $FILE/download", """{"error":"Not found"}""", code = 404)

            try {
                actions.download(3, 157)
                fail("expected an error")
            } catch (e: ApiException) {
                assertEquals("Not found", e.message)
            }
            assertTrue(localFiles.cached.isEmpty())
        }

    @Test
    fun `a missing preview is not an error`() =
        runBlocking {
            server.enqueue("GET $FILE/preview", """{"error":"Not found"}""", code = 404)

            assertNull(actions.preview(3, 157))
        }

    @Test
    fun `the share link points to the server`() =
        runBlocking {
            server.enqueue("POST $TASK/file/157/share", ocs("""{"shareToken":"abc"}"""))

            assertEquals("https://cloud.example.com/index.php/s/abc", actions.createShareLink(3, 157, "https://cloud.example.com"))
        }

    @Test
    fun `saving returns the path in Nextcloud`() =
        runBlocking {
            server.enqueue("POST $TASK/file/157/save", ocs("""{"fileId":9,"path":"/Assistant/cat.png"}"""))

            assertEquals("/Assistant/cat.png", actions.saveToNextcloud(3, 157))
        }

    @Test
    fun `extensions do not depend on the device for common types`() {
        // Robolectric's MimeTypeMap is empty, like a device that doesn't know the type.
        assertEquals(".jpg", extensionFor("image/jpeg"))
        assertEquals(".webp", extensionFor("image/webp"))
        assertEquals(".wav", extensionFor("audio/x-wav"))
        assertEquals(".txt", extensionFor("text/plain; charset=utf-8"))
        assertEquals("", extensionFor("application/x-unheard-of"))
        assertEquals("", extensionFor(null))
    }

    private companion object {
        const val TASK = "/ocs/v2.php/apps/assistant/api/v1/task/3"
        const val FILE = "$TASK/output-file/157"
    }
}
