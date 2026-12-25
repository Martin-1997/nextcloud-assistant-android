package com.zeitlerit.ncassistant.data.auth

import com.zeitlerit.ncassistant.data.local.CachedFiles
import com.zeitlerit.ncassistant.fakes.FakeCredentialStore
import com.zeitlerit.ncassistant.fakes.FakeLoginFlowV2Api
import com.zeitlerit.ncassistant.fakes.FakeSsoAccountManager
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Covers AuthRepository.awaitCompletion's actual polling loop by
 *  constructing a [LoginFlowSession] directly against a [FakeLoginFlowV2Api] — bypassing
 *  beginLoginFlow(), which builds its own Retrofit client per server URL
 *  and so isn't itself unit-testable without a real HTTP call. */
class AuthRepositoryTest {
    private val credentialStore = FakeCredentialStore()
    private val ssoAccountManager = FakeSsoAccountManager()
    private val repository = AuthRepository(credentialStore, ssoAccountManager)

    private fun session(api: FakeLoginFlowV2Api) =
        LoginFlowSession(
            serverUrl = "https://cloud.example.com",
            api = api,
            pollToken = "poll-token",
            pollEndpoint = "https://cloud.example.com/login/v2/poll",
            browserLoginUrl = "https://cloud.example.com/login/v2/flow/abc",
        )

    @Test
    fun `awaitCompletion polls through not-done-yet responses to a success and persists credentials`() =
        runTest {
            val api =
                FakeLoginFlowV2Api(
                    mutableListOf(
                        FakeLoginFlowV2Api.notDoneYet(),
                        FakeLoginFlowV2Api.notDoneYet(),
                        FakeLoginFlowV2Api.success("https://cloud.example.com", "alice", "app-password-123"),
                    ),
                )

            val result = repository.awaitCompletion(session(api), pollIntervalMillis = 1)

            check(result is LoginFlowResult.Success)
            assertEquals(Credentials("https://cloud.example.com", "alice", "app-password-123"), result.credentials)
            assertEquals(3, api.pollCallCount)
            assertEquals(Credentials("https://cloud.example.com", "alice", "app-password-123"), credentialStore.load())
        }

    @Test
    fun `awaitCompletion stops on error statuses other than 404`() =
        runTest {
            val api =
                FakeLoginFlowV2Api(
                    mutableListOf(retrofit2.Response.error(500, "".toResponseBody(null))),
                )

            val result = repository.awaitCompletion(session(api), pollIntervalMillis = 1)

            check(result is LoginFlowResult.Error)
            assertEquals(1, api.pollCallCount)
            assertNull(credentialStore.load())
        }

    @Test
    fun `awaitCompletion keeps the entered https URL when the server reports http`() =
        runTest {
            val api =
                FakeLoginFlowV2Api(
                    mutableListOf(FakeLoginFlowV2Api.success("http://cloud.example.com", "alice", "pw")),
                )

            val result = repository.awaitCompletion(session(api), pollIntervalMillis = 1)

            check(result is LoginFlowResult.Success)
            assertEquals("https://cloud.example.com", result.credentials.serverUrl)
        }

    @Test
    fun `awaitCompletion times out if the browser login never completes`() =
        runTest {
            val api = FakeLoginFlowV2Api(MutableList(LARGE_POLL_BUDGET) { FakeLoginFlowV2Api.notDoneYet() })

            val result = repository.awaitCompletion(session(api), pollIntervalMillis = 1, timeoutMillis = 20)

            assertTrue(result is LoginFlowResult.TimedOut)
            assertNull(credentialStore.load())
        }

    @Test
    fun `awaitCompletion turns a thrown exception into an Error result`() =
        runTest {
            val api = FakeLoginFlowV2Api().apply { pollError = java.io.IOException("connection reset") }

            val result = repository.awaitCompletion(session(api), pollIntervalMillis = 1)

            check(result is LoginFlowResult.Error)
            assertEquals("connection reset", result.message)
        }

    @Test
    fun `signOut clears credentials, the SSO account and the cached files`() {
        var cacheDeleted = false
        val cachedFiles =
            object : CachedFiles {
                override fun deleteStale(maxAgeMillis: Long) = Unit

                override fun deleteAll() {
                    cacheDeleted = true
                }
            }
        val repository = AuthRepository(credentialStore, ssoAccountManager, cachedFiles)
        credentialStore.save(Credentials("https://cloud.example.com", "alice", "app-password-123"))

        repository.signOut()

        assertNull(credentialStore.load())
        assertTrue(ssoAccountManager.cleared)
        assertTrue(cacheDeleted)
    }

    @Test
    fun `server urls are normalized`() {
        assertEquals("https://cloud.example.com", repository.normalizeServerUrl(" cloud.example.com/ "))
        assertEquals("http://10.0.2.2:18081", repository.normalizeServerUrl("http://10.0.2.2:18081"))
        assertEquals("https://example.com/nextcloud", repository.normalizeServerUrl("https://example.com/nextcloud/"))
    }

    private companion object {
        const val LARGE_POLL_BUDGET = 1_000
    }

    @Test
    fun `signing out of one SSO account keeps the others`() {
        val alice = Credentials("https://a.example.com", "alice", "t", isSso = true, ssoAccountName = "alice@a.example.com")
        val bob = Credentials("https://b.example.com", "bob", "t", isSso = true, ssoAccountName = "bob@b.example.com")
        credentialStore.save(alice)
        credentialStore.save(bob)

        repository.signOut()

        assertEquals(listOf<String?>("bob@b.example.com"), ssoAccountManager.removed)
        assertEquals(alice, repository.currentCredentials())
    }
}
