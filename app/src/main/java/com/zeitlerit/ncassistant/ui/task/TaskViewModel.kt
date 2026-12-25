package com.zeitlerit.ncassistant.ui.task

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.data.api.userMessage
import com.zeitlerit.ncassistant.data.local.LocalFile
import com.zeitlerit.ncassistant.data.local.LocalFileAccess
import com.zeitlerit.ncassistant.data.local.LocalFiles
import com.zeitlerit.ncassistant.data.local.TaskShortcuts
import com.zeitlerit.ncassistant.data.local.VoiceRecorder
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import com.zeitlerit.ncassistant.domain.Feature
import com.zeitlerit.ncassistant.domain.FieldValue
import com.zeitlerit.ncassistant.domain.ShareRouting
import com.zeitlerit.ncassistant.domain.ShareTarget
import com.zeitlerit.ncassistant.domain.Task
import com.zeitlerit.ncassistant.domain.TaskForm
import com.zeitlerit.ncassistant.domain.TaskStatus
import com.zeitlerit.ncassistant.domain.TaskType
import com.zeitlerit.ncassistant.domain.UploadedFile
import com.zeitlerit.ncassistant.ui.common.UiText
import com.zeitlerit.ncassistant.ui.share.SharedContent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TaskUiState(
    val type: TaskType? = null,
    val values: Map<String, FieldValue> = emptyMap(),
    val invalidKeys: Set<String> = emptySet(),
    val showOptional: Boolean = false,
    /** Field keys with an upload/parse currently in progress. */
    val busyFields: Set<String> = emptySet(),
    val recordingField: String? = null,
    val submitting: Boolean = false,
    val currentTask: Task? = null,
    val history: List<Task> = emptyList(),
    val historyLoading: Boolean = false,
    val notifyRequested: Boolean = false,
    /** Polling the running task failed; progress is no longer being tracked. */
    val pollError: String? = null,
    /** Queue position while the current task waits to be picked up (NC 35+ / Assistant 4.1+). */
    val queuePosition: Int? = null,
)

/** One-off UI events. */
sealed interface TaskEvent {
    data class Message(
        val text: UiText,
    ) : TaskEvent

    data class OpenFile(
        val uri: Uri,
        val mimeType: String?,
        val share: Boolean,
    ) : TaskEvent
}

