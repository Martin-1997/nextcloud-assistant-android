package com.zeitlerit.ncassistant.data.api

import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class ApiResultTest {
    @Test
    fun `plain error objects`() {
        assertEquals("Session not found", extractServerError("""{"error":"Session not found"}"""))
    }

    @Test
    fun `ocs envelopes with a data message`() {
        assertEquals(
            "Task not found",
            extractServerError(
                """{"ocs":{"meta":{"status":"failure","statuscode":404,"message":""},"data":{"message":"Task not found"}}}""",
            ),
        )
    }

    @Test
    fun `ocs envelopes with a meta message only`() {
        assertEquals(
            "Current user is not logged in",
            extractServerError(
                """{"ocs":{"meta":{"status":"failure","statuscode":997,"message":"Current user is not logged in"},"data":[]}}""",
            ),
        )
    }

    @Test
    fun `ocs envelopes with a string data`() {
        assertEquals(
            "Invalid parameters",
            extractServerError("""{"ocs":{"meta":{"status":"failure","statuscode":400,"message":""},"data":"Invalid parameters"}}"""),
        )
    }

    @Test
    fun `plain text and empty bodies`() {
        assertEquals("Bad gateway", extractServerError("Bad gateway"))
        assertNull(extractServerError(""))
    }

    @Test
    fun `the server's message can be read more than once`() {
        val error = HttpException(Response.error<Unit>(503, """{"error":"maintenance"}""".toResponseBody()))

        assertEquals("maintenance", error.userMessage())
        assertEquals("maintenance", error.userMessage())
    }
}
