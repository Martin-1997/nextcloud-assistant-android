package com.zeitlerit.ncassistant.ui.chat

import android.content.ClipData
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.domain.ChatMessage
import com.zeitlerit.ncassistant.domain.ChatRole
import com.zeitlerit.ncassistant.domain.ChatSession
import com.zeitlerit.ncassistant.domain.PendingAgencyActions
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    onOpenDrawer: () -> Unit,
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showSessions by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ChatSession?>(null) }
    var confirmDelete by remember { mutableStateOf<ChatSession?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(viewModel) { viewModel.toasts.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(state.messages.size, state.generating) {
        val count = state.messages.size + if (state.generating) 1 else 0
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.activeSession?.title ?: stringResource(R.string.new_conversation),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { IconButton(onClick = onOpenDrawer) { Icon(Icons.Default.Menu, stringResource(R.string.open_menu)) } },
                actions = {
                    IconButton(
                        onClick = viewModel::newConversation,
                    ) { Icon(Icons.Default.AddComment, stringResource(R.string.new_conversation)) }
                    IconButton(onClick = {
                        viewModel.loadSessions()
                        showSessions = true
                    }) { Icon(Icons.Default.History, stringResource(R.string.conversations)) }
                    state.activeSession?.let { session ->
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more)) }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.rename)) },
                                    leadingIcon = { Icon(Icons.Default.Edit, null) },
                                    onClick = {
                                        menuOpen = false
                                        renaming = session
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.remember_conversation)) },
                                    leadingIcon = { Icon(Icons.Default.Memory, null) },
                                    trailingIcon = {
                                        Switch(
                                            checked = session.isRemembered,
                                            onCheckedChange = null,
                                            modifier = Modifier.testTag("remember-switch"),
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        viewModel.setRemembered(session, !session.isRemembered)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.generate_title)) },
                                    leadingIcon = { Icon(Icons.Default.AutoAwesome, null) },
                                    onClick = {
                                        menuOpen = false
                                        viewModel.generateTitle(session)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.delete)) },
                                    leadingIcon = { Icon(Icons.Default.Delete, null) },
                                    onClick = {
                                        menuOpen = false
                                        confirmDelete = session
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.messagesLoading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    state.messages.isEmpty() && !state.generating ->
                        EmptyChat(
                            agencyAvailable = state.agencyAvailable,
                            onSuggestion = viewModel::onInputChange,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    else ->
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize().testTag("chat-messages"),
                        ) {
                            val lastAssistantId =
                                state.messages
                                    .lastOrNull()
                                    ?.takeIf { it.role == ChatRole.Assistant }
                                    ?.id
                            items(state.messages, key = { it.id }) { message ->
                                MessageBubble(
                                    message = message,
                                    canRegenerate = message.id == lastAssistantId && !state.generating,
                                    onRegenerate = { viewModel.regenerate(message) },
                                    onDelete = { viewModel.deleteMessage(message) },
                                )
                            }
                            if (state.generating) {
                                item(key = "typing") { TypingBubble() }
                            }
                        }
                }
            }
            if (!state.pendingActions.isEmpty) {
                PendingActionsCard(state.pendingActions, viewModel::answerPendingActions)
            }
            state.error?.let { error ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            MaterialTheme.colorScheme.errorContainer,
                        ).padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(error, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                    if (state.activeSessionId !=
                        null
                    ) {
                        TextButton(onClick = viewModel::retry) { Text(stringResource(R.string.common_retry)) }
                    }
                    TextButton(onClick = viewModel::dismissError) { Text(stringResource(R.string.dismiss)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.input,
                    onValueChange = viewModel::onInputChange,
                    placeholder = { Text(stringResource(R.string.chat_input_hint)) },
                    maxLines = 6,
                    modifier = Modifier.weight(1f).testTag("chat-input"),
                )
                FilledIconButton(
                    onClick = viewModel::send,
                    enabled = state.canSend,
                    modifier = Modifier.padding(start = 8.dp).testTag("chat-send"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send))
                }
            }
        }
    }

    if (showSessions) {
        ModalBottomSheet(onDismissRequest = { showSessions = false }) {
            Text(stringResource(R.string.conversations), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp))
            if (state.sessions.isEmpty()) {
                Text(stringResource(R.string.no_conversations), modifier = Modifier.padding(16.dp))
            }
            LazyColumn {
                items(state.sessions, key = { it.id }) { session ->
                    ListItem(
                        headlineContent = {
                            Text(
                                session.title ?: stringResource(R.string.untitled),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = {
                            Column {
                                session.timestamp?.let {
                                    Text(
                                        DateUtils
                                            .getRelativeTimeSpanString(
                                                it * DateUtils.SECOND_IN_MILLIS,
                                            ).toString(),
                                    )
                                }
                                // What the assistant remembers from this conversation.
                                if (session.isRemembered && session.summary != null) {
                                    Text(
                                        session.summary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        },
                        leadingContent =
                            if (session.isRemembered) {
                                { Icon(Icons.Default.Memory, stringResource(R.string.remembered)) }
                            } else {
                                null
                            },
                        trailingContent = {
                            IconButton(
                                onClick = { confirmDelete = session },
                            ) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
                        },
                        modifier =
                            Modifier.clickable {
                                showSessions = false
                                viewModel.openSession(session.id)
                            },
                    )
                }
            }
        }
    }

    renaming?.let { session ->
        var title by remember(session.id) { mutableStateOf(session.title.orEmpty()) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.rename)) },
            text = { OutlinedTextField(value = title, onValueChange = { title = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameSession(session, title.trim())
                    renaming = null
                }, enabled = title.isNotBlank()) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    confirmDelete?.let { session ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.delete_conversation)) },
            text = { Text(stringResource(R.string.delete_conversation_confirm, session.title ?: stringResource(R.string.untitled))) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteSession(session)
                    confirmDelete = null
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: ChatMessage,
    canRegenerate: Boolean,
    onRegenerate: () -> Unit,
    onDelete: () -> Unit,
) {
    val isHuman = message.role == ChatRole.Human
    var menu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isHuman) Arrangement.End else Arrangement.Start) {
        Box {
            Column(
                Modifier
                    .widthIn(max = 320.dp)
                    .background(
                        if (isHuman) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        RoundedCornerShape(16.dp),
                    ).combinedClickable(onClick = {}, onLongClick = { menu = true })
                    .padding(12.dp)
                    .testTag(if (isHuman) "message-human" else "message-assistant"),
            ) {
                SelectionContainer {
                    if (isHuman) {
                        Text(message.content, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    } else {
                        // Assistant 3.2+ formats chat answers as Markdown.
                        Markdown(message.content, modifier = Modifier.testTag("markdown"))
                    }
                }
                if (canRegenerate) {
                    Row {
                        IconButton(onClick = onRegenerate, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Refresh, stringResource(R.string.regenerate), Modifier.size(18.dp))
                        }
                        IconButton(onClick = {
                            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Assistant", message.content))) }
                        }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.ContentCopy, stringResource(R.string.copy), Modifier.size(18.dp))
                        }
                    }
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = {
                    Text(
                        stringResource(R.string.copy),
                    )
                }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) }, onClick = {
                    menu = false
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Assistant", message.content))) }
                })
                DropdownMenuItem(text = {
                    Text(
                        stringResource(R.string.delete),
                    )
                }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = {
                    menu = false
                    onDelete()
                })
            }
        }
    }
}

