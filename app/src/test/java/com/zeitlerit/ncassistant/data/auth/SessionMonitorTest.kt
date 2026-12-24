package com.zeitlerit.ncassistant.data.auth

import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.domain.ServerInfo
import com.zeitlerit.ncassistant.fakes.FakeCredentialStore
import com.zeitlerit.ncassistant.fakes.FakeSsoAccountManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionMonitorTest {
    private val server = TestServer()
    private val credentialStore = FakeCredentialStore()
    private val ssoAccountManager = FakeSsoAccountManager()
    private val capabilities = CapabilitiesRepository(server.api)
    private val monitor =
        SessionMonitor(
            AuthRepository(credentialStore, ssoAccountManager),
            { server.api },
            { capabilities },
            CoroutineScope(Dispatchers.Unconfined),
        )

    private val credentials = Credentials("https://cloud.example.com", "alice", "app-password")

    @After
    fun tearDown() = server.close()

    private fun currentUserReturns(code: Int) =
        server.enqueue(
            "GET /ocs/v2.php/cloud/user",
            if (code == 200) TestServer.ocs("""{"id":"alice","displayname":"Alice"}""") else """{"message":"Unauthorized"}""",
            code,
        )

    @Test
    fun `a confirmed 401 signs out and reports the expired session`() =
        runBlocking {
            credentialStore.save(credentials)
            capabilities.update(ServerInfo(serverMajor = 35, assistantVersion = null, assistantEnabled = false))
            currentUserReturns(401)

            monitor.verify(credentials)

            assertNull(credentialStore.load())
            assertTrue(ssoAccountManager.cleared)
            assertNull(capabilities.serverInfo.value)
            assertTrue(monitor.expired.value)
        }

    @Test
    fun `a 401 the session check does not confirm keeps the session`() =
        runBlocking {
            credentialStore.save(credentials)
            currentUserReturns(200)

            monitor.verify(credentials)

            assertEquals(credentials, credentialStore.load())
            assertFalse(monitor.expired.value)
        }

    @Test
    fun `a failing session check that is not a 401 keeps the session`() =
        runBlocking {
            credentialStore.save(credentials)
            currentUserReturns(503)

            monitor.verify(credentials)

            assertEquals(credentials, credentialStore.load())
            assertFalse(monitor.expired.value)
        }

    @Test
    fun `a 401 for credentials that were replaced meanwhile is ignored`() =
        runBlocking {
            val newCredentials = credentials.copy(appPassword = "new-password")
            credentialStore.save(newCredentials)

            monitor.verify(credentials)

            assertEquals(newCredentials, credentialStore.load())
            assertTrue(server.requestsTo("GET /ocs/v2.php/cloud/user").isEmpty())
        }

    @Test
    fun `acknowledging clears the expired flag`() =
        runBlocking {
            credentialStore.save(credentials)
            currentUserReturns(401)
            monitor.verify(credentials)

            monitor.acknowledge()

            assertFalse(monitor.expired.value)
        }
}
