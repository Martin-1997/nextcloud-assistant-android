package com.zeitlerit.ncassistant.fakes

import android.security.keystore.KeyGenParameterSpec
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.KeyGenerator
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey

/**
 * Stands in for the "AndroidKeyStore" provider, which Robolectric lacks, with
 * AES keys in memory. Real devices are covered by the instrumented
 * CredentialMigrationTest.
 */
object FakeAndroidKeyStore {
    private const val NAME = "AndroidKeyStore"

    val keys: MutableMap<String, SecretKey> = Collections.synchronizedMap(mutableMapOf())

    fun install() {
        keys.clear()
        Security.removeProvider(NAME)
        Security.addProvider(
            object : Provider(NAME, 1.0, "in-memory keys for tests") {
                init {
                    put("KeyStore.$NAME", Store::class.java.name)
                    put("KeyGenerator.AES", AesGenerator::class.java.name)
                }
            },
        )
    }

    fun uninstall() = Security.removeProvider(NAME)

    class AesGenerator : KeyGeneratorSpi() {
        private lateinit var spec: KeyGenParameterSpec

        override fun engineInit(random: SecureRandom?) = error("needs a KeyGenParameterSpec")

        override fun engineInit(
            params: AlgorithmParameterSpec?,
            random: SecureRandom?,
        ) {
            spec = params as KeyGenParameterSpec
        }

        override fun engineInit(
            keysize: Int,
            random: SecureRandom?,
        ) = error("needs a KeyGenParameterSpec")

        override fun engineGenerateKey(): SecretKey {
            val software = Security.getProviders("KeyGenerator.AES").first { it.name != NAME }
            val key = KeyGenerator.getInstance("AES", software).apply { init(spec.keySize) }.generateKey()
            return key.also { keys[spec.keystoreAlias] = it }
        }
    }

    class Store : KeyStoreSpi() {
        override fun engineGetKey(
            alias: String,
            password: CharArray?,
        ): Key? = keys[alias]

        override fun engineContainsAlias(alias: String) = alias in keys

        override fun engineIsKeyEntry(alias: String) = alias in keys

        override fun engineDeleteEntry(alias: String) {
            keys.remove(alias)
        }

        override fun engineAliases(): Enumeration<String> = Collections.enumeration(keys.keys.toList())

        override fun engineSize() = keys.size

        override fun engineLoad(
            stream: InputStream?,
            password: CharArray?,
        ) = Unit

        override fun engineStore(
            stream: OutputStream?,
            password: CharArray?,
        ) = Unit

        override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null

        override fun engineGetCertificate(alias: String): Certificate? = null

        override fun engineGetCreationDate(alias: String): Date? = null

        override fun engineIsCertificateEntry(alias: String) = false

        override fun engineGetCertificateAlias(cert: Certificate?): String? = null

        override fun engineSetKeyEntry(
            alias: String,
            key: Key?,
            password: CharArray?,
            chain: Array<out Certificate>?,
        ) = error("not supported")

        override fun engineSetKeyEntry(
            alias: String,
            key: ByteArray?,
            chain: Array<out Certificate>?,
        ) = error("not supported")

        override fun engineSetCertificateEntry(
            alias: String,
            cert: Certificate?,
        ) = error("not supported")
    }
}
