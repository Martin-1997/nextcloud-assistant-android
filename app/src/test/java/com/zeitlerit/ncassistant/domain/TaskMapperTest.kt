package com.zeitlerit.ncassistant.domain

import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.data.api.dto.OcsEnvelope
import com.zeitlerit.ncassistant.data.api.dto.TaskTypesData
import com.zeitlerit.ncassistant.data.api.dto.TasksData
import com.zeitlerit.ncassistant.di.AppJson
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parses responses captured from a real Nextcloud 33 + Assistant 3.5 instance (task types) and earlier captures. */
class TaskMapperTest {
    private val types =
        AppJson
            .decodeFromString<OcsEnvelope<TaskTypesData>>(TestServer.fixture("task_types.json"))
            .ocs.data.types
            .map { it.toDomain() }

    @Test
    fun `all task types are parsed including the virtual chat type`() {
        val ids = types.map { it.id }
        assertTrue("chatty-llm" in ids)
        assertTrue("core:text2text" in ids)
        assertTrue("core:text2image" in ids)
        assertTrue(types.first { it.id == "chatty-llm" }.isChat)
    }

    @Test
    fun `empty PHP arrays are treated as empty maps`() {
        val chat = types.first { it.isChat }
        assertTrue(chat.inputs.isEmpty())
        assertTrue(chat.optionalInputs.isEmpty())
        assertTrue(chat.outputs.isEmpty())
    }

    @Test
    fun `shapes, enum values and defaults are mapped`() {
        val text2text = types.first { it.id == "core:text2text" }
        assertEquals(listOf("input"), text2text.inputs.map { it.key })
        assertEquals(ShapeType.Text, text2text.inputs.single().type)

        val model = text2text.optionalInputs.first { it.key == "model" }
        assertEquals(ShapeType.Enum, model.type)
        assertEquals(listOf("model_1", "model_2", "model_3"), model.enumOptions.map { it.value })
        assertEquals(JsonPrimitive("model_2"), model.default)
        assertTrue(model.optional)

        val image = types.first { it.id == "core:text2image" }
        assertEquals(ShapeType.Number, image.inputs.first { it.key == "numberOfImages" }.type)
        assertEquals(ShapeType.ListOfImages, image.outputs.single().type)
    }

    @Test
    fun `translate has enum inputs with options`() {
        val translate = types.first { it.id == "core:text2text:translate" }
        val target = translate.inputs.first { it.key == "target_language" }
        assertEquals(ShapeType.Enum, target.type)
        assertTrue(target.enumOptions.isNotEmpty())
    }

    @Test
    fun `sortedForDisplay orders by priority then name`() {
        val a = TaskType("a", "Zeta", "", 1, emptyList(), emptyList(), emptyList(), emptyList())
        val b = TaskType("b", "Alpha", "", 2, emptyList(), emptyList(), emptyList(), emptyList())
        val c = TaskType("c", "Beta", "", 1, emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(listOf("c", "a", "b"), listOf(a, b, c).sortedForDisplay().map { it.id })
    }

    @Test
    fun `tasks are parsed with status, input and output`() {
        val tasks =
            AppJson
                .decodeFromString<OcsEnvelope<TasksData>>(TestServer.fixture("tasks.json"))
                .ocs.data.tasks
                .map { it.toDomain() }
        val image = tasks.first { it.typeId == "core:text2image" }
        assertEquals(TaskStatus.Successful, image.status)
        assertEquals("a cat", image.input["input"]?.textOrNull())
        assertEquals(listOf(157L), image.output["images"]!!.fileIds())
    }

    @Test
    fun `task status strings map to enum values`() {
        assertEquals(TaskStatus.Scheduled, TaskStatus.fromServer("STATUS_SCHEDULED"))
        assertEquals(TaskStatus.Running, TaskStatus.fromServer("STATUS_RUNNING"))
        assertEquals(TaskStatus.Failed, TaskStatus.fromServer("STATUS_FAILED"))
        assertEquals(TaskStatus.Cancelled, TaskStatus.fromServer("STATUS_CANCELLED"))
        assertEquals(TaskStatus.Unknown, TaskStatus.fromServer("whatever"))
        assertTrue(TaskStatus.Successful.isFinished)
        assertTrue(!TaskStatus.Running.isFinished)
    }

    @Test
    fun `shape types know their element types`() {
        assertEquals(ShapeType.Image, ShapeType.ListOfImages.elementType)
        assertTrue(ShapeType.ListOfImages.isFile)
        assertTrue(ShapeType.ListOfImages.isList)
        assertTrue(!ShapeType.Text.isFile)
        assertEquals("audio/*", ShapeType.Audio.mimeFilter)
        assertEquals(ShapeType.Unknown, ShapeType.fromServer("Hologram"))
    }
}
