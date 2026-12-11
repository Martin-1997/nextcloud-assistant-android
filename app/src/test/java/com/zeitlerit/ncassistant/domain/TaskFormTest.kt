package com.zeitlerit.ncassistant.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskFormTest {
    private val type =
        TaskType(
            id = "test",
            name = "Test",
            description = "",
            priority = 1,
            inputs =
                listOf(
                    ShapeField("input", "Input", "", ShapeType.Text),
                    ShapeField("count", "Count", "", ShapeType.Number),
                    ShapeField(
                        "lang",
                        "Language",
                        "",
                        ShapeType.Enum,
                        enumOptions = listOf(EnumOption("English", "en"), EnumOption("German", "de")),
                    ),
                ),
            optionalInputs =
                listOf(
                    ShapeField("images", "Images", "", ShapeType.ListOfImages, optional = true),
                    ShapeField("audio", "Audio", "", ShapeType.Audio, optional = true),
                    ShapeField("tags", "Tags", "", ShapeType.ListOfTexts, optional = true),
                    ShapeField("size", "Size", "", ShapeType.Text, optional = true, default = JsonPrimitive("512x512")),
                ),
            outputs = listOf(ShapeField("output", "Output", "", ShapeType.Text)),
            optionalOutputs = emptyList(),
        )

    @Test
    fun `initial values use defaults and the first enum option`() {
        val values = TaskForm.initialValues(type)
        assertEquals(FieldValue.Text("en"), values["lang"])
        assertEquals(FieldValue.Text("512x512"), values["size"])
        assertEquals(FieldValue.Files(), values["images"])
        assertEquals(FieldValue.Texts(), values["tags"])
    }

    @Test
    fun `missing required fields are reported`() {
        val values = TaskForm.initialValues(type)
        assertEquals(listOf("input", "count"), TaskForm.missingRequired(type, values))
    }

    @Test
    fun `non numeric numbers are invalid`() {
        val values = TaskForm.initialValues(type) + ("count" to FieldValue.Text("abc"))
        assertEquals(listOf("count"), TaskForm.invalidFields(type, values))
        val ok = TaskForm.initialValues(type) + ("count" to FieldValue.Text("2,5"))
        assertTrue(TaskForm.invalidFields(type, ok).isEmpty())
    }

    @Test
    fun `buildInput converts values to the expected JSON types`() {
        val values =
            TaskForm.initialValues(type) +
                mapOf(
                    "input" to FieldValue.Text("Hello"),
                    "count" to FieldValue.Text("3"),
                    "images" to FieldValue.Files(listOf(UploadedFile(10, "a.png"), UploadedFile(11, "b.png"))),
                    "audio" to FieldValue.Files(listOf(UploadedFile(12, "rec.m4a"))),
                    "tags" to FieldValue.Texts(listOf("a", " ", "b")),
                )
        val input = TaskForm.buildInput(type, values)
        assertEquals(JsonPrimitive("Hello"), input["input"])
        assertEquals(JsonPrimitive(3L), input["count"])
        assertEquals(JsonPrimitive("en"), input["lang"])
        assertEquals(JsonArray(listOf(JsonPrimitive(10L), JsonPrimitive(11L))), input["images"])
        assertEquals(JsonPrimitive(12L), input["audio"])
        assertEquals(JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive("b"))), input["tags"])
        assertEquals(JsonPrimitive("512x512"), input["size"])
    }

    @Test
    fun `empty optional fields are omitted`() {
        val values = TaskForm.initialValues(type) + ("size" to FieldValue.Text(""))
        val input = TaskForm.buildInput(type, values)
        assertFalse("images" in input)
        assertFalse("tags" in input)
        assertFalse("size" in input)
    }

    @Test
    fun `values can be restored from an existing task`() {
        val task =
            Task(
                id = 1,
                typeId = "test",
                status = TaskStatus.Successful,
                input = mapOf("input" to JsonPrimitive("Hi"), "count" to JsonPrimitive(2), "images" to JsonArray(listOf(JsonPrimitive(5)))),
                output = emptyMap(),
                progress = null,
                scheduledAt = null,
                endedAt = null,
                completionExpectedAt = null,
                appId = "assistant",
                errorMessage = null,
            )
        val values = TaskForm.valuesFromTask(type, task)
        assertEquals(FieldValue.Text("Hi"), values["input"])
        assertEquals(FieldValue.Text("2"), values["count"])
        assertEquals(listOf(5L), (values["images"] as FieldValue.Files).files.map { it.fileId })
    }

    @Test
    fun `parseNumber accepts integers and decimals with comma`() {
        assertEquals(42L, TaskForm.parseNumber(" 42 "))
        assertEquals(1.5, TaskForm.parseNumber("1,5"))
        assertEquals(null, TaskForm.parseNumber("x"))
    }
}
