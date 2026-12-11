package com.zeitlerit.ncassistant.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zeitlerit.ncassistant.data.api.userMessage
import com.zeitlerit.ncassistant.data.repository.ChatRepository
import com.zeitlerit.ncassistant.domain.ChatMessage
import com.zeitlerit.ncassistant.domain.ChatRole
import com.zeitlerit.ncassistant.domain.ChatSession
import com.zeitlerit.ncassistant.domain.PendingAgencyActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ChatUiState(
    val sessions: List<ChatSession> = emptyList(),
    val sessionsLoading: Boolean = true,
    val activeSessionId: Long? = null,
    val messages: List<ChatMessage> = emptyList(),
    val messagesLoading: Boolean = false,
    val input: String = "",
    /** True while the assistant is producing an answer. */
    val generating: Boolean = false,
    val pendingActions: PendingAgencyActions = PendingAgencyActions(emptyList()),
    val error: String? = null,
) {
    val activeSession: ChatSession? get() = sessions.firstOrNull { it.id == activeSessionId }
}

@HiltViewModel
class ChatViewModel
    @Inject
    constructor(
        private val repository: ChatRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(ChatUiState())
        val state: StateFlow<ChatUiState> = _state.asStateFlow()

        private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val toasts: SharedFlow<String> = _toasts.asSharedFlow()

        private var generationJob: Job? = null

        init {
            loadSessions(selectFirst = true)
        }

        fun loadSessions(selectFirst: Boolean = false) {
            viewModelScope.launch {
                runCatching { repository.sessions() }
                    .onSuccess { sessions ->
                        _state.update { it.copy(sessions = sessions, sessionsLoading = false) }
                        if (selectFirst && _state.value.activeSessionId == null) sessions.firstOrNull()?.let { openSession(it.id) }
                    }.onFailure { e -> _state.update { it.copy(sessionsLoading = false, error = e.userMessage()) } }
            }
        }

        fun onInputChange(text: String) {
            _state.update { it.copy(input = text) }
        }

        fun newConversation() {
            generationJob?.cancel()
            _state.update {
                it.copy(
                    activeSessionId = null,
                    messages = emptyList(),
                    generating = false,
                    pendingActions = PendingAgencyActions(emptyList()),
                    error = null,
                )
            }
        }

        fun openSession(sessionId: Long) {
            generationJob?.cancel()
            _state.update {
                it.copy(
                    activeSessionId = sessionId,
                    messages = emptyList(),
                    messagesLoading = true,
                    generating = false,
                    pendingActions = PendingAgencyActions(emptyList()),
                    error = null,
                )
            }
            viewModelScope.launch {
                runCatching { repository.messages(sessionId) to repository.sessionState(sessionId) }
                    .onSuccess { (messages, sessionState) ->
                        if (_state.value.activeSessionId != sessionId) return@onSuccess
                        _state.update {
                            it.copy(
                                messages = messages,
                                messagesLoading = false,
                                pendingActions = sessionState.pendingActions,
                            )
                        }
                        // An answer was still being generated (e.g. app was closed meanwhile): resume waiting.
                        sessionState.messageTaskId?.let { awaitAnswer(sessionId, it) }
                    }.onFailure { e -> _state.update { it.copy(messagesLoading = false, error = e.userMessage()) } }
            }
        }

        fun send() {
            val text = _state.value.input.trim()
            if (text.isEmpty() || _state.value.generating) return
            _state.update { it.copy(input = "", generating = true, error = null) }
            viewModelScope.launch {
                runCatching {
                    val sessionId = _state.value.activeSessionId ?: createSession()
                    val first = _state.value.messages.none { it.role == ChatRole.Human }
                    val message = repository.sendMessage(sessionId, text, firstHumanMessage = first)
                    _state.update { it.copy(messages = it.messages + message) }
                    // Same as the web UI: the server uses the first message as title.
                    if (first) updateSessionTitle(sessionId, text)
                    sessionId to repository.generate(sessionId)
                }.onSuccess { (sessionId, taskId) -> awaitAnswer(sessionId, taskId) }
                    .onFailure { e -> _state.update { it.copy(generating = false, input = text, error = e.userMessage()) } }
            }
        }

        private suspend fun createSession(): Long {
            val session = repository.createSession()
            _state.update { it.copy(activeSessionId = session.id, sessions = listOf(session) + it.sessions) }
            return session.id
        }

        private fun awaitAnswer(
            sessionId: Long,
            taskId: Long,
        ) {
            generationJob?.cancel()
            _state.update { it.copy(generating = true) }
            generationJob =
                viewModelScope.launch {
                    runCatching { repository.awaitAnswer(sessionId, taskId) }
                        .onSuccess { answer ->
                            if (_state.value.activeSessionId != sessionId) return@onSuccess
                            _state.update {
                                it.copy(
                                    messages = it.messages.filterNot { m -> m.id == answer.message.id } + answer.message,
                                    generating = false,
                                    pendingActions = answer.pendingActions,
                                )
                            }
                        }.onFailure { e ->
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            _state.update { it.copy(generating = false, error = e.userMessage()) }
                        }
                }
        }

        /** Regenerate the last assistant answer. */
        fun regenerate(message: ChatMessage) {
            val sessionId = _state.value.activeSessionId ?: return
            _state.update { it.copy(messages = it.messages.filterNot { m -> m.id == message.id }, error = null) }
            viewModelScope.launch {
                runCatching { repository.regenerate(sessionId, message.id) }
                    .onSuccess { awaitAnswer(sessionId, it) }
                    .onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
            }
        }

        /** Retry generating an answer after a failure. */
        fun retry() {
            val sessionId = _state.value.activeSessionId ?: return
            _state.update { it.copy(error = null) }
            viewModelScope.launch {
                runCatching { repository.generate(sessionId) }
                    .onSuccess { awaitAnswer(sessionId, it) }
                    .onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
            }
        }

        /** Accept or reject the actions the agent wants to perform. */
        fun answerPendingActions(accept: Boolean) {
            val sessionId = _state.value.activeSessionId ?: return
            _state.update { it.copy(pendingActions = PendingAgencyActions(emptyList())) }
            viewModelScope.launch {
                runCatching { repository.generate(sessionId, agencyConfirm = accept) }
                    .onSuccess { awaitAnswer(sessionId, it) }
                    .onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
            }
        }

        fun deleteMessage(message: ChatMessage) {
            val sessionId = _state.value.activeSessionId ?: return
            viewModelScope.launch {
                runCatching { repository.deleteMessage(sessionId, message.id) }
                    .onSuccess { _state.update { it.copy(messages = it.messages.filterNot { m -> m.id == message.id }) } }
                    .onFailure { _toasts.tryEmit(it.userMessage()) }
            }
        }

        fun renameSession(
            session: ChatSession,
            title: String,
        ) {
            viewModelScope.launch {
                runCatching { repository.renameSession(session.id, title) }
                    .onSuccess { updateSessionTitle(session.id, title) }
                    .onFailure { _toasts.tryEmit(it.userMessage()) }
            }
        }

        /** Let the AI summarize the conversation into a title. */
        fun generateTitle(session: ChatSession) {
            viewModelScope.launch {
                runCatching { repository.generateTitle(session.id) }
                    .onSuccess { title -> updateSessionTitle(session.id, title) }
                    .onFailure { _toasts.tryEmit(it.userMessage()) }
            }
        }

        fun deleteSession(session: ChatSession) {
            viewModelScope.launch {
                runCatching { repository.deleteSession(session.id) }
                    .onSuccess {
                        _state.update { it.copy(sessions = it.sessions.filterNot { s -> s.id == session.id }) }
                        if (_state.value.activeSessionId == session.id) newConversation()
                    }.onFailure { _toasts.tryEmit(it.userMessage()) }
            }
        }

        private fun updateSessionTitle(
            sessionId: Long,
            title: String,
        ) {
            _state.update { s -> s.copy(sessions = s.sessions.map { if (it.id == sessionId) it.copy(title = title) else it }) }
        }

        fun dismissError() {
            _state.update { it.copy(error = null) }
        }
    }
