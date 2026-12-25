package com.zeitlerit.ncassistant.data.auth

import kotlinx.serialization.Serializable

/**
 * Server URL is stored without a trailing slash.
 *
 * [appPassword] is a device-specific Nextcloud app password when
 * [isSso] is false (from Login Flow v2) — usable directly as an HTTP Basic
 * Auth password. When [isSso] is true, it's the token vended by the
 * Android-SingleSignOn library instead, which is NOT a usable server
 * credential on its own (confirmed against the library's own source: the
 * Nextcloud Files app matches it against the calling app's package
 * namespace and performs the actual authenticated request itself, in its
 * own process, over AIDL) — [com.zeitlerit.ncassistant.data.network.AuthInterceptor]
 * routes requests through [com.zeitlerit.ncassistant.data.network.SsoNetworkClient]
 * instead of Basic Auth whenever this is true.
 */
@Serializable
data class Credentials(
    val serverUrl: String,
    val username: String,
    val appPassword: String,
    val isSso: Boolean = false,
    /**
     * SSO only: the account's name in the Files app. Null for logins made before the
     * app supported several accounts; those use the SSO library's "current" account.
     */
    val ssoAccountName: String? = null,
) {
    /** Identifies the account; stays the same when it logs in again. */
    val accountId: String get() = "$username@$serverUrl"
}
