package com.zeitlerit.ncassistant.ui.task

import android.content.ClipData
import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.domain.FieldValue
import com.zeitlerit.ncassistant.domain.ShapeType
import com.zeitlerit.ncassistant.domain.Task
import com.zeitlerit.ncassistant.domain.TaskStatus
import com.zeitlerit.ncassistant.domain.TaskType
import com.zeitlerit.ncassistant.domain.displayText
import com.zeitlerit.ncassistant.ui.share.SharedContent
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskScreen(
    type: TaskType,
    serverUrl: String,
    shared: SharedContent?,
    onSharedConsumed: () -> Unit,
    onOpenDrawer: () -> Unit,
    /** Start recording into the first audio field, asking for the permission if needed. */
    startRecording: Boolean = false,
    onStartedRecording: () -> Unit = {},
    viewModel: TaskViewModel = hiltViewModel(key = "task-${type.id}"),
) {
    LaunchedEffect(type) { viewModel.bind(type) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val linkCopied = stringResource(R.string.link_copied)

    LaunchedEffect(shared, state.type) {
        if (shared != null && state.type?.id == type.id) {
            viewModel.prefill(shared)
            onSharedConsumed()
        }
    }
    // Never leave the microphone running when this task screen is left or the app is backgrounded.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(viewModel, lifecycleOwner) {
        val observer =
            androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) viewModel.cancelRecording()
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.cancelRecording()
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is TaskEvent.Message -> snackbar.showSnackbar(event.text.asString(context))
                is TaskEvent.OpenFile -> {
                    val intent =
                        if (event.share) {
                            // The grant only travels via data/ClipData, not EXTRA_STREAM alone.
                            val send =
                                Intent(Intent.ACTION_SEND)
                                    .setType(event.mimeType ?: "*/*")
                                    .putExtra(Intent.EXTRA_STREAM, event.uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            send.clipData = ClipData.newRawUri(null, event.uri)
                            Intent
                                .createChooser(send, null)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        } else {
                            Intent(Intent.ACTION_VIEW)
                                .setDataAndType(event.uri, event.mimeType ?: "*/*")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    runCatching { context.startActivity(intent) }.onFailure { snackbar.showSnackbar(it.message ?: "") }
                }
            }
        }
    }

    val fieldActions =
        remember(viewModel) {
            FieldActions(
                onValue = viewModel::setValue,
                onAddFiles = viewModel::addFiles,
                onRemoveFile = viewModel::removeFile,
                onImportText = viewModel::importTextFromFile,
                onStartRecording = viewModel::startRecording,
                onStopRecording = viewModel::stopRecording,
            )
        }
    val outputActions =
        remember(viewModel, serverUrl) {
            OutputActions(
                loadPreview = viewModel::preview,
                open = { t, f -> viewModel.openOutputFile(t, f, share = false) },
                share = { t, f -> viewModel.openOutputFile(t, f, share = true) },
                saveToNextcloud = viewModel::saveOutputFile,
                shareLink = { t, f ->
                    viewModel.shareOutputFileLink(t, f, serverUrl) { link ->
                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Link", link)))
                            snackbar.showSnackbar(linkCopied)
                        }
                    }
                },
            )
        }

    val firstAudioField = type.inputs.firstOrNull { it.type.elementType == ShapeType.Audio }?.key

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(type.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onOpenDrawer) { Icon(Icons.Default.Menu, stringResource(R.string.open_menu)) } },
                actions = {
                    IconButton(onClick = viewModel::loadHistory) { Icon(Icons.Default.Refresh, stringResource(R.string.refresh)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).testTag("task-form"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column {
                    Text(type.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // Like the web UI (assistant 3.4+): which provider will process the task.
                    type.providerName?.let {
                        Text(
                            stringResource(R.string.provided_by, it),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp).testTag("provider-name"),
                        )
                    }
                }
            }
            items(type.inputs, key = { "in-${it.key}" }) { field ->
                TaskField(
                    field = field,
                    value = state.values[field.key] ?: FieldValue.Text(),
                    isInvalid = field.key in state.invalidKeys,
                    isBusy = field.key in state.busyFields,
                    isRecording = state.recordingField == field.key,
                    actions = fieldActions,
                    autoRecord = startRecording && state.type?.id == type.id && field.key == firstAudioField,
                    onAutoRecord = onStartedRecording,
                )
            }
            if (type.optionalInputs.isNotEmpty()) {
                item {
                    TextButton(onClick = viewModel::toggleOptional) {
                        Icon(if (state.showOptional) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                        Text(stringResource(R.string.advanced_options))
                    }
                }
                if (state.showOptional) {
                    items(type.optionalInputs, key = { "opt-${it.key}" }) { field ->
                        TaskField(
                            field = field,
                            value = state.values[field.key] ?: FieldValue.Text(),
                            isInvalid = field.key in state.invalidKeys,
                            isBusy = field.key in state.busyFields,
                            isRecording = state.recordingField == field.key,
                            actions = fieldActions,
                        )
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = viewModel::submit,
                        enabled = !state.submitting && state.busyFields.isEmpty() && state.recordingField == null,
                        modifier = Modifier.testTag("run-task"),
                    ) {
                        if (state.submitting) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.run_task))
                    }
                    OutlinedButton(onClick = viewModel::resetForm) { Text(stringResource(R.string.reset)) }
                }
            }
            state.currentTask?.let { task ->
                item(key = "result") {
                    ResultCard(
                        task,
                        type,
                        state.notifyRequested,
                        state.pollError,
                        state.queuePosition,
                        viewModel::cancelCurrent,
                        viewModel::toggleNotify,
                        viewModel::retryPolling,
                        outputActions,
                    )
                }
            }
            item {
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Text(stringResource(R.string.history), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (state.historyLoading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                if (!state.historyLoading && state.history.isEmpty()) {
                    Text(stringResource(R.string.history_empty), style = MaterialTheme.typography.bodySmall)
                }
            }
            items(state.history, key = { "h-${it.id}" }) { task ->
                HistoryItem(task, type, onOpen = { viewModel.open(task) }, onDelete = { viewModel.delete(task) })
            }
        }
    }
}

