package com.zeitlerit.ncassistant.data.auth

import android.content.Context
import com.google.crypto.tink.Aead
import com.google.crypto.tink.DeterministicAead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.daead.DeterministicAeadConfig
import com.google.crypto.tink.integration.android.AndroidKeystoreKmsClient
import com.google.crypto.tink.subtle.Base64
import com.google.crypto.tink.subtle.Hex
import java.io.File
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyStore

/**
 * Reads the credentials stored by versions up to 0.2.0, which used the deprecated
 * `EncryptedSharedPreferences` (androidx.security:security-crypto). That is a
 * normal preferences file in which:
 *
 * - two extra entries hold Tink keysets, encrypted with a master key in the Android Keystore,
 * - preference names are encrypted deterministically, bound to the file name,
 * - values are encrypted, bound to their encrypted name, and start with a type id.
 *
 * Can be removed, together with Tink, once updates from 0.2.0 no longer matter.
 */
internal class LegacyCredentialReader(
    private val context: Context,
) {
    val exists: Boolean get() = File(context.dataDir, "shared_prefs/$PREFS_FILE.xml").exists()

    /** Null if nobody was signed in. @throws GeneralSecurityException if the entries can't be decrypted. */
    fun read(): Credentials? {
        val prefs = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        val keyKeyset = prefs.getString(KEY_KEYSET, null) ?: return null
        val valueKeyset = prefs.getString(VALUE_KEYSET, null) ?: return null

        AeadConfig.register()
        DeterministicAeadConfig.register()
        val masterKey = AndroidKeystoreKmsClient().getAead("android-keystore://$MASTER_KEY_ALIAS")
        val names = keyset(keyKeyset, masterKey).getPrimitive(RegistryConfiguration.get(), DeterministicAead::class.java)
        val values = keyset(valueKeyset, masterKey).getPrimitive(RegistryConfiguration.get(), Aead::class.java)

        fun value(name: String): ByteBuffer? {
            val encryptedName = Base64.encode(names.encryptDeterministically(name.toByteArray(), PREFS_FILE.toByteArray()))
            return prefs.getString(encryptedName, null)?.let { encrypted ->
                ByteBuffer.wrap(values.decrypt(Base64.decode(encrypted, Base64.DEFAULT), encryptedName.toByteArray()))
            }
        }

        val serverUrl = value("server_url")?.string()
        val username = value("username")?.string()
        val appPassword = value("app_password")?.string()
        if (serverUrl == null || username == null || appPassword == null) return null
        return Credentials(serverUrl, username, appPassword, isSso = value("is_sso")?.boolean() ?: false)
    }

    fun delete() {
        context.deleteSharedPreferences(PREFS_FILE)
        // Nothing else used this key.
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").run {
                load(null)
                deleteEntry(MASTER_KEY_ALIAS)
            }
        }
    }

    private fun keyset(
        hex: String,
        masterKey: Aead,
    ): KeysetHandle = TinkProtoKeysetFormat.parseEncryptedKeyset(Hex.decode(hex), masterKey, ByteArray(0))

    private fun ByteBuffer.string(): String {
        requireType(TYPE_STRING)
        val bytes = ByteArray(getInt())
        get(bytes)
        return bytes.decodeToString()
    }

    private fun ByteBuffer.boolean(): Boolean {
        requireType(TYPE_BOOLEAN)
        return get() != 0.toByte()
    }

    private fun ByteBuffer.requireType(expected: Int) {
        val type = getInt()
        if (type != expected) throw GeneralSecurityException("Unexpected value type $type")
    }

    private companion object {
        const val PREFS_FILE = "assistant_credentials"
        const val MASTER_KEY_ALIAS = "_androidx_security_master_key_"
        const val KEY_KEYSET = "__androidx_security_crypto_encrypted_prefs_key_keyset__"
        const val VALUE_KEYSET = "__androidx_security_crypto_encrypted_prefs_value_keyset__"
        const val TYPE_STRING = 0
        const val TYPE_BOOLEAN = 5
    }
}
