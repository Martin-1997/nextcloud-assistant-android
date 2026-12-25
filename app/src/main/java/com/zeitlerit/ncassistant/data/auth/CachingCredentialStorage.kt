package com.zeitlerit.ncassistant.data.auth

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the stored credentials in memory, so they are decrypted once per process
 * instead of on every HTTP request ([com.zeitlerit.ncassistant.data.network.AuthInterceptor]
 * reads them for each call). Writes go to [delegate] first; the in-memory copy
 * only changes once they succeeded.
 */
@Singleton
class CachingCredentialStorage(
    private val delegate: CredentialStorage,
) : CredentialStorage {
    @Inject
    constructor(store: CredentialStore) : this(delegate = store)

    private val lock = Any()

    @Volatile
    private var loaded = false

    @Volatile
    private var cached: Credentials? = null

    /** Null until needed. */
    @Volatile
    private var cachedAccounts: List<Credentials>? = null

    override fun load(): Credentials? {
        if (loaded) return cached
        synchronized(lock) {
            if (!loaded) {
                cached = delegate.load()
                loaded = true
            }
            return cached
        }
    }

    override fun accounts(): List<Credentials> {
        cachedAccounts?.let { return it }
        return synchronized(lock) { cachedAccounts ?: delegate.accounts().also { cachedAccounts = it } }
    }

    override fun save(credentials: Credentials) = write { delegate.save(credentials) }

    override fun select(accountId: String) = write { delegate.select(accountId) }

    override fun clear() = write { delegate.clear() }

    private fun write(change: () -> Unit) {
        synchronized(lock) {
            change()
            cached = delegate.load()
            loaded = true
            cachedAccounts = null
        }
    }
}
