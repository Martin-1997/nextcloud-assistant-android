package com.zeitlerit.ncassistant.data.auth

import com.zeitlerit.ncassistant.fakes.FakeCredentialStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class CachingCredentialStorageTest {
    private val credentials = Credentials("https://cloud.example.com", "alice", "app-password")

    /** Counts how often the (encrypted) store is actually read. */
    private class CountingStore(
        private val fake: FakeCredentialStore = FakeCredentialStore(),
    ) : CredentialStorage by fake {
        val loads = AtomicInteger()
        var failWrites = false

        override fun load(): Credentials? {
            loads.incrementAndGet()
            return fake.load()
        }

        override fun save(credentials: Credentials) {
            if (failWrites) error("disk full")
            fake.save(credentials)
        }

        override fun clear() {
            if (failWrites) error("disk full")
            fake.clear()
        }
    }

    @Test
    fun `the store is read once, however often the credentials are needed`() {
        val store = CountingStore().apply { save(credentials) }
        val storage = CachingCredentialStorage(store)

        repeat(100) { assertEquals(credentials, storage.load()) }

        assertEquals(1, store.loads.get())
    }

    @Test
    fun `being signed out is cached too`() {
        val store = CountingStore()
        val storage = CachingCredentialStorage(store)

        repeat(10) { assertNull(storage.load()) }

        assertEquals(1, store.loads.get())
    }

    @Test
    fun `save and clear write through and update the cache`() {
        val store = CountingStore()
        val storage = CachingCredentialStorage(store)

        storage.save(credentials)
        assertEquals(credentials, storage.load())
        assertEquals(credentials, store.load())

        storage.clear()
        assertNull(storage.load())
        assertNull(store.load())
    }

    @Test
    fun `a failed write leaves the cached credentials unchanged`() {
        val store = CountingStore().apply { save(credentials) }
        val storage = CachingCredentialStorage(store)
        storage.load()
        store.failWrites = true

        try {
            storage.clear()
            fail("expected the write error")
        } catch (e: IllegalStateException) {
            assertEquals("disk full", e.message)
        }

        assertEquals(credentials, storage.load())
    }

    @Test
    fun `concurrent first reads hit the store once`() {
        val store = CountingStore().apply { save(credentials) }
        val storage = CachingCredentialStorage(store)
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val results = List(8) { pool.submit<Credentials?> { start.await().let { storage.load() } } }
            start.countDown()
            results.forEach { assertEquals(credentials, it.get(5, TimeUnit.SECONDS)) }
        } finally {
            pool.shutdownNow()
        }
        assertEquals(1, store.loads.get())
    }

    @Test
    fun `accounts follow every change`() {
        val bob = Credentials("https://other.example.com", "bob", "pw")
        val storage = CachingCredentialStorage(FakeCredentialStore())
        assertEquals(emptyList<Credentials>(), storage.accounts())

        storage.save(credentials)
        storage.save(bob)
        assertEquals(listOf(credentials, bob), storage.accounts())
        assertEquals(bob, storage.load())

        storage.select(credentials.accountId)
        assertEquals(credentials, storage.load())

        storage.clear()
        assertEquals(bob, storage.load())
        assertEquals(listOf(bob), storage.accounts())
    }
}
