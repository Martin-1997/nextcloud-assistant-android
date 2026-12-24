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

    override fun save(credentials: Credentials) {
        synchronized(lock) {
            delegate.save(credentials)
            cached = credentials
            loaded = true
        }
    }

    override fun clear() {
        synchronized(lock) {
            delegate.clear()
            cached = null
            loaded = true
        }
    }
}
