package com.zeitlerit.ncassistant.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zeitlerit.ncassistant.data.api.userMessage
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.ChatRepository
import com.zeitlerit.ncassistant.domain.ChatMessage
import com.zeitlerit.ncassistant.domain.ChatRole
import com.zeitlerit.ncassistant.domain.ChatSession
import com.zeitlerit.ncassistant.domain.Feature
import com.zeitlerit.ncassistant.domain.PendingAgencyActions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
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
    /** True while a message is being sent or the assistant is producing an answer. */
    val generating: Boolean = false,
    val pendingActions: PendingAgencyActions = PendingAgencyActions(emptyList()),
    val error: String? = null,
    /** The agency answer to repeat on retry, if the last failed call was one. */
    val lastAgencyConfirm: Boolean? = null,
    /** Set once the user explicitly started a new conversation, so no session is auto-opened. */
    val userStartedNew: Boolean = false,
    /** The Context Agent is installed: offer example requests it can carry out. */
    val agencyAvailable: Boolean = false,
    /** Server-dependent features available for this server / Assistant pair. */
    val features: Set<Feature> = emptySet(),
    /** Task generating the current answer (for cancelling). */
    val generationTaskId: Long? = null,
    /** Partial answer while it is generated (Assistant 4.0+ streaming). */
    val partialAnswer: String? = null,
    /** Position in the processing queue while the answer waits to start (NC 35+). */
    val queuePosition: Int? = null,
    /** Conversations selected for bulk deletion (Assistant 4.1+). */
    val selectedSessionIds: Set<Long> = emptySet(),
) {
    fun has(feature: Feature) = feature in features

    val activeSession: ChatSession? get() = sessions.firstOrNull { it.id == activeSessionId }

    /** Nothing is open and the user hasn't started anything, so a session may be auto-opened. */
    val isIdleWithoutConversation: Boolean get() = activeSessionId == null && !userStartedNew && !generating

    val canSend: Boolean get() = input.isNotBlank() && !generating && !messagesLoading
}

/**
 * All work belonging to the visible conversation (loading, sending, waiting for
 * an answer) runs in [conversationJob], which is cancelled whenever the user
 * switches conversations. Results are additionally only applied while their
 * session is still the active one.
 */
