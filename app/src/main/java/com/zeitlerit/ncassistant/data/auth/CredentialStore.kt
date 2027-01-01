package com.zeitlerit.ncassistant.data.auth

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Extracted so AuthRepository can be constructed in a plain JVM unit test
 *  against an in-memory fake — the real store needs an Android Context and
 *  the Android Keystore, which aren't available there. */
interface CredentialStorage {
    /** Adds the account, or replaces it if it is already stored, and makes it the active one. */
    fun save(credentials: Credentials)

    /** The active account. */
    fun load(): Credentials?

    /** Removes the active account. If there are others, the first of them becomes active. */
    fun clear()

    /** All stored accounts, in the order they were added. */
    fun accounts(): List<Credentials>

    /** Makes a stored account the active one; does nothing if there is no such account. */
    fun select(accountId: String)
}

/** Content of the credentials file. */
@Serializable
internal data class StoredAccounts(
    val accounts: List<Credentials> = emptyList(),
    val activeId: String? = null,
) {
    val active: Credentials? get() = accounts.firstOrNull { it.accountId == activeId } ?: accounts.firstOrNull()

    fun with(credentials: Credentials): StoredAccounts {
        val replaced = accounts.map { if (it.accountId == credentials.accountId) credentials else it }
        return StoredAccounts(if (credentials in replaced) replaced else replaced + credentials, credentials.accountId)
    }

    fun withoutActive(): StoredAccounts {
        val remaining = accounts - setOfNotNull(active)
        return StoredAccounts(remaining, remaining.firstOrNull()?.accountId)
    }

    fun encode(): String = json.encodeToString(this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Before several accounts were supported, the file held just the one. */
        fun decode(content: String): StoredAccounts {
            val element = json.parseToJsonElement(content)
            return if (element is JsonObject && "accounts" in element) {
                json.decodeFromJsonElement(element)
            } else {
                StoredAccounts().with(json.decodeFromJsonElement(element))
            }
        }
    }
}

/**
 * Keystore-backed storage (see [KeystoreFile]). No plaintext ever touches disk;
 * the key lives in the Android Keystore, which works identically on GrapheneOS
 * (no Play Services involved). The file is excluded from backups: without the
 * key, which can't be backed up, it would be useless on another device.
 *
 * Credentials that can't be read count as signed out, so a broken Keystore leads
 * to the login screen instead of a crash loop.
 *
 * Nothing is read when the object is constructed (which Hilt may do on the main
 * thread). The app reads the credentials through [CachingCredentialStorage].
 */
@Singleton
class CredentialStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : CredentialStorage {
        private val file by lazy { KeystoreFile(File(context.noBackupFilesDir, FILE_NAME), KEY_ALIAS) }
        private val legacy = LegacyCredentialReader(context)

        override fun save(credentials: Credentials) = write(stored().with(credentials))

        override fun load(): Credentials? = stored().active

        override fun accounts(): List<Credentials> = stored().accounts

        override fun select(accountId: String) {
            val stored = stored()
            if (stored.accounts.any { it.accountId == accountId }) write(stored.copy(activeId = accountId))
        }

        override fun clear() {
            val remaining = stored().withoutActive()
            if (remaining.accounts.isNotEmpty()) {
                write(remaining)
                return
            }
            // Synchronous: a process kill right after sign-out must not resurrect the session.
            file.delete()
            deleteLegacy()
            check(!file.exists && !legacy.exists) { "Could not delete the stored credentials" }
        }

        private fun write(accounts: StoredAccounts) {
            file.write(accounts.encode().encodeToByteArray())
            // Never fall back to an older account later.
            deleteLegacy()
        }

        private fun stored(): StoredAccounts {
            val accounts = if (file.exists) orSignedOut("stored") { StoredAccounts.decode(file.read().decodeToString()) } else migrate()
            return accounts ?: StoredAccounts()
        }

        /** Takes over the credentials of versions up to 0.2.0. */
        private fun migrate(): StoredAccounts? {
            if (!legacy.exists) return null
            val credentials = orSignedOut("previous version's") { legacy.read() } ?: return null
            val accounts = StoredAccounts().with(credentials)
            // If this fails the user stays signed in, and the next start tries again.
            orSignedOut("migrated") { write(accounts) }
            return accounts
        }

        private fun deleteLegacy() {
            if (legacy.exists) legacy.delete()
        }

        private fun <T> orSignedOut(
            what: String,
            block: () -> T,
        ): T? =
            try {
                block()
            } catch (
                // Keystore bugs surface as all kinds of exceptions, checked and unchecked.
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // Only the type: messages could contain parts of the content.
                Log.w("CredentialStore", "Could not process the $what credentials: ${e.javaClass.name}")
                null
            }

        private companion object {
            const val FILE_NAME = "credentials"
            const val KEY_ALIAS = "credentials"
        }
    }