@Composable
private fun ResultCard(
    task: Task,
    type: TaskType,
    notifyRequested: Boolean,
    pollError: String?,
    queuePosition: Int?,
    onCancel: () -> Unit,
    onNotify: () -> Unit,
    onRetryPolling: () -> Unit,
    outputActions: OutputActions,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().testTag("task-result"),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.result), style = MaterialTheme.typography.titleMedium)
            if (pollError != null && !task.status.isFinished) {
                Text(stringResource(R.string.task_poll_failed, pollError), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = onRetryPolling) { Text(stringResource(R.string.retry)) }
                return@Column
            }
            when (task.status) {
                TaskStatus.Successful -> TaskOutputs(task, type.allOutputs, outputActions)
                TaskStatus.Failed ->
                    Text(
                        task.errorMessage ?: stringResource(R.string.task_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                TaskStatus.Cancelled -> Text(stringResource(R.string.task_cancelled))
                else -> {
                    Text(
                        queuePosition?.let { stringResource(R.string.queue_position, it + 1) } ?: stringResource(statusLabel(task.status)),
                        modifier = Modifier.testTag("task-status"),
                    )
                    val progress = task.progress
                    if (progress != null && progress > 0) {
                        LinearProgressIndicator(progress = { progress.toFloat() }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
                        OutlinedButton(onClick = onNotify, modifier = Modifier.testTag("notify-toggle")) {
                            Icon(if (notifyRequested) Icons.Default.NotificationsOff else Icons.Default.Notifications, null)
                            Text(stringResource(if (notifyRequested) R.string.notify_cancel else R.string.notify_when_ready))
                        }
                    }
                }
            }
        }
    }
}

fun statusLabel(status: TaskStatus): Int =
    when (status) {
        TaskStatus.Scheduled -> R.string.status_scheduled
        TaskStatus.Running -> R.string.status_running
        TaskStatus.Successful -> R.string.status_successful
        TaskStatus.Failed -> R.string.status_failed
        TaskStatus.Cancelled -> R.string.status_cancelled
        TaskStatus.Unknown -> R.string.status_unknown
    }

@Composable
private fun HistoryItem(
    task: Task,
    type: TaskType,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val firstInput = type.inputs.firstOrNull { !it.type.isFile }?.let { task.input[it.key]?.displayText() }
    val time = task.scheduledAt?.let { DateUtils.getRelativeTimeSpanString(it * DateUtils.SECOND_IN_MILLIS).toString() }.orEmpty()
    ListItem(
        headlineContent = { Text(firstInput?.ifBlank { null } ?: "#${task.id}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text("${stringResource(statusLabel(task.status))} · $time") },
        trailingContent = {
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
        },
        modifier = Modifier.clickable(onClick = onOpen),
    )
}
