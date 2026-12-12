package com.zeitlerit.ncassistant.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zeitlerit.ncassistant.data.api.AssistantApi
import com.zeitlerit.ncassistant.data.api.userMessage
import com.zeitlerit.ncassistant.data.auth.AuthRepository
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import com.zeitlerit.ncassistant.domain.ServerInfo
import com.zeitlerit.ncassistant.domain.TaskType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MainUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val taskTypes: List<TaskType> = emptyList(),
    val selectedTypeId: String? = null,
    val userDisplayName: String? = null,
    val serverUrl: String? = null,
    /** Text shared into the app from another app, to prefill the next form. */
    val sharedText: String? = null,
) {
    val selectedType: TaskType? get() = taskTypes.firstOrNull { it.id == selectedTypeId }

    /**
     * Task types grouped like the web UI's list (assistant 3.3+ categories), in
     * order of each group's highest-priority type. Null name = no category info.
     */
    val groupedTaskTypes: List<Pair<String?, List<TaskType>>>
        get() = taskTypes.groupBy { it.categoryName }.toList()
}

@HiltViewModel
class MainViewModel
    @Inject
    constructor(
        private val taskRepository: TaskRepository,
        private val authRepository: AuthRepository,
        private val capabilitiesRepository: CapabilitiesRepository,
        private val api: AssistantApi,
    ) : ViewModel() {
        private val _state = MutableStateFlow(MainUiState(serverUrl = authRepository.currentCredentials()?.serverUrl))
        val state: StateFlow<MainUiState> = _state.asStateFlow()

        /** Server major and Assistant version of the connected server (null until known). */
        val serverInfo: StateFlow<ServerInfo?> = capabilitiesRepository.serverInfo

        init {
            refresh()
        }

        fun refresh() {
            _state.update { it.copy(loading = true, error = null) }
            viewModelScope.launch {
                runCatching { taskRepository.taskTypes() }
                    .onSuccess { types ->
                        _state.update { s ->
                            s.copy(
                                loading = false,
                                taskTypes = types,
                                // Keep the selection if it still exists, otherwise start with
                                // chat (like the web UI) or the first type.
                                selectedTypeId =
                                    s.selectedTypeId?.takeIf { id -> types.any { it.id == id } }
                                        ?: types.firstOrNull { it.isChat }?.id
                                        ?: types.firstOrNull()?.id,
                            )
                        }
                    }.onFailure { e -> _state.update { it.copy(loading = false, error = e.userMessage()) } }
            }
            viewModelScope.launch {
                runCatching { api.currentUser().ocs.data }
                    .onSuccess { user -> _state.update { it.copy(userDisplayName = user.displayName ?: user.id) } }
            }
            viewModelScope.launch { capabilitiesRepository.refresh() }
        }

        fun select(typeId: String) {
            _state.update { it.copy(selectedTypeId = typeId) }
        }

        /** Text shared from another app: switch to a text task (not chat) so it can be processed. */
        fun onSharedText(text: String) {
            _state.update { s ->
                val selected = s.selectedType
                val target =
                    if (selected != null && !selected.isChat) {
                        selected.id
                    } else {
                        s.taskTypes.firstOrNull { it.id == "core:text2text:summary" }?.id
                            ?: s.taskTypes.firstOrNull { !it.isChat }?.id
                            ?: s.selectedTypeId
                    }
                s.copy(sharedText = text, selectedTypeId = target)
            }
        }

        fun consumeSharedText() {
            _state.update { it.copy(sharedText = null) }
        }

        fun signOut(onDone: () -> Unit) {
            authRepository.signOut()
            capabilitiesRepository.clear()
            onDone()
        }
    }