@HiltViewModel
class TaskViewModel
    @Inject
    constructor(
        private val repository: TaskRepository,
        private val localFiles: LocalFileAccess,
        private val recorder: VoiceRecorder,
        private val capabilities: CapabilitiesRepository,
        private val taskShortcuts: TaskShortcuts = TaskShortcuts.None,
    ) : ViewModel() {
        private val _state = MutableStateFlow(TaskUiState())
        val state: StateFlow<TaskUiState> = _state.asStateFlow()

        private val _events = MutableSharedFlow<TaskEvent>(extraBufferCapacity = 8)
        val events: SharedFlow<TaskEvent> = _events.asSharedFlow()

        private var pollJob: Job? = null
        private var submitJob: Job? = null

        fun bind(type: TaskType) {
            if (_state.value.type?.id == type.id) return
            _state.value = TaskUiState(type = type, values = TaskForm.initialValues(type))
            loadHistory()
        }

        /** Fills the form from content shared into the app: text into the text field, files into a fitting field. */
        fun prefill(shared: SharedContent) {
            shared.text?.let(::prefillText)
            val type = _state.value.type ?: return
            if (shared.files.isEmpty()) return
            val target = ShareRouting.targetIn(type, shared.kind) ?: return emit(UiText.Res(R.string.share_unsupported_file))
            // The field may be an optional one: make sure it is visible.
            if (type.optionalInputs.any { it.key == target.fieldKey }) _state.update { it.copy(showOptional = true) }
            when (target) {
                is ShareTarget.Files -> addFiles(target.fieldKey, shared.files)
                is ShareTarget.ImportText -> importTextFromFile(target.fieldKey, shared.files.first())
            }
        }

        fun prefillText(text: String) {
            val type = _state.value.type ?: return
            val field = type.inputs.firstOrNull { it.type == com.zeitlerit.ncassistant.domain.ShapeType.Text } ?: return
            setValue(field.key, FieldValue.Text(text))
        }

        fun setValue(
            key: String,
            value: FieldValue,
        ) {
            _state.update { it.copy(values = it.values + (key to value), invalidKeys = it.invalidKeys - key) }
        }

        fun toggleOptional() {
            _state.update { it.copy(showOptional = !it.showOptional) }
        }

        fun resetForm() {
            val type = _state.value.type ?: return
            pollJob?.cancel()
            submitJob?.cancel()
            _state.update {
                it.copy(
                    values = TaskForm.initialValues(type),
                    currentTask = null,
                    submitting = false,
                    pollError = null,
                    invalidKeys = emptySet(),
                    notifyRequested = false,
                )
            }
        }

        // ---- Files -------------------------------------------------------------

        fun addFiles(
            key: String,
            uris: List<Uri>,
        ) {
            if (uris.isEmpty()) return
            launchFieldJob(key) {
                val uploaded = uris.map { uri -> upload(localFiles.read(uri)) }
                appendFiles(key, uploaded)
            }
        }

        fun removeFile(
            key: String,
            file: UploadedFile,
        ) {
            val current = _state.value.values[key] as? FieldValue.Files ?: return
            setValue(key, current.copy(files = current.files - file))
        }

        /** Uploads a document and replaces the text field's content with its extracted text. */
        fun importTextFromFile(
            key: String,
            uri: Uri,
        ) {
            launchFieldJob(key) {
                val fileId = upload(localFiles.read(uri)).fileId
                val text = repository.parseTextFromFile(fileId)
                setValue(key, FieldValue.Text(text))
            }
        }

        fun startRecording(key: String) {
            if (_state.value.recordingField != null) return
            runCatching { recorder.start() }
                .onSuccess { _state.update { it.copy(recordingField = key) } }
                .onFailure { emit(UiText.Res(R.string.recording_failed, it.message.orEmpty())) }
        }

        /** Called when the screen goes away or the app goes to the background: never keep the mic open. */
        fun cancelRecording() {
            if (_state.value.recordingField == null) return
            recorder.cancel()
            _state.update { it.copy(recordingField = null) }
        }

        fun stopRecording() {
            val key = _state.value.recordingField ?: return
            _state.update { it.copy(recordingField = null) }
            val file = recorder.stop() ?: return emit(UiText.Res(R.string.recording_empty))
            launchFieldJob(key) {
                appendFiles(key, listOf(upload(localFiles.readFile(file))))
                file.delete()
            }
        }

        private suspend fun upload(file: LocalFile): UploadedFile =
            UploadedFile(repository.uploadInputFile(file.name, file.mimeType, file.size, file.open), file.name)

        private fun appendFiles(
            key: String,
            uploaded: List<UploadedFile>,
        ) {
            val type = _state.value.type ?: return
            val field = (type.inputs + type.optionalInputs).firstOrNull { it.key == key } ?: return
            val current = (_state.value.values[key] as? FieldValue.Files)?.files.orEmpty()
            val files = if (field.type.isList) current + uploaded else uploaded.takeLast(1)
            setValue(key, FieldValue.Files(files))
        }

        private fun launchFieldJob(
            key: String,
            block: suspend () -> Unit,
        ) {
            _state.update { it.copy(busyFields = it.busyFields + key) }
            viewModelScope.launch {
                runCatching { block() }.onFailure { emit(it.userMessage()) }
                _state.update { it.copy(busyFields = it.busyFields - key) }
            }
        }

        // ---- Running tasks -----------------------------------------------------

        fun submit() {
            val s = _state.value
            val type = s.type ?: return
            // The Run button is disabled in these states, but a double tap can arrive before recomposition.
            if (s.submitting || s.busyFields.isNotEmpty() || s.recordingField != null) return
            val missing = TaskForm.missingRequired(type, s.values)
            val invalid = TaskForm.invalidFields(type, s.values)
            if (missing.isNotEmpty() || invalid.isNotEmpty()) {
                _state.update {
                    it.copy(
                        invalidKeys = (missing + invalid).toSet(),
                        showOptional =
                            it.showOptional || invalid.any { k -> k !in missing },
                    )
                }
                return
            }
            _state.update { it.copy(submitting = true, notifyRequested = false, pollError = null) }
            submitJob =
                viewModelScope.launch {
                    runCatching { repository.schedule(type.id, TaskForm.buildInput(type, s.values)) }
                        .onSuccess { task ->
                            _state.update { it.copy(submitting = false, currentTask = task) }
                            follow(task.id)
                            runCatching { taskShortcuts.onTaskRun(type) }
                        }.onFailure { e ->
                            _state.update { it.copy(submitting = false) }
                            emit(e.userMessage())
                        }
                }
        }

        private fun follow(taskId: Long) {
            pollJob?.cancel()
            pollJob =
                viewModelScope.launch {
                    _state.update { it.copy(pollError = null) }
                    repository
                        .observe(taskId)
                        .catch { e ->
                            if (e is CancellationException) throw e
                            _state.update { s -> if (s.currentTask?.id == taskId) s.copy(pollError = e.userMessage()) else s }
                        }.collect { task ->
                            val position =
                                if (task.status == TaskStatus.Scheduled &&
                                    capabilities.serverInfo.value?.supports(Feature.TaskQueuePosition) == true
                                ) {
                                    repository.queuePosition(taskId)
                                } else {
                                    null
                                }
                            _state.update { s ->
                                if (s.currentTask?.id ==
                                    taskId
                                ) {
                                    s.copy(currentTask = task, queuePosition = position)
                                } else {
                                    s
                                }
                            }
                            if (task.status.isFinished) loadHistory()
                        }
                }
        }

        fun cancelCurrent() {
            val task = _state.value.currentTask ?: return
            viewModelScope.launch {
                runCatching { repository.cancel(task.id) }.onFailure { emit(it.userMessage()) }
            }
        }

        /**
         * Get a Nextcloud notification when the running task is done (useful for
         * slow providers). Calling it again cancels the request.
         */
        fun toggleNotify() {
            val task = _state.value.currentTask ?: return
            val enable = !_state.value.notifyRequested
            _state.update { it.copy(notifyRequested = enable) }
            viewModelScope.launch {
                runCatching { if (enable) repository.notifyWhenReady(task.id) else repository.cancelNotify(task.id) }
                    .onFailure { e ->
                        _state.update { s -> if (s.currentTask?.id == task.id) s.copy(notifyRequested = !enable) else s }
                        emit(e.userMessage())
                    }
            }
        }

        /** A running task from the history may already have a notification request. */
        private fun loadNotifyState(taskId: Long) {
            viewModelScope.launch {
                runCatching { repository.isNotifyRequested(taskId) }
                    .onSuccess { requested ->
                        _state.update { s ->
                            if (s.currentTask?.id ==
                                taskId
                            ) {
                                s.copy(notifyRequested = requested)
                            } else {
                                s
                            }
                        }
                    }
            }
        }

        /** Shows a task from the history (and resumes polling if it is still running). */
        fun open(task: Task) {
            val type = _state.value.type ?: return
            _state.update { it.copy(currentTask = task, values = TaskForm.valuesFromTask(type, task), notifyRequested = false) }
            if (!task.status.isFinished) {
                follow(task.id)
                loadNotifyState(task.id)
            }
        }

        fun delete(task: Task) {
            viewModelScope.launch {
                runCatching { repository.delete(task.id) }
                    .onSuccess {
                        _state.update { s ->
                            s.copy(
                                history = s.history.filterNot { it.id == task.id },
                                currentTask = s.currentTask?.takeIf { it.id != task.id },
                            )
                        }
                    }.onFailure { emit(it.userMessage()) }
            }
        }

        fun loadHistory() {
            val type = _state.value.type ?: return
            _state.update { it.copy(historyLoading = true) }
            viewModelScope.launch {
                runCatching { repository.tasks(type.id) }
                    .onSuccess { tasks -> _state.update { it.copy(history = tasks, historyLoading = false) } }
                    .onFailure { e ->
                        _state.update { it.copy(historyLoading = false) }
                        emit(e.userMessage())
                    }
            }
        }

        // ---- Output files ------------------------------------------------------

        suspend fun preview(
            taskId: Long,
            fileId: Long,
        ): ByteArray? = runCatching { repository.outputFilePreview(taskId, fileId) }.getOrNull()

        fun openOutputFile(
            taskId: Long,
            fileId: Long,
            share: Boolean,
        ) {
            viewModelScope.launch {
                runCatching {
                    repository.downloadOutputFile(taskId, fileId) { file ->
                        // The server sends e.g. "3-157" without an extension; viewers need one.
                        val base = file.fileName ?: "assistant-$taskId-$fileId"
                        val name = if ('.' in base) base else base + extensionFor(file.mimeType)
                        val mime = file.mimeType ?: LocalFiles.mimeTypeFor(name)
                        // Streamed straight into the cache file.
                        TaskEvent.OpenFile(localFiles.cache(name, file.content), mime, share)
                    }
                }.onSuccess { _events.emit(it) }
                    .onFailure { emit(it.userMessage()) }
            }
        }

        fun saveOutputFile(
            taskId: Long,
            fileId: Long,
        ) {
            viewModelScope.launch {
                runCatching { repository.saveOutputFile(taskId, fileId) }
                    .onSuccess { path ->
                        emit(
                            if (path !=
                                null
                            ) {
                                UiText.Res(R.string.saved_to, path)
                            } else {
                                UiText.Res(R.string.saved_to_nextcloud)
                            },
                        )
                    }.onFailure { emit(it.userMessage()) }
            }
        }

        fun shareOutputFileLink(
            taskId: Long,
            fileId: Long,
            serverUrl: String,
            onLink: (String) -> Unit,
        ) {
            viewModelScope.launch {
                runCatching { repository.shareOutputFile(taskId, fileId) }
                    .onSuccess { token -> onLink("$serverUrl/index.php/s/$token") }
                    .onFailure { emit(it.userMessage()) }
            }
        }

        private fun emit(text: String) = emit(UiText.Raw(text))

        private fun emit(text: UiText) {
            _events.tryEmit(TaskEvent.Message(text))
        }

        /** Resume tracking the current task after a polling failure. */
        fun retryPolling() {
            _state.value.currentTask?.let { follow(it.id) }
        }

        override fun onCleared() {
            recorder.cancel()
        }

        private fun extensionFor(mime: String?): String =
            when {
                mime == null -> ""
                mime.startsWith("image/png") -> ".png"
                mime.startsWith("image/jpeg") -> ".jpg"
                mime.startsWith("image/webp") -> ".webp"
                mime.startsWith("audio/mpeg") -> ".mp3"
                mime.startsWith("audio/wav") || mime.startsWith("audio/x-wav") -> ".wav"
                mime.startsWith("text/plain") -> ".txt"
                else -> ""
            }
    }
