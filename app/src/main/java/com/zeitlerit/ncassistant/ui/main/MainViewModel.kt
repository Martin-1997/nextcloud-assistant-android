package com.zeitlerit.ncassistant.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.data.api.AssistantApi
import com.zeitlerit.ncassistant.data.api.userMessage
import com.zeitlerit.ncassistant.data.auth.AuthRepository
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import com.zeitlerit.ncassistant.domain.ServerInfo
import com.zeitlerit.ncassistant.domain.ShareRouting
import com.zeitlerit.ncassistant.domain.TaskType
import com.zeitlerit.ncassistant.ui.common.UiText
import com.zeitlerit.ncassistant.ui.launch.LaunchRequest
import com.zeitlerit.ncassistant.ui.share.SharedContent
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
    /** Text or files shared into the app from another app, to prefill the next form. */
    val shared: SharedContent? = null,
    /** Shared files no task type on the server can take, or a shortcut to a task type it doesn't have. */
    val shareError: UiText? = null,
    /** The app was opened to start a new conversation. */
    val newConversation: Boolean = false,
    /** The app was opened to record: start as soon as the selected task is shown. */
    val startRecording: Boolean = false,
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

        /**
         * Content shared from another app: switch to a task type that can use it
         * (files: e.g. OCR for images, speech-to-text for audio, summary for
         * documents; text: a text task, not chat). The task form is prefilled from [MainUiState.shared].
         */
        fun onShared(content: SharedContent) {
            _state.update { s ->
                val forFiles =
                    content.files.takeIf { it.isNotEmpty() }?.let {
                        ShareRouting.taskTypeForFiles(
                            s.taskTypes,
                            content.kind,
                            s.selectedType,
                        )
                    }
                when {
                    forFiles != null -> s.copy(shared = content, selectedTypeId = forFiles.id)
                    content.text != null -> {
                        // Files nobody can take are dropped; the text still gets processed.
                        val target = ShareRouting.taskTypeForText(s.taskTypes, s.selectedType)
                        s.copy(
                            shared = content.copy(files = emptyList()),
                            selectedTypeId = target?.id ?: s.selectedTypeId,
                            shareError = UiText.Res(R.string.share_unsupported_file).takeIf { content.files.isNotEmpty() },
                        )
                    }
                    else -> s.copy(shareError = UiText.Res(R.string.share_unsupported_file))
                }
            }
        }

        fun consumeShared() {
            _state.update { it.copy(shared = null) }
        }

        /** The app was opened at a task type, e.g. from a launcher shortcut. */
        fun onLaunch(request: LaunchRequest) {
            _state.update { s ->
                if (s.taskTypes.any { it.id == request.taskTypeId }) {
                    s.copy(
                        selectedTypeId = request.taskTypeId,
                        newConversation = request.newConversation,
                        startRecording = request.startRecording,
                    )
                } else {
                    s.copy(shareError = UiText.Res(R.string.task_type_unavailable))
                }
            }
        }

        fun consumeNewConversation() {
            _state.update { it.copy(newConversation = false) }
        }

        fun consumeStartRecording() {
            _state.update { it.copy(startRecording = false) }
        }

        fun consumeShareError() {
            _state.update { it.copy(shareError = null) }
        }

        fun signOut(onDone: () -> Unit) {
            authRepository.signOut()
            capabilitiesRepository.clear()
            onDone()
        }
    }
