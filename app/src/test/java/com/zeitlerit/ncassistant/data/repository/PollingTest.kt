package com.zeitlerit.ncassistant.data.repository

import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.TestServer.Companion.ocs
import com.zeitlerit.ncassistant.domain.TaskStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PollingTest {
    private val server = TestServer()

    @After
    fun tearDown() = server.close()

    @Test
    fun `the delay grows while nothing changes, up to the maximum`() {
        val pollDelay = PollDelay(initialMillis = 2_000)
        val delays = List(10) { pollDelay.next("same") }
        assertEquals(listOf(2_000L, 3_000L, 4_500L, 6_750L, 10_125L, 15_187L, 22_780L, 30_000L, 30_000L, 30_000L), delays)
    }

    @Test
    fun `a changed state resets the delay`() {
        val pollDelay = PollDelay(initialMillis = 2_000)
        repeat(5) { pollDelay.next("queued") }
        assertEquals(2_000L, pollDelay.next("running"))
        assertEquals(3_000L, pollDelay.next("running"))
        assertEquals(2_000L, pollDelay.next(null))
    }

    @Test
    fun `app visibility follows the process lifecycle`() =
        runTest {
            val visibility = AppVisibility()
            // Visible at start: polling is not held back before the first onStart.
            visibility.awaitForeground()

            visibility.onStop(FakeLifecycleOwner)
            val waiting = async { visibility.awaitForeground() }
            yield()
            assertFalse(waiting.isCompleted)

            visibility.onStart(FakeLifecycleOwner)
            waiting.await()
            assertTrue(waiting.isCompleted)
        }

    @Test
    fun `task polling pauses in the background and resumes in the foreground`() =
        runBlocking(Dispatchers.IO) {
            val route = "GET /ocs/v2.php/taskprocessing/task/7"
            server.enqueue(route, ocs("""{"task":${task("STATUS_RUNNING")}}"""))
            server.enqueue(route, ocs("""{"task":${task("STATUS_SUCCESSFUL")}}"""))
            val backToForeground = CompletableDeferred<Unit>()
            val repository = TaskRepository(server.api) { backToForeground.await() }

            val states = async { repository.observe(7, intervalMillis = 1).toList() }
            // Wait for the first poll (slow CI machines), then make sure no second one follows.
            withTimeout(5_000) { while (server.requestsTo(route).isEmpty()) delay(10) }
            delay(300)
            assertEquals("no poll while in the background", 1, server.requestsTo(route).size)

            backToForeground.complete(Unit)
            val result = withTimeout(5_000) { states.await() }
            assertEquals(listOf(TaskStatus.Running, TaskStatus.Successful), result.map { it.status })
        }

    private fun task(status: String) =
        """{"id":7,"type":"core:text2text","status":"$status","userId":"u","appId":"assistant","input":{"input":"hi"},"output":null,"customId":""}"""

    private object FakeLifecycleOwner : androidx.lifecycle.LifecycleOwner {
        override val lifecycle get() = throw UnsupportedOperationException()
    }
}
