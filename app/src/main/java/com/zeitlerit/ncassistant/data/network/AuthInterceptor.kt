package com.zeitlerit.ncassistant.data.network

import com.zeitlerit.ncassistant.data.auth.CredentialStorage
import com.zeitlerit.ncassistant.data.auth.Credentials
import com.zeitlerit.ncassistant.data.auth.UnauthorizedListener
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import okhttp3.Credentials as OkHttpBasicCredentials

/**
 * Retrofit is built once with a placeholder base URL, because the account's
 * server is only known after login. This interceptor rewrites every request to
 * the stored server (including a sub-path such as `https://host/nextcloud`) and
 * authenticates it:
 *
 * - Login Flow v2: HTTP Basic auth with the app password, plus
 *   `OCS-APIRequest: true` (which also satisfies Nextcloud's CSRF check).
 * - Files-app SSO: the request is handed to [SsoNetworkClient], which performs
 *   it inside the Nextcloud Files app over AIDL.
 *
 * A 401 is reported to [UnauthorizedListener], which ends the session if the
 * credentials really stopped working (revoked app password, removed account).
 */
class AuthInterceptor
    @Inject
    constructor(
        private val credentialStore: CredentialStorage,
        private val ssoNetworkClient: SsoNetworkClient,
        private val unauthorizedListener: UnauthorizedListener,
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val original = chain.request()
            val credentials = credentialStore.load() ?: return chain.proceed(original)
            if (credentials.isSso) {
                // The Files app prefixes the account's server URL (with any sub-path)
                // itself, so only the path of the original request is used. The SSO
                // library adds OCS-APIRequest itself and fails if it is already present.
                return ssoNetworkClient
                    .execute(original.newBuilder().header("Accept", "application/json").build(), credentials.ssoAccountName)
                    .also { report(it, credentials) }
            }

            val serverUrl = credentials.serverUrl.toHttpUrlOrNull() ?: return chain.proceed(original)
            val rewrittenUrl = rewriteUrl(original.url, serverUrl)

            val authenticated =
                original
                    .newBuilder()
                    .url(rewrittenUrl)
                    .header("Authorization", OkHttpBasicCredentials.basic(credentials.username, credentials.appPassword))
                    .header("OCS-APIRequest", "true")
                    .header("Accept", "application/json")
                    .build()
            return chain.proceed(authenticated).also { report(it, credentials) }
        }

        private fun report(
            response: Response,
            credentials: Credentials,
        ) {
            if (response.code == HTTP_UNAUTHORIZED) unauthorizedListener.onUnauthorized(credentials)
        }

        private companion object {
            const val HTTP_UNAUTHORIZED = 401
        }
    }

/** Moves [url] (built against the placeholder base URL) onto [server], keeping a server sub-path. */
internal fun rewriteUrl(
    url: HttpUrl,
    server: HttpUrl,
): HttpUrl {
    val builder =
        url
            .newBuilder()
            .scheme(server.scheme)
            .host(server.host)
            .port(server.port)
            .encodedPath("/")
    server.pathSegments.filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
    url.encodedPathSegments.filter { it.isNotEmpty() }.forEach { builder.addEncodedPathSegment(it) }
    return builder.build()
}
