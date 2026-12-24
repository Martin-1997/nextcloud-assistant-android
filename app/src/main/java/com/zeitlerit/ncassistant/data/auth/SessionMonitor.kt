package com.zeitlerit.ncassistant.data.auth

import com.zeitlerit.ncassistant.data.api.AssistantApi
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.di.ApplicationScope
import dagger.Lazy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Told by the HTTP layer when the server rejected a request's credentials. */
fun interface UnauthorizedListener {
    /** A request authenticated with [credentials] got HTTP 401. */
    fun onUnauthorized(credentials: Credentials)
}

/**
 * Signs the user out when the stored credentials stop working, e.g. because the
 * app password was revoked in Nextcloud's security settings or the account was
 * removed from the Files app (SSO).
 *
 * A single 401 isn't trusted on its own (an endpoint may use it for something
 * else): the session is checked again against `/cloud/user`, and only a 401
 * there ends it. Network errors during that check keep the session.
 *
 * The API and capabilities are [Lazy] because both depend on the OkHttp client,
 * whose [com.zeitlerit.ncassistant.data.network.AuthInterceptor] depends on this.
 */
@Singleton
class SessionMonitor
    @Inject
    constructor(
        private val authRepository: AuthRepository,
        private val api: Lazy<AssistantApi>,
        private val capabilities: Lazy<CapabilitiesRepository>,
        @ApplicationScope private val scope: CoroutineScope,
    ) : UnauthorizedListener {
        private val _expired = MutableStateFlow(false)

        /** True once the session was ended because the server rejected the credentials. */
        val expired: StateFlow<Boolean> = _expired.asStateFlow()

        private val checking = AtomicBoolean(false)

        override fun onUnauthorized(credentials: Credentials) {
            // One check at a time; this also ignores the 401 of the check itself.
            if (!checking.compareAndSet(false, true)) return
            scope.launch {
                try {
                    verify(credentials)
                } finally {
                    checking.set(false)
                }
            }
        }

        /** Ends the session if [credentials] are still the stored ones and the server rejects them. */
        internal suspend fun verify(credentials: Credentials) {
            if (authRepository.currentCredentials() != credentials) return
            if (isRejected()) {
                // The user may have signed in again while the check was running.
                if (authRepository.currentCredentials() != credentials) return
                authRepository.signOut()
                capabilities.get().clear()
                _expired.value = true
            }
        }

        /** The user has seen the notice (or signed in again). */
        fun acknowledge() {
            _expired.value = false
        }

        @Suppress("TooGenericExceptionCaught", "SwallowedException")
        private suspend fun isRejected(): Boolean =
            try {
                api.get().currentUser()
                false
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                e.code() == HTTP_UNAUTHORIZED
            } catch (e: Exception) {
                // Offline, timeouts, unparsable responses: not proof that the credentials are invalid.
                false
            }

        companion object {
            const val HTTP_UNAUTHORIZED = 401
        }
    }
