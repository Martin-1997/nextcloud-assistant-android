package com.zeitlerit.ncassistant.data.network

import android.content.ContextWrapper
import com.zeitlerit.ncassistant.data.auth.Credentials
import com.zeitlerit.ncassistant.fakes.FakeCredentialStore
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private fun callWithStatus(code: Int): List<Credentials> {
        val reported = mutableListOf<Credentials>()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(code))
            val credentials = Credentials(server.url("/").toString().trimEnd('/'), "alice", "app-password")
            val store = FakeCredentialStore().apply { save(credentials) }
            val interceptor = AuthInterceptor(store, SsoNetworkClient(ContextWrapper(null)), reported::add)
            val client = OkHttpClient.Builder().addInterceptor(interceptor).build()
            client.newCall(Request.Builder().url("https://dynamic.invalid/ocs/v2.php/cloud/user").build()).execute().close()
        }
        return reported
    }

    @Test
    fun `a 401 is reported with the credentials used`() {
        val reported = callWithStatus(401)
        assertEquals(listOf("app-password"), reported.map { it.appPassword })
    }

    @Test
    fun `other statuses are not reported`() {
        assertTrue(callWithStatus(200).isEmpty())
        assertTrue(callWithStatus(403).isEmpty())
        assertTrue(callWithStatus(500).isEmpty())
    }
}
