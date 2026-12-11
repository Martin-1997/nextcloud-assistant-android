package com.zeitlerit.ncassistant.data.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class AuthInterceptorTest {
    @Test
    fun `requests are moved onto the stored server`() {
        val url = "https://dynamic.invalid/ocs/v2.php/apps/assistant/api/v1/tasks?taskTypeId=a%3Ab".toHttpUrl()
        val rewritten = rewriteUrl(url, "http://10.0.2.2:18081".toHttpUrl())
        assertEquals("http://10.0.2.2:18081/ocs/v2.php/apps/assistant/api/v1/tasks?taskTypeId=a%3Ab", rewritten.toString())
    }

    @Test
    fun `a server sub path is kept`() {
        val url = "https://dynamic.invalid/ocs/v2.php/cloud/user".toHttpUrl()
        val rewritten = rewriteUrl(url, "https://example.com/nextcloud".toHttpUrl())
        assertEquals("https://example.com/nextcloud/ocs/v2.php/cloud/user", rewritten.toString())
    }
}
