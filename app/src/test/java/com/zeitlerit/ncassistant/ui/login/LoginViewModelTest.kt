@file:OptIn(ExperimentalCoroutinesApi::class)

package com.zeitlerit.ncassistant.ui.login

import com.zeitlerit.ncassistant.MainDispatcherRule
import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.data.auth.AuthRepository
import com.zeitlerit.ncassistant.data.auth.Credentials
import com.zeitlerit.ncassistant.data.auth.SsoEvent
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.fakes.FakeCredentialStore
import com.zeitlerit.ncassistant.fakes.FakeSsoAccountManager
import com.zeitlerit.ncassistant.fakes.FakeSsoLoginManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * AuthRepository.beginLoginFlow() builds its own Retrofit client for
 * whatever server URL the user typed, so it can't be swapped out here the
 * way the AssistantApi dependency can — see
 * AuthRepositoryTest (which drives AuthRepository.awaitCompletion directly
 * against a FakeLoginFlowV2Api) for coverage of the actual Login Flow v2
 * polling behavior. This class covers the pure, network-free branches of
 * LoginViewModel's state machine, plus the Files-app SSO event handling
 * (issue #2) via FakeSsoLoginManager.emit().
 */
class LoginViewModelTest {
    // LoginViewModel's init{} collects NextcloudSsoManager.events, which
    // needs Dispatchers.Main initialized even though these tests never
    // trigger an SSO event.
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val credentialStore = FakeCredentialStore()
    private val server = TestServer()
    private val capabilitiesRepository = CapabilitiesRepository(server.api)

    @After
    fun tearDown() = server.close()

    private val ssoAccountManager = FakeSsoAccountManager()
    private val ssoLoginManager = FakeSsoLoginManager()

    private fun viewModel(): LoginViewModel =
        LoginViewModel(
            AuthRepository(credentialStore, ssoAccountManager),
            capabilitiesRepository,
            ssoLoginManager,
            androidx.lifecycle.SavedStateHandle(),
        )

    @Test
    fun `blank server url is rejected without contacting the repository`() {
        val viewModel = viewModel()
        viewModel.onServerUrlChanged("   ")

        viewModel.startLogin()

        assertTrue(viewModel.uiState is LoginUiState.Error)
    }

    @Test
    fun `an http address on the internet asks for confirmation before logging in`() {
        val viewModel = viewModel()
        viewModel.onServerUrlChanged("http://cloud.example.com")

        viewModel.startLogin()

        assertTrue(viewModel.unencryptedWarning)
        assertEquals(LoginUiState.EnteringServerUrl, viewModel.uiState)

        viewModel.startLogin(allowUnencrypted = true)

        assertFalse(viewModel.unencryptedWarning)
        assertEquals(LoginUiState.Connecting, viewModel.uiState)
    }

    @Test
    fun `editing the address dismisses the warning`() {
        val viewModel = viewModel()
        viewModel.onServerUrlChanged("http://cloud.example.com")
        viewModel.startLogin()

        viewModel.onServerUrlChanged("https://cloud.example.com")

        assertFalse(viewModel.unencryptedWarning)
    }

    @Test
    fun `https and local http addresses log in without a warning`() {
        listOf("cloud.example.com", "https://cloud.example.com", "http://192.168.1.10", "http://10.0.2.2:18081").forEach { url ->
            val viewModel = viewModel()
            viewModel.onServerUrlChanged(url)

            viewModel.startLogin()

            assertFalse(url, viewModel.unencryptedWarning)
            assertEquals(url, LoginUiState.Connecting, viewModel.uiState)
        }
    }

    @Test
    fun `retry resets back to entering the server url`() {
        val viewModel = viewModel()
        viewModel.onServerUrlChanged("")
        viewModel.startLogin()

        viewModel.retry()

        assertEquals(LoginUiState.EnteringServerUrl, viewModel.uiState)
    }

    @Test
    fun `filesAppAvailable reflects the SSO manager's installed check once it completes`() =
        runTest(mainDispatcherRule.testDispatcher) {
            ssoLoginManager.filesAppInstalled = true
            val viewModel = viewModel()

            advanceUntilIdle()

            assertEquals(true, viewModel.filesAppAvailable)
        }

    @Test
    fun `AccountPicked saves credentials, refreshes the theme, moves to Success, and consumes the event`() =
        runTest(mainDispatcherRule.testDispatcher) {
            server.enqueue(
                "GET /ocs/v2.php/cloud/capabilities",
                TestServer.ocs("""{"capabilities":{"theming":{"color":"#112233","color-text":"#ffffff"}}}"""),
            )
            val credentials = Credentials("https://cloud.example.com", "alice", "sso-token-123", isSso = true)
            val viewModel = viewModel()

            ssoLoginManager.emit(SsoEvent.AccountPicked(credentials))
            // The theme refresh does real I/O against the TestServer, so keep
            // running the test dispatcher until its continuation has resumed.
            val deadline = System.currentTimeMillis() + 5_000
            while (viewModel.uiState != LoginUiState.Success && System.currentTimeMillis() < deadline) {
                advanceUntilIdle()
                Thread.sleep(10)
            }

            assertEquals(credentials, credentialStore.load())
            assertEquals("#112233", capabilitiesRepository.colors.value?.primaryHex)
            assertEquals(LoginUiState.Success, viewModel.uiState)
            assertEquals(1, ssoLoginManager.consumeEventCallCount)
        }

    @Test
    fun `Error moves to an Error state with the event's message`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val viewModel = viewModel()

            ssoLoginManager.emit(SsoEvent.Error("Nextcloud app not installed"))
            advanceUntilIdle()

            assertEquals(
                LoginUiState.Error(
                    com.zeitlerit.ncassistant.ui.common.UiText
                        .Raw("Nextcloud app not installed"),
                ),
                viewModel.uiState,
            )
            assertEquals(1, ssoLoginManager.consumeEventCallCount)
        }

    @Test
    fun `Cancelled resets back to entering the server url`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val viewModel = viewModel()
            viewModel.onServerUrlChanged("   ")
            viewModel.startLogin()
            assertTrue(viewModel.uiState is LoginUiState.Error)

            ssoLoginManager.emit(SsoEvent.Cancelled)
            advanceUntilIdle()

            assertEquals(LoginUiState.EnteringServerUrl, viewModel.uiState)
            assertEquals(1, ssoLoginManager.consumeEventCallCount)
        }
}
