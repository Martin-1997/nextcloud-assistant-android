package com.zeitlerit.ncassistant.data.auth

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.zeitlerit.ncassistant.data.cache.OfflineCache
import com.zeitlerit.ncassistant.data.local.CachedFiles
import com.zeitlerit.ncassistant.data.local.TaskShortcuts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import javax.inject.Inject
import javax.inject.Singleton

class LoginFlowSession(
    val serverUrl: String,
    internal val api: LoginFlowV2Api,
    internal val pollToken: String,
    val pollEndpoint: String,
    val browserLoginUrl: String,
)

sealed interface LoginFlowResult {
    data class Success(
        val credentials: Credentials,
    ) : LoginFlowResult

    data object TimedOut : LoginFlowResult

    data class Error(
        val message: String,
    ) : LoginFlowResult
}

@Singleton
class AuthRepository
    @Inject
    constructor(
        private val credentialStore: CredentialStorage,
        private val ssoManager: SsoAccountManager,
        private val cachedFiles: CachedFiles = CachedFiles.None,
        private val taskShortcuts: TaskShortcuts = TaskShortcuts.None,
        private val offlineCache: OfflineCache = OfflineCache.None,
    ) {
        /** The active account. */
        fun currentCredentials(): Credentials? = credentialStore.load()

        /** All signed-in accounts. */
        fun accounts(): List<Credentials> = credentialStore.accounts()

        /** Makes another signed-in account the active one (see [Credentials.accountId]). */
        fun selectAccount(accountId: String) = credentialStore.select(accountId)

        /**
         * Signs out of the active account: removes its credentials, what the SSO library
         * stored for it, the cached files (opened/shared task outputs, recordings), the
         * launcher shortcuts for its task types and its offline data.
         * If other accounts are signed in, one of them becomes active.
         */
        fun signOut() {
            val removed = credentialStore.load()
            credentialStore.clear()
            if (credentialStore.accounts().none { it.isSso }) {
                ssoManager.clearAccount()
            } else if (removed?.isSso == true) {
                ssoManager.removeAccount(removed.ssoAccountName)
            }
            runCatching { cachedFiles.deleteAll() }
            runCatching { taskShortcuts.clear() }
            // After the credentials: from then on nothing is stored for the account any more.
            removed?.let(offlineCache::delete)
        }

        /** Stores an account picked through the Files app (see [Credentials.isSso]). */
        fun completeSsoLogin(credentials: Credentials) = credentialStore.save(credentials)

        /**
         * Normalizes a user-entered server address (adds https:// if missing,
         * strips a trailing slash) and starts a Login Flow v2 session against
         * it. Throws on network/parse errors — the caller (ViewModel) turns
         * that into a user-facing error message.
         */
        suspend fun beginLoginFlow(rawServerUrl: String): LoginFlowSession {
            val serverUrl = normalizeServerUrl(rawServerUrl)
            val response = buildLoginFlowApi(serverUrl).initiate()
            // Never follow server-supplied URLs to another host or a weaker scheme:
            // the app password is exchanged at pollEndpoint and later used against
            // the stored server URL.
            requireSameOrigin(serverUrl, response.poll.endpoint, "poll endpoint")
            requireSameOrigin(serverUrl, response.login, "login page")
            return resumeLoginFlow(serverUrl, response.poll.endpoint, response.poll.token, response.login)
        }

        /** Recreates a session from saved state (e.g. after process death while in the browser). */
        fun resumeLoginFlow(
            serverUrl: String,
            pollEndpoint: String,
            pollToken: String,
            browserLoginUrl: String,
        ) = LoginFlowSession(
            serverUrl = serverUrl,
            api = buildLoginFlowApi(serverUrl),
            pollToken = pollToken,
            pollEndpoint = pollEndpoint,
            browserLoginUrl = browserLoginUrl,
        )

        /**
         * Polls until the user completes the browser login, the given timeout
         * elapses, or a non-recoverable error occurs. Per the Login Flow v2
         * protocol, 404 means "not done yet"; any other error status aborts.
         */
        @Suppress("TooGenericExceptionCaught")
        suspend fun awaitCompletion(
            session: LoginFlowSession,
            pollIntervalMillis: Long = DEFAULT_POLL_INTERVAL_MS,
            timeoutMillis: Long = DEFAULT_LOGIN_TIMEOUT_MS,
        ): LoginFlowResult =
            try {
                val credentials =
                    withTimeoutOrNull(timeoutMillis) {
                        var result: Credentials? = null
                        while (result == null) {
                            val response = session.api.poll(session.pollEndpoint, session.pollToken)
                            val body = response.body()
                            when {
                                response.isSuccessful && body != null ->
                                    result =
                                        Credentials(
                                            serverUrl = trustedServerUrl(session.serverUrl, body.server),
                                            username = body.loginName,
                                            appPassword = body.appPassword,
                                        )
                                response.code() == HTTP_NOT_FOUND -> delay(pollIntervalMillis)
                                else -> throw LoginFlowException("Login failed (HTTP ${response.code()})")
                            }
                        }
                        result
                    }
                if (credentials != null) {
                    credentialStore.save(credentials)
                    LoginFlowResult.Success(credentials)
                } else {
                    LoginFlowResult.TimedOut
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LoginFlowResult.Error(e.message ?: "Unknown error")
            }

        internal fun normalizeServerUrl(input: String): String {
            val trimmed = input.trim().trimEnd('/')
            return if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }

        private fun buildLoginFlowApi(serverUrl: String): LoginFlowV2Api {
            val json = Json { ignoreUnknownKeys = true }
            // No redirects: an HTTPS endpoint must not be able to move the exchange elsewhere.
            val okHttpClient =
                OkHttpClient
                    .Builder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build()
            val retrofit =
                Retrofit
                    .Builder()
                    .baseUrl("$serverUrl/")
                    .client(okHttpClient)
                    .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                    .build()
            return retrofit.create(LoginFlowV2Api::class.java)
        }

        private companion object {
            const val HTTP_NOT_FOUND = 404
            const val DEFAULT_POLL_INTERVAL_MS = 1_500L
            const val DEFAULT_LOGIN_TIMEOUT_MS = 10 * 60 * 1_000L
        }
    }

class LoginFlowException(
    message: String,
) : Exception(message)

/**
 * Throws unless [url] is an http(s) URL on the same host and port as [serverUrl]
 * whose scheme is not weaker (no https -> http downgrade).
 */
internal fun requireSameOrigin(
    serverUrl: String,
    url: String,
    what: String,
) {
    if (!isSameOriginNoDowngrade(serverUrl, url)) {
        throw LoginFlowException("The server returned an untrusted $what ($url). Check the server's overwrite.cli.url setting.")
    }
}

internal fun isSameOriginNoDowngrade(
    serverUrl: String,
    url: String,
): Boolean {
    val base = serverUrl.toHttpUrlOrNull()
    val candidate = url.toHttpUrlOrNull()
    if (base == null || candidate == null) return false
    val sameHost = candidate.host.equals(base.host, ignoreCase = true)
    val noDowngrade = !base.isHttps || candidate.isHttps
    // Same scheme must also mean same port; an http -> https upgrade may change it.
    val portOk = candidate.scheme != base.scheme || candidate.port == base.port
    return sameHost && noDowngrade && portOk
}

/**
 * The server URL to store: the one returned by the server (it may include a
 * sub-path) only if it passes the same-origin check, otherwise what the user typed.
 */
internal fun trustedServerUrl(
    enteredUrl: String,
    returnedUrl: String,
): String {
    val returned = returnedUrl.trim().trimEnd('/')
    return if (isSameOriginNoDowngrade(enteredUrl, returned)) returned else enteredUrl
}
