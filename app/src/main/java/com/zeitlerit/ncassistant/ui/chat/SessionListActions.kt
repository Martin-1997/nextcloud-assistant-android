package com.zeitlerit.ncassistant.ui.chat

import com.zeitlerit.ncassistant.data.api.userMessage
import com.zeitlerit.ncassistant.data.repository.ChatRepository
import com.zeitlerit.ncassistant.domain.ChatSession
import com.zeitlerit.ncassistant.domain.Feature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Managing the list of conversations (rename, memories, delete), independent of
 * what happens in the open one. Works on [ChatViewModel]'s state and scope.
 */
internal class SessionListActions(
    private val repository: ChatRepository,
    private val state: MutableStateFlow<ChatUiState>,
    private val scope: CoroutineScope,
    private val showError: (String) -> Unit,
    /** The open conversation was deleted. */
    private val onActiveDeleted: () -> Unit,
) {
    fun rename(
        session: ChatSession,
        title: String,
    ) = launchAction {
        repository.renameSession(session.id, title)
        updateTitle(session.id, title)
    }

    fun generateTitle(session: ChatSession) = launchAction { updateTitle(session.id, repository.generateTitle(session.id)) }

    fun setRemembered(
        session: ChatSession,
        remembered: Boolean,
    ) {
        if (!state.value.has(Feature.ChatMemories)) return
        update(session.id) { it.copy(isRemembered = remembered) }
        launchAction(onFailure = { update(session.id) { it.copy(isRemembered = !remembered) } }) {
            repository.setRemembered(session.id, remembered)
        }
    }

    fun delete(session: ChatSession) =
        launchAction {
            repository.deleteSession(session.id)
            removeFromList(setOf(session.id))
        }

    // ---- Bulk deletion (Assistant 4.1+) ----------------------------------

    fun toggleSelection(session: ChatSession) {
        if (!state.value.has(Feature.ChatBulkDelete)) return
        state.update {
            val ids = it.selectedSessionIds
            it.copy(selectedSessionIds = if (session.id in ids) ids - session.id else ids + session.id)
        }
    }

    fun clearSelection() {
        state.update { it.copy(selectedSessionIds = emptySet()) }
    }

    fun deleteSelected() {
        val ids = state.value.selectedSessionIds
        if (ids.isEmpty()) return
        launchAction {
            repository.deleteSessions(ids.toList())
            removeFromList(ids)
            clearSelection()
        }
    }

    fun updateTitle(
        sessionId: Long,
        title: String,
    ) = update(sessionId) { it.copy(title = title) }

    private fun removeFromList(ids: Set<Long>) {
        state.update { s -> s.copy(sessions = s.sessions.filterNot { it.id in ids }) }
        if (state.value.activeSessionId in ids) onActiveDeleted()
    }

    private fun update(
        sessionId: Long,
        change: (ChatSession) -> ChatSession,
    ) {
        state.update { s -> s.copy(sessions = s.sessions.map { if (it.id == sessionId) change(it) else it }) }
    }

    private fun launchAction(
        onFailure: () -> Unit = {},
        action: suspend () -> Unit,
    ) {
        scope.launch {
            runCatching { action() }.onFailure {
                onFailure()
                showError(it.userMessage())
            }
        }
    }
}
