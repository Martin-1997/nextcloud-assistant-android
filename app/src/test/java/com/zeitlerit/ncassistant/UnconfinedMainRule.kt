package com.zeitlerit.ncassistant

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/**
 * For ViewModel tests that talk to a [TestServer] over real sockets: virtual
 * time test dispatchers cannot wait for real I/O, so Main runs unconfined and
 * tests wait for the expected state with [waitUntil].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UnconfinedMainRule : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

suspend fun waitUntil(
    timeoutMillis: Long = 5_000,
    condition: () -> Boolean,
) {
    withTimeout(timeoutMillis) {
        while (!condition()) delay(10)
    }
}
