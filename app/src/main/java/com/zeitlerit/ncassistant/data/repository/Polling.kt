package com.zeitlerit.ncassistant.data.repository

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/** Lets polling wait while the app is not visible (interface so tests can control it). */
fun interface AppForeground {
    /** Returns once the app is visible; immediately if it already is. */
    suspend fun awaitForeground()

    companion object {
        /** Never waits: for tests and code paths without a UI. */
        val Always = AppForeground { }
    }
}

/**
 * Tracks whether any of the app's activities is visible, through the process
 * lifecycle (registered in [com.zeitlerit.ncassistant.AssistantApplication]).
 * That lifecycle ignores the short stop/start of a configuration change.
 */
@Singleton
class AppVisibility
    @Inject
    constructor() :
    AppForeground,
        DefaultLifecycleObserver {
        private val visible = MutableStateFlow(true)

        override fun onStart(owner: LifecycleOwner) {
            visible.value = true
        }

        override fun onStop(owner: LifecycleOwner) {
            visible.value = false
        }

        override suspend fun awaitForeground() {
            visible.first { it }
        }
    }

/**
 * Spacing between polls of a long-running server task: [initialMillis] while
 * the observed state keeps changing (streamed text, queue position, progress),
 * growing by [GROWTH] per unchanged poll up to [maxMillis].
 */
class PollDelay(
    private val initialMillis: Long,
    private val maxMillis: Long = initialMillis * MAX_FACTOR,
) {
    private var current = initialMillis
    private var lastState: Any? = NoState

    /** The delay before the next poll, given the state the last poll returned. */
    fun next(state: Any?): Long {
        if (state != lastState) {
            lastState = state
            current = initialMillis
        }
        val delay = current
        current = min(maxMillis, (current * GROWTH).toLong())
        return delay
    }

    private object NoState

    companion object {
        const val GROWTH = 1.5

        /** With the default 2 s start, polls are at most 30 s apart. */
        const val MAX_FACTOR = 15
    }
}

/** Waits before the next poll: the backoff delay, then until the app is visible again. */
suspend fun AppForeground.awaitNextPoll(
    pollDelay: PollDelay,
    state: Any?,
) {
    delay(pollDelay.next(state))
    awaitForeground()
}
