package com.zeitlerit.ncassistant.data.auth

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Extracted so AuthRepository can be constructed in a plain JVM unit test
 *  against an in-memory fake — the real store needs an Android Context and
 *  the Android Keystore, which aren't available there. */
interface CredentialStorage {
    fun save(credentials: Credentials)

    fun load(): Credentials?

    fun clear()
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

        override fun save(credentials: Credentials) {
            file.write(Json.encodeToString(credentials).encodeToByteArray())
            // Never fall back to an older account later.
            deleteLegacy()
        }

        override fun load(): Credentials? =
            if (file.exists) {
                orSignedOut("stored") { Json.decodeFromString<Credentials>(file.read().decodeToString()) }
            } else {
                migrate()
            }

        override fun clear() {
            // Synchronous: a process kill right after sign-out must not resurrect the session.
            file.delete()
            deleteLegacy()
            check(!file.exists && !legacy.exists) { "Could not delete the stored credentials" }
        }

        /** Takes over the credentials of versions up to 0.2.0. */
        private fun migrate(): Credentials? {
            if (!legacy.exists) return null
            val credentials = orSignedOut("previous version's") { legacy.read() } ?: return null
            // If this fails the user stays signed in, and the next start tries again.
            orSignedOut("migrated") { save(credentials) }
            return credentials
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
