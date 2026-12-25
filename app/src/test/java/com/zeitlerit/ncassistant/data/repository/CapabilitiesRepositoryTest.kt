package com.zeitlerit.ncassistant.data.repository

import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.domain.AppVersion
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilitiesRepositoryTest {
    private val server = TestServer()

    @After
    fun tearDown() = server.close()

    private fun capabilities(assistant: String) =
        TestServer.ocs(
            """{"version":{"major":35,"minor":0,"micro":2,"string":"35.0.2"},
               "capabilities":{"theming":{"color":"#00679e","color-text":"#ffffff"},"assistant":$assistant}}""",
        )

    @Test
    fun `server major and Assistant version are read after login`() =
        runBlocking {
            server.enqueue("GET /ocs/v2.php/cloud/capabilities", capabilities("""{"version":"4.2.0","enabled":true}"""))
            val repo = CapabilitiesRepository(server.api)
            repo.refresh()
            val info = repo.serverInfo.value!!
            assertEquals(35, info.serverMajor)
            assertEquals(AppVersion(4, 2, 0), info.assistantVersion)
            assertTrue(info.isAssistantUsable)
            assertEquals("#00679e", repo.colors.value?.primaryHex)
        }

    @Test
    fun `a disabled Assistant is reported`() =
        runBlocking {
            server.enqueue("GET /ocs/v2.php/cloud/capabilities", capabilities("""{"version":"3.5.2","enabled":false}"""))
            val repo = CapabilitiesRepository(server.api)
            repo.refresh()
            assertFalse(repo.serverInfo.value!!.isAssistantUsable)
            assertTrue(
                repo.serverInfo.value!!
                    .enabledFeatures
                    .isNotEmpty(),
            )
        }

    @Test
    fun `switching accounts never shows the other server's values`() =
        runBlocking {
            server.enqueue("GET /ocs/v2.php/cloud/capabilities", capabilities("""{"version":"4.2.0","enabled":true}"""))
            val repo = CapabilitiesRepository(server.api)
            repo.showAccount("alice")
            repo.refresh()

            repo.showAccount("bob")
            assertNull(repo.serverInfo.value)
            assertNull(repo.colors.value)

            repo.showAccount("alice")
            assertEquals("#00679e", repo.colors.value?.primaryHex)
            assertEquals(35, repo.serverInfo.value?.serverMajor)

            // Signed out: nothing is remembered.
            repo.clear()
            repo.showAccount("alice")
            assertNull(repo.colors.value)
        }
}