@Composable
private fun TypingBubble() {
    Row(
        Modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp))
            .padding(12.dp)
            .testTag("chat-typing"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Text(stringResource(R.string.assistant_thinking), modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun PendingActionsCard(
    actions: PendingAgencyActions,
    onAnswer: (Boolean) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth().padding(8.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.agency_confirm_title), style = MaterialTheme.typography.titleSmall)
            actions.actions.forEach { Text("• $it") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onAnswer(true) }) { Text(stringResource(R.string.confirm)) }
                OutlinedButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.reject)) }
            }
        }
    }
}

private val AGENCY_SUGGESTIONS =
    listOf(R.string.agency_suggestion_weather, R.string.agency_suggestion_share, R.string.agency_suggestion_actions)

/** Empty conversation: a hint, plus example requests when the Context Agent can act (like the web UI). */
@Composable
private fun EmptyChat(
    agencyAvailable: Boolean,
    onSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.chat_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (agencyAvailable) {
            AGENCY_SUGGESTIONS.forEach { res ->
                val text = stringResource(res)
                androidx.compose.material3.SuggestionChip(
                    onClick = { onSuggestion(text) },
                    label = { Text(text) },
                    modifier = Modifier.testTag("agency-suggestion"),
                )
            }
        }
    }
}

/** Markdown with the app's colors and type scale. */
@Composable
private fun Markdown(
    content: String,
    modifier: Modifier = Modifier,
) {
    com.mikepenz.markdown.m3.Markdown(
        content = content,
        modifier = modifier,
    )
}
