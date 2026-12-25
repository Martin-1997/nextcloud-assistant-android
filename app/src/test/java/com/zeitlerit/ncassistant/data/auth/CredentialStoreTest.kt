@file:Suppress("DEPRECATION") // the library versions up to 0.2.0 used

package com.zeitlerit.ncassistant.data.auth

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeitlerit.ncassistant.fakes.FakeAndroidKeyStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CredentialStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = File(context.noBackupFilesDir, "credentials")
    private val legacyFile = File(context.dataDir, "shared_prefs/assistant_credentials.xml")

    private val alice = Credentials("https://cloud.example.com/nextcloud", "älice@example.com", "app-password-123")
    private val bob = Credentials("https://other.example.com", "bob", "token", isSso = true)

    @Before
    fun setUp() = FakeAndroidKeyStore.install()

    @After
    fun tearDown() = FakeAndroidKeyStore.uninstall()

    /** A new instance, as after a restart of the app. */
    private fun store() = CredentialStore(context)

    /** Exactly what CredentialStore.save did up to version 0.2.0. */
    private fun saveLikeVersion020(credentials: Credentials) {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences
            .create(
                context,
                "assistant_credentials",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            ).edit()
            .putString("server_url", credentials.serverUrl)
            .putString("username", credentials.username)
            .putString("app_password", credentials.appPassword)
            .putBoolean("is_sso", credentials.isSso)
            .commit()
    }

    @Test
    fun `credentials survive a restart and are not stored in plain text`() {
        store().save(alice)

        assertEquals(alice, store().load())
        val raw = file.readBytes().decodeToString()
        listOf(alice.serverUrl, alice.username, alice.appPassword).forEach { assertFalse(it in raw) }
    }

    @Test
    fun `several accounts survive a restart and signing out removes only the active one`() {
        store().save(alice)
        store().save(bob)
        assertEquals(bob, store().load())

        store().select(alice.accountId)
        assertEquals(alice, store().load())
        assertEquals(listOf(alice, bob), store().accounts())

        store().clear()
        assertEquals(bob, store().load())
        assertEquals(listOf(bob), store().accounts())

        store().clear()
        assertNull(store().load())
        assertFalse(file.exists())
    }

    @Test
    fun `logging in again replaces the account instead of adding it twice`() {
        store().save(alice)
        store().save(bob)
        val renewed = alice.copy(appPassword = "new-password")

        store().save(renewed)

        assertEquals(listOf(renewed, bob), store().accounts())
        assertEquals(renewed, store().load())
    }

    @Test
    fun `selecting an unknown account changes nothing`() {
        store().save(alice)

        store().select("nobody@https://cloud.example.com")

        assertEquals(alice, store().load())
    }

    @Test
    fun `the file of a single account is still read`() {
        // What the app wrote before it supported several accounts.
        KeystoreFile(file, "credentials").write(
            """{"serverUrl":"https://cloud.example.com","username":"carol","appPassword":"pw"}""".encodeToByteArray(),
        )
        val carol = Credentials("https://cloud.example.com", "carol", "pw")
        assertEquals(carol, store().load())

        store().save(alice)
        assertEquals(listOf(carol, alice), store().accounts())
    }

    @Test
    fun `clearing signs out for good`() {
        store().save(alice)

        store().clear()

        assertNull(store().load())
        assertFalse(file.exists())
    }

    @Test
    fun `updating from version 0_2_0 keeps the user signed in`() {
        listOf(alice, bob).forEach { credentials ->
            file.delete()
            saveLikeVersion020(credentials)

            assertEquals(credentials, store().load())

            // Moved, not copied: the next start only needs the new file.
            assertFalse(legacyFile.exists())
            assertEquals(setOf("credentials"), FakeAndroidKeyStore.keys.keys)
            assertEquals(credentials, store().load())
        }
    }

    @Test
    fun `an old file of a signed-out user means signed out`() {
        saveLikeVersion020(alice)
        context
            .getSharedPreferences("assistant_credentials", Context.MODE_PRIVATE)
            .run { edit().apply { all.keys.filterNot { it.startsWith("__androidx") }.forEach(::remove) }.commit() }

        assertNull(store().load())
    }

    @Test
    fun `an unreadable old file means signed out and does not block a new login`() {
        saveLikeVersion020(alice)
        FakeAndroidKeyStore.keys.clear()

        assertNull(store().load())

        store().save(bob)
        assertEquals(bob, store().load())
        assertFalse(legacyFile.exists())
    }

    @Test
    fun `signing out also removes credentials that were never migrated`() {
        saveLikeVersion020(alice)

        store().clear()

        assertNull(store().load())
        assertFalse(legacyFile.exists())
    }

    @Test
    fun `a lost key means signed out and does not block a new login`() {
        store().save(alice)
        FakeAndroidKeyStore.keys.clear()

        assertNull(store().load())

        store().save(bob)
        assertEquals(bob, store().load())
    }

    @Test
    fun `a replaced key means signed out`() {
        store().save(alice)
        val encrypted = file.readBytes()
        FakeAndroidKeyStore.keys.clear()
        store().save(alice)
        file.writeBytes(encrypted)

        assertNull(store().load())
    }

    @Test
    fun `a damaged or truncated file means signed out`() {
        store().save(alice)
        val good = file.readBytes()

        file.writeBytes(good.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() })
        assertNull(store().load())

        file.writeBytes(good.copyOf(5))
        assertNull(store().load())

        file.writeBytes(ByteArray(0))
        assertNull(store().load())
        assertTrue(file.exists())
    }
}
