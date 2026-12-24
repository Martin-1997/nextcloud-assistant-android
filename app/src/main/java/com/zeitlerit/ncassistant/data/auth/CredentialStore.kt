package com.zeitlerit.ncassistant.data.auth

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Extracted so AuthRepository can be constructed in a plain JVM unit test
 *  against an in-memory fake — EncryptedSharedPreferences needs a real
 *  Android Context, which isn't available there. */
interface CredentialStorage {
    fun save(credentials: Credentials)

    fun load(): Credentials?

    fun clear()
}

/**
 * Keystore-backed storage. No plaintext
 * ever touches disk; the master key itself lives in the Android Keystore,
 * which works identically on GrapheneOS (no Play Services involved).
 *
 * The key and the encrypted preferences are created on first use, not when the
 * object is constructed (which Hilt may do on the main thread). The app reads
 * the credentials through [CachingCredentialStorage].
 */
@Singleton
class CredentialStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : CredentialStorage {
        private val prefs by lazy {
            val masterKey =
                MasterKey
                    .Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }

        override fun save(credentials: Credentials) {
            prefs
                .edit()
                .putString(KEY_SERVER_URL, credentials.serverUrl)
                .putString(KEY_USERNAME, credentials.username)
                .putString(KEY_APP_PASSWORD, credentials.appPassword)
                .putBoolean(KEY_IS_SSO, credentials.isSso)
                .commit()
                .also { check(it) { "Could not store the credentials" } }
        }

        override fun load(): Credentials? {
            val serverUrl = prefs.getString(KEY_SERVER_URL, null) ?: return null
            val username = prefs.getString(KEY_USERNAME, null) ?: return null
            val appPassword = prefs.getString(KEY_APP_PASSWORD, null) ?: return null
            val isSso = prefs.getBoolean(KEY_IS_SSO, false)
            return Credentials(serverUrl, username, appPassword, isSso)
        }

        override fun clear() {
            // Synchronous: a process kill right after sign-out must not resurrect the session.
            check(prefs.edit().clear().commit()) { "Could not delete the stored credentials" }
        }

        private companion object {
            const val PREFS_FILE = "assistant_credentials"
            const val KEY_SERVER_URL = "server_url"
            const val KEY_USERNAME = "username"
            const val KEY_APP_PASSWORD = "app_password"
            const val KEY_IS_SSO = "is_sso"
        }
    }
