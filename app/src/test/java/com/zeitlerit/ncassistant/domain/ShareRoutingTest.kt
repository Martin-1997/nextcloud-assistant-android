package com.zeitlerit.ncassistant.domain

import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Routing of shared content, against the task types of the real fixture. */
class ShareRoutingTest {
    private val server = TestServer()

    private val types: List<TaskType> =
        runBlocking {
            server.enqueue("GET /ocs/v2.php/apps/assistant/api/v1/task-types", TestServer.fixture("task_types.json"))
            TaskRepository(server.api).taskTypes()
        }

    private fun type(id: String) = types.first { it.id == id }

    @After
    fun tearDown() = server.close()

    @Test
    fun `MIME types map to kinds`() {
        assertEquals(SharedKind.Image, SharedKind.of("image/jpeg"))
        assertEquals(SharedKind.Audio, SharedKind.of("audio/mp4"))
        assertEquals(SharedKind.Video, SharedKind.of("video/mp4"))
        assertEquals(SharedKind.Document, SharedKind.of("application/pdf"))
        assertEquals(SharedKind.Document, SharedKind.of("text/plain; charset=utf-8"))
        assertEquals(
            SharedKind.Document,
            SharedKind.of("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        )
        assertEquals(SharedKind.Other, SharedKind.of("application/zip"))
        assertEquals(SharedKind.Other, SharedKind.of(null))
    }

    @Test
    fun `images go to OCR, audio to speech-to-text, documents to summary`() {
        val chat = type(TaskType.CHAT_TASK_TYPE_ID)
        assertEquals("core:image2text:ocr", ShareRouting.taskTypeForFiles(types, SharedKind.Image, chat)?.id)
        assertEquals("core:audio2text", ShareRouting.taskTypeForFiles(types, SharedKind.Audio, chat)?.id)
        assertEquals("core:text2text:summary", ShareRouting.taskTypeForFiles(types, SharedKind.Document, chat)?.id)
    }

    @Test
    fun `the selected task type is kept if it takes the file`() {
        val translate = type("core:text2text:translate")
        // Translate has a text input: a document's text can be imported into it.
        assertEquals(translate.id, ShareRouting.taskTypeForFiles(types, SharedKind.Document, translate)?.id)
        // But it can't take an image: switch to OCR.
        assertEquals("core:image2text:ocr", ShareRouting.taskTypeForFiles(types, SharedKind.Image, translate)?.id)
    }

    @Test
    fun `files no task type can take are not routed`() {
        // OCR's generic "files" input is for images and documents, not for archives or videos.
        assertNull(ShareRouting.taskTypeForFiles(types, SharedKind.Other, null))
        assertNull(ShareRouting.taskTypeForFiles(types, SharedKind.Video, null))
        assertNull(ShareRouting.targetIn(type("core:image2text:ocr"), SharedKind.Audio))
    }

    @Test
    fun `the target field depends on the kind`() {
        val ocrInput = type("core:image2text:ocr").inputs.first().key
        assertEquals(ShareTarget.Files(ocrInput), ShareRouting.targetIn(type("core:image2text:ocr"), SharedKind.Image))
        assertEquals(ShareTarget.ImportText("input"), ShareRouting.targetIn(type("core:text2text:summary"), SharedKind.Document))
        assertNull(ShareRouting.targetIn(type("core:text2text:summary"), SharedKind.Image))
        assertNull(ShareRouting.targetIn(type(TaskType.CHAT_TASK_TYPE_ID), SharedKind.Document))
    }

    @Test
    fun `shared text goes to the selected text task, or summary instead of chat`() {
        val chat = type(TaskType.CHAT_TASK_TYPE_ID)
        val translate = type("core:text2text:translate")
        assertEquals("core:text2text:summary", ShareRouting.taskTypeForText(types, chat)?.id)
        assertEquals(translate.id, ShareRouting.taskTypeForText(types, translate)?.id)
    }
}
