package com.zeitlerit.ncassistant.fakes

import android.app.Activity
import com.zeitlerit.ncassistant.data.auth.SsoEvent
import com.zeitlerit.ncassistant.data.auth.SsoLoginManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class FakeSsoLoginManager : SsoLoginManager {
    private val _events = MutableSharedFlow<SsoEvent>(replay = 1, extraBufferCapacity = 1)
    override val events: SharedFlow<SsoEvent> = _events.asSharedFlow()

    var filesAppInstalled = false

    var consumeEventCallCount = 0
        private set

    fun emit(event: SsoEvent) {
        _events.tryEmit(event)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun consumeEvent() {
        consumeEventCallCount++
        _events.resetReplayCache()
    }

    override suspend fun isFilesAppInstalled(): Boolean = filesAppInstalled

    override fun pickAccount(activity: Activity) = Unit
}
