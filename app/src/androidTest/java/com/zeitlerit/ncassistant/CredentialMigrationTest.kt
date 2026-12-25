@file:Suppress("DEPRECATION") // the library versions up to 0.2.0 used

package com.zeitlerit.ncassistant

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zeitlerit.ncassistant.data.auth.CredentialStore
import com.zeitlerit.ncassistant.data.auth.Credentials
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** [CredentialStore] with the real Android Keystore, including the update from version 0.2.0. */
@RunWith(AndroidJUnit4::class)
class CredentialMigrationTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val legacyFile = File(context.dataDir, "shared_prefs/assistant_credentials.xml")
    private val credentials = Credentials("https://cloud.example.com", "alice", "app-password-123")

    @Before
    @After
    fun signOut() = CredentialStore(context).clear()

    @Test
    fun credentialsSurviveARestart() {
        CredentialStore(context).save(credentials)
        assertEquals(credentials, CredentialStore(context).load())

        CredentialStore(context).clear()
        assertNull(CredentialStore(context).load())
    }

    @Test
    fun updatingFromVersion020KeepsTheUserSignedIn() {
        // Exactly what CredentialStore.save did up to version 0.2.0.
        EncryptedSharedPreferences
            .create(
                context,
                "assistant_credentials",
                MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            ).edit()
            .putString("server_url", credentials.serverUrl)
            .putString("username", credentials.username)
            .putString("app_password", credentials.appPassword)
            .putBoolean("is_sso", credentials.isSso)
            .commit()

        assertEquals(credentials, CredentialStore(context).load())
        assertFalse(legacyFile.exists())
        assertEquals(credentials, CredentialStore(context).load())
    }
}