@HiltViewModel
class ChatViewModel
    @Inject
    constructor(
        private val repository: ChatRepository,
        private val capabilities: CapabilitiesRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(ChatUiState())
        val state: StateFlow<ChatUiState> = _state.asStateFlow()

        private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val toasts: SharedFlow<String> = _toasts.asSharedFlow()

        private var conversationJob: Job? = null

        init {
            viewModelScope.launch {
                capabilities.serverInfo.collect { info -> _state.update { it.copy(features = info?.enabledFeatures.orEmpty()) } }
            }
            loadSessions(selectFirst = true)
            viewModelScope.launch {
                runCatching { repository.agencyAvailable() }.onSuccess { available ->
                    _state.update { it.copy(agencyAvailable = available) }
                }
            }
        }

        fun loadSessions(selectFirst: Boolean = false) {
            viewModelScope.launch {
                runCatching { repository.sessions() }
                    .onSuccess { sessions ->
                        _state.update { it.copy(sessions = sessions, sessionsLoading = false) }
                        if (selectFirst && _state.value.isIdleWithoutConversation) {
                            sessions.firstOrNull()?.let { openSession(it.id) }
                        }
                    }.onFailure { e -> _state.update { it.copy(sessionsLoading = false, error = e.userMessage()) } }
            }
        }

        fun onInputChange(text: String) {
            _state.update { it.copy(input = text) }
        }

        private fun switchConversation(
            sessionId: Long?,
            loading: Boolean,
        ) {
            conversationJob?.cancel()
            _state.update {
                it.copy(
                    activeSessionId = sessionId,
                    messages = emptyList(),
                    messagesLoading = loading,
                    generating = false,
                    pendingActions = PendingAgencyActions(emptyList()),
                    error = null,
                    lastAgencyConfirm = null,
                    input = "",
                    generationTaskId = null,
                    partialAnswer = null,
                    queuePosition = null,
                )
            }
        }

        fun newConversation() {
            switchConversation(null, loading = false)
            _state.update { it.copy(userStartedNew = true) }
        }

        fun openSession(sessionId: Long) {
            switchConversation(sessionId, loading = true)
            conversationJob =
                viewModelScope.launch {
                    try {
                        val messages = repository.messages(sessionId)
                        val sessionState = repository.sessionState(sessionId)
                        if (!isActive(sessionId)) return@launch
                        _state.update {
                            it.copy(
                                messages = messages,
                                messagesLoading = false,
                                pendingActions = sessionState.pendingActions,
                            )
                        }
                        // An answer was still being generated (e.g. app closed meanwhile): resume waiting.
                        sessionState.messageTaskId?.let { awaitAnswer(sessionId, it) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Exception,
                    ) {
                        if (isActive(sessionId)) _state.update { it.copy(messagesLoading = false, error = e.userMessage()) }
                    }
                }
        }

        private fun isActive(sessionId: Long) = _state.value.activeSessionId == sessionId

        fun send() {
            val s = _state.value
            val text = s.input.trim()
            if (text.isEmpty() || s.generating || s.messagesLoading) return
            val startedIn = s.activeSessionId
            _state.update { it.copy(input = "", generating = true, error = null, lastAgencyConfirm = null) }
            runInConversation(onError = { e ->
                // Only restore the draft if the user is still in the same conversation.
                _state.update {
                    if (it.activeSessionId == startedIn ||
                        startedIn == null
                    ) {
                        it.copy(input = text, error = e.userMessage())
                    } else {
                        it
                    }
                }
            }) {
                val sessionId = startedIn ?: createSession()
                val first = _state.value.messages.none { it.role == ChatRole.Human }
                val message = repository.sendMessage(sessionId, text, firstHumanMessage = first)
                if (!isActive(sessionId)) return@runInConversation
                _state.update { it.copy(messages = it.messages + message) }
                // Same as the web UI: the server uses the first message as title.
                if (first) updateSessionTitle(sessionId, text)
                awaitAnswer(sessionId, repository.generate(sessionId))
            }
        }

        /**
         * Runs [block] as the conversation's job. [onError] handles failures; the
         * generating flag is always cleared at the end if the job wasn't cancelled.
         */
        private fun runInConversation(
            onError: (Exception) -> Unit,
            block: suspend () -> Unit,
        ) {
            conversationJob?.cancel()
            conversationJob =
                viewModelScope.launch {
                    try {
                        block()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Exception,
                    ) {
                        onError(e)
                    }
                    _state.update { it.copy(generating = false, generationTaskId = null, partialAnswer = null, queuePosition = null) }
                }
        }

        private suspend fun createSession(): Long {
            val session = repository.createSession()
            _state.update { it.copy(activeSessionId = session.id, sessions = listOf(session) + it.sessions, userStartedNew = false) }
            return session.id
        }

        /** Waits for an answer and applies it if [sessionId] is still shown. */
        private suspend fun awaitAnswer(
            sessionId: Long,
            taskId: Long,
        ) {
            _state.update { it.copy(generating = true, generationTaskId = taskId, partialAnswer = null, queuePosition = null) }
            val s = _state.value
            val answer =
                repository.awaitAnswer(
                    sessionId,
                    taskId,
                    withQueuePosition = s.has(Feature.TaskQueuePosition),
                ) { progress ->
                    if (isActive(sessionId)) {
                        _state.update {
                            it.copy(
                                partialAnswer = progress.partialText.takeIf { _ -> it.has(Feature.ChatStreaming) },
                                queuePosition = progress.queuePosition,
                            )
                        }
                    }
                }
            if (!isActive(sessionId)) return
            _state.update {
                it.copy(
                    messages = it.messages.filterNot { m -> m.id == answer.message.id } + answer.message,
                    generating = false,
                    pendingActions = answer.pendingActions,
                    lastAgencyConfirm = null,
                    generationTaskId = null,
                    partialAnswer = null,
                    queuePosition = null,
                )
            }
            if (_state.value.has(Feature.ChatAutoTitles)) refreshAutoTitle(sessionId)
        }

        /** Assistant 4.2+ titles new conversations itself: pick the title up once it is generated. */
        private suspend fun refreshAutoTitle(sessionId: Long) {
            runCatching {
                val state = repository.sessionState(sessionId)
                val title = state.titleTaskId?.let { repository.awaitTitle(sessionId, it) } ?: state.title
                if (title != null) updateSessionTitle(sessionId, title)
            }
        }

        /** Stop generating the current answer (Assistant 4.1+). */
        fun cancelGeneration() {
            val s = _state.value
            val taskId = s.generationTaskId ?: return
            if (!s.has(Feature.ChatCancelGeneration)) return
            conversationJob?.cancel()
            _state.update { it.copy(generating = false, generationTaskId = null, partialAnswer = null, queuePosition = null) }
            viewModelScope.launch {
                runCatching { repository.cancelGeneration(taskId) }.onFailure { _toasts.tryEmit(it.userMessage()) }
            }
        }

        // ---- Bulk deletion (Assistant 4.1+) ----------------------------------

        fun toggleSessionSelection(session: ChatSession) {
            if (!_state.value.has(Feature.ChatBulkDelete)) return
            _state.update {
                val ids = it.selectedSessionIds
                it.copy(selectedSessionIds = if (session.id in ids) ids - session.id else ids + session.id)
            }
        }

        fun clearSessionSelection() {
            _state.update { it.copy(selectedSessionIds = emptySet()) }
        }

        fun deleteSelectedSessions() {
            val ids = _state.value.selectedSessionIds.toList()
            if (ids.isEmpty()) return
            viewModelScope.launch {
                runCatching { repository.deleteSessions(ids) }
                    .onSuccess {
                        val activeDeleted = _state.value.activeSessionId in ids
                        _state.update { s -> s.copy(sessions = s.sessions.filterNot { it.id in ids }, selectedSessionIds = emptySet()) }
                        if (activeDeleted) newConversation()
                    }.onFailure { _toasts.tryEmit(it.userMessage()) }
            }
        }

        /** Regenerate the last assistant answer. It is only removed once the server accepted the request. */
        fun regenerate(message: ChatMessage) {
            val sessionId = _state.value.activeSessionId ?: return
            _state.update { it.copy(generating = true, error = null) }
            runInConversation(onError = { e -> if (isActive(sessionId)) _state.update { it.copy(error = e.userMessage()) } }) {
                val taskId = repository.regenerate(sessionId, message.id)
                if (!isActive(sessionId)) return@runInConversation
                _state.update { it.copy(messages = it.messages.filterNot { m -> m.id == message.id }) }
                awaitAnswer(sessionId, taskId)
            }
        }

        /** Retry after a failure, repeating an agency answer if that is what failed. */
        fun retry() {
            val sessionId = _state.value.activeSessionId ?: return
            val confirm = _state.value.lastAgencyConfirm
            _state.update { it.copy(error = null, generating = true) }
            runInConversation(onError = { e -> if (isActive(sessionId)) _state.update { it.copy(error = e.userMessage()) } }) {
                awaitAnswer(sessionId, repository.generate(sessionId, agencyConfirm = confirm))
            }
        }

        /** Accept or reject the agent's actions; the card stays visible until the server accepted the answer. */
        fun answerPendingActions(accept: Boolean) {
            val sessionId = _state.value.activeSessionId ?: return
            _state.update { it.copy(generating = true, error = null, lastAgencyConfirm = accept) }
            runInConversation(onError = { e -> if (isActive(sessionId)) _state.update { it.copy(error = e.userMessage()) } }) {
                val taskId = repository.generate(sessionId, agencyConfirm = accept)
                if (!isActive(sessionId)) return@runInConversation
                _state.update { it.copy(pendingActions = PendingAgencyActions(emptyList())) }
                awaitAnswer(sessionId, taskId)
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

        /** Memories: toggle whether the assistant takes this conversation into account in all new ones. */
        fun setRemembered(
            session: ChatSession,
            remembered: Boolean,
        ) {
            if (!_state.value.has(Feature.ChatMemories)) return
            updateSession(session.id) { it.copy(isRemembered = remembered) }
            viewModelScope.launch {
                runCatching { repository.setRemembered(session.id, remembered) }
                    .onFailure { e ->
                        updateSession(session.id) { it.copy(isRemembered = !remembered) }
                        _toasts.tryEmit(e.userMessage())
                    }
            }
        }

        fun deleteSession(session: ChatSession) {
            viewModelScope.launch {
                runCatching { repository.deleteSession(session.id) }
                    .onSuccess {
                        _state.update { it.copy(sessions = it.sessions.filterNot { s -> s.id == session.id }) }
                        if (isActive(session.id)) newConversation()
                    }.onFailure { _toasts.tryEmit(it.userMessage()) }
            }
        }

        private fun updateSessionTitle(
            sessionId: Long,
            title: String,
        ) = updateSession(sessionId) { it.copy(title = title) }

        private fun updateSession(
            sessionId: Long,
            change: (ChatSession) -> ChatSession,
        ) {
            _state.update { s -> s.copy(sessions = s.sessions.map { if (it.id == sessionId) change(it) else it }) }
        }

        fun dismissError() {
            _state.update { it.copy(error = null) }
        }
    }
