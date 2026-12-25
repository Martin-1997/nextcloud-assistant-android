package com.zeitlerit.ncassistant.data.auth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * A small file encrypted with AES-256-GCM. The key never leaves the Android
 * Keystore. Layout: format version (1 byte), IV (12 bytes), ciphertext with tag.
 */
internal class KeystoreFile(
    file: File,
    private val keyAlias: String,
) {
    private val atomicFile = AtomicFile(file)

    val exists: Boolean get() = atomicFile.baseFile.exists()

    /** @throws GeneralSecurityException if the content can't be decrypted (damaged file, key lost). */
    fun read(): ByteArray {
        val bytes = atomicFile.readFully()
        if (bytes.size <= HEADER_SIZE || bytes[0] != FORMAT_VERSION) throw GeneralSecurityException("Unknown file format")
        val key = keystore { existingKey() } ?: throw GeneralSecurityException("The key is gone")
        return keystore {
            cipher().run {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 1, IV_SIZE))
                doFinal(bytes, HEADER_SIZE, bytes.size - HEADER_SIZE)
            }
        }
    }

    /** Replaces the content; a crash halfway leaves the old one. */
    fun write(content: ByteArray) {
        val encrypted =
            try {
                encrypt(content)
            } catch (
                @Suppress("SwallowedException") e: GeneralSecurityException,
            ) {
                // The key exists but is unusable (happens on some devices): start over with a new one.
                keystore { keyStore().deleteEntry(keyAlias) }
                encrypt(content)
            }
        val stream = atomicFile.startWrite()
        try {
            stream.write(encrypted)
            atomicFile.finishWrite(stream)
        } catch (e: java.io.IOException) {
            atomicFile.failWrite(stream)
            throw e
        }
    }

    fun delete() = atomicFile.delete()

    private fun encrypt(content: ByteArray): ByteArray =
        keystore {
            cipher().run {
                // The Keystore picks the IV; it doesn't accept one from the caller.
                init(Cipher.ENCRYPT_MODE, existingKey() ?: generateKey())
                check(iv.size == IV_SIZE) { "Unexpected IV size ${iv.size}" }
                byteArrayOf(FORMAT_VERSION) + iv + doFinal(content)
            }
        }

    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")

    private fun keyStore() = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingKey(): SecretKey? = keyStore().getKey(keyAlias, null) as SecretKey?

    private fun generateKey(): SecretKey =
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(
                KeyGenParameterSpec
                    .Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(KEY_BITS)
                    .build(),
            )
            generateKey()
        }

    /** Some Keystore failures surface as (unchecked) [ProviderException]: report all of them the same way. */
    private inline fun <T> keystore(block: () -> T): T =
        try {
            block()
        } catch (e: ProviderException) {
            throw GeneralSecurityException(e)
        }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val FORMAT_VERSION: Byte = 1
        const val IV_SIZE = 12
        const val HEADER_SIZE = 1 + IV_SIZE
        const val TAG_BITS = 128
        const val KEY_BITS = 256
    }
}
