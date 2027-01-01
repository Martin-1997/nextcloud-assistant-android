package com.zeitlerit.ncassistant.ui.login

import android.app.Activity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.data.auth.AuthRepository
import com.zeitlerit.ncassistant.data.auth.LoginFlowResult
import com.zeitlerit.ncassistant.data.auth.LoginFlowSession
import com.zeitlerit.ncassistant.data.auth.SsoEvent
import com.zeitlerit.ncassistant.data.auth.SsoLoginManager
import com.zeitlerit.ncassistant.data.network.isUnencryptedPublicUrl
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.ui.common.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface LoginUiState {
    data object EnteringServerUrl : LoginUiState

    data object Connecting : LoginUiState

    data object WaitingForBrowserLogin : LoginUiState

    data object Success : LoginUiState

    data class Error(
        val message: UiText,
    ) : LoginUiState
}

@HiltViewModel
class LoginViewModel
    @Inject
    constructor(
        private val authRepository: AuthRepository,
        private val capabilitiesRepository: CapabilitiesRepository,
        private val ssoManager: SsoLoginManager,
        private val savedState: SavedStateHandle,
    ) : ViewModel() {
        var serverUrlInput by mutableStateOf(savedState.get<String>(KEY_INPUT).orEmpty())
            private set

        var uiState by mutableStateOf<LoginUiState>(LoginUiState.EnteringServerUrl)
            private set

        /**
         * The entered address is http:// to a host that may be on the internet: the
         * login waits for the user to confirm sending everything unencrypted.
         */
        var unencryptedWarning by mutableStateOf(false)
            private set

        /** Null until the (blocking) package manager check has completed. */
        var filesAppAvailable by mutableStateOf<Boolean?>(null)
            private set

        /** One-shot: open this URL in a custom tab (not re-sent on rotation). */
        private val _openBrowser = Channel<String>(Channel.BUFFERED)
        val openBrowser: Flow<String> = _openBrowser.receiveAsFlow()

        private var loginJob: Job? = null

        init {
            viewModelScope.launch { filesAppAvailable = ssoManager.isFilesAppInstalled() }
            viewModelScope.launch {
                ssoManager.events.collect { event ->
                    when (event) {
                        is SsoEvent.AccountPicked -> {
                            loginJob?.cancel()
                            authRepository.completeSsoLogin(event.credentials)
                            loadCapabilities()
                            uiState = LoginUiState.Success
                        }
                        is SsoEvent.Error -> uiState = LoginUiState.Error(UiText.Raw(event.message))
                        SsoEvent.Cancelled -> uiState = LoginUiState.EnteringServerUrl
                    }
                    ssoManager.consumeEvent()
                }
            }
            resumePendingLogin()
        }

        /** The process may have been killed while the user was in the browser. */
        private fun resumePendingLogin() {
            val server = savedState.get<String>(KEY_SERVER) ?: return
            val endpoint = savedState.get<String>(KEY_ENDPOINT) ?: return
            val token = savedState.get<String>(KEY_TOKEN) ?: return
            val loginUrl = savedState.get<String>(KEY_LOGIN_URL) ?: return
            uiState = LoginUiState.WaitingForBrowserLogin
            loginJob = viewModelScope.launch { awaitLogin(authRepository.resumeLoginFlow(server, endpoint, token, loginUrl)) }
        }

        fun startSsoLogin(activity: Activity) = ssoManager.pickAccount(activity)

        fun onServerUrlChanged(value: String) {
            serverUrlInput = value
            savedState[KEY_INPUT] = value
            unencryptedWarning = false
        }

        /**
         * Starts Login Flow v2. An http:// address outside the local network first
         * shows [unencryptedWarning]; the login only proceeds with [allowUnencrypted].
         */
        @Suppress("TooGenericExceptionCaught")
        fun startLogin(allowUnencrypted: Boolean = false) {
            if (serverUrlInput.isBlank()) {
                uiState = LoginUiState.Error(UiText.Res(R.string.login_error_invalid_url))
                return
            }
            if (!allowUnencrypted && isUnencryptedPublicUrl(authRepository.normalizeServerUrl(serverUrlInput))) {
                unencryptedWarning = true
                return
            }
            unencryptedWarning = false
            loginJob?.cancel()
            uiState = LoginUiState.Connecting
            loginJob =
                viewModelScope.launch {
                    try {
                        val session = authRepository.beginLoginFlow(serverUrlInput)
                        savedState[KEY_SERVER] = session.serverUrl
                        savedState[KEY_ENDPOINT] = session.pollEndpoint
                        savedState[KEY_TOKEN] = session.pollToken
                        savedState[KEY_LOGIN_URL] = session.browserLoginUrl
                        uiState = LoginUiState.WaitingForBrowserLogin
                        _openBrowser.send(session.browserLoginUrl)
                        awaitLogin(session)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        uiState = LoginUiState.Error(e.message?.let(UiText::Raw) ?: UiText.Res(R.string.login_error_generic))
                    }
                }
        }

        private suspend fun awaitLogin(session: LoginFlowSession) {
            val result = authRepository.awaitCompletion(session)
            clearPendingLogin()
            uiState =
                when (result) {
                    is LoginFlowResult.Success -> {
                        loadCapabilities()
                        LoginUiState.Success
                    }
                    is LoginFlowResult.TimedOut -> LoginUiState.Error(UiText.Res(R.string.login_error_timeout))
                    is LoginFlowResult.Error -> LoginUiState.Error(UiText.Raw(result.message))
                }
        }

        private suspend fun loadCapabilities() {
            authRepository.currentCredentials()?.let { capabilitiesRepository.showAccount(it.accountId) }
            capabilitiesRepository.refresh()
        }

        private fun clearPendingLogin() {
            listOf(KEY_SERVER, KEY_ENDPOINT, KEY_TOKEN, KEY_LOGIN_URL).forEach { savedState.remove<String>(it) }
        }

        fun retry() {
            loginJob?.cancel()
            clearPendingLogin()
            uiState = LoginUiState.EnteringServerUrl
        }

        private companion object {
            const val KEY_INPUT = "login_input"
            const val KEY_SERVER = "login_server"
            const val KEY_ENDPOINT = "login_endpoint"
            const val KEY_TOKEN = "login_token"
            const val KEY_LOGIN_URL = "login_url"
        }
    }
