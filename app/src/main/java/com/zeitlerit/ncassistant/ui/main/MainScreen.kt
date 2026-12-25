package com.zeitlerit.ncassistant.ui.main

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.domain.ServerInfo
import com.zeitlerit.ncassistant.domain.SupportWindow
import com.zeitlerit.ncassistant.domain.TaskType
import com.zeitlerit.ncassistant.ui.chat.ChatScreen
import com.zeitlerit.ncassistant.ui.common.icon
import com.zeitlerit.ncassistant.ui.launch.LaunchRequest
import com.zeitlerit.ncassistant.ui.share.SharedContent
import com.zeitlerit.ncassistant.ui.task.TaskScreen
import kotlinx.coroutines.launch

/**
 * Main screen: a navigation drawer with all task types the server offers
 * (like the web Assistant's sidebar) and the selected task type's content.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    shared: SharedContent?,
    onSharedConsumed: () -> Unit,
    launch: LaunchRequest?,
    onLaunchConsumed: () -> Unit,
    onOpenAbout: () -> Unit,
    onAddAccount: () -> Unit,
    /** Another account is active now, or none: everything on screen belongs to the old one. */
    onAccountChanged: () -> Unit,
    viewModel: MainViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    LaunchedEffect(shared, state.taskTypes) {
        if (shared != null && state.taskTypes.isNotEmpty()) {
            viewModel.onShared(shared)
            onSharedConsumed()
        }
    }
    LaunchedEffect(launch, state.taskTypes) {
        if (launch != null && state.taskTypes.isNotEmpty()) {
            viewModel.onLaunch(launch)
            onLaunchConsumed()
            drawerState.close()
        }
    }
    val context = LocalContext.current
    LaunchedEffect(state.shareError) {
        state.shareError?.let {
            Toast.makeText(context, it.asString(context), Toast.LENGTH_LONG).show()
            viewModel.consumeShareError()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(start = 28.dp, top = 24.dp, end = 16.dp),
                    )
                    AccountSwitcher(
                        state = state,
                        onSwitch = { id -> viewModel.switchAccount(id, onAccountChanged) },
                        onAddAccount = {
                            scope.launch { drawerState.close() }
                            onAddAccount()
                        },
                    )
                    state.groupedTaskTypes.forEach { (category, types) ->
                        if (category != null && state.groupedTaskTypes.size > 1) {
                            Text(
                                category,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 28.dp, top = 12.dp, bottom = 4.dp),
                            )
                        }
                        types.forEach { type ->
                            NavigationDrawerItem(
                                icon = { Icon(type.icon(), contentDescription = null) },
                                label = { Text(type.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                selected = type.id == state.selectedTypeId,
                                onClick = {
                                    viewModel.select(type.id)
                                    scope.launch { drawerState.close() }
                                },
                                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                            )
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Info, contentDescription = null) },
                        label = { Text(stringResource(R.string.about_title)) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onOpenAbout()
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                    )
                    NavigationDrawerItem(
                        icon = { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null) },
                        label = { Text(stringResource(R.string.sign_out)) },
                        selected = false,
                        onClick = { viewModel.signOut(onAccountChanged) },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        },
    ) {
        val selected = state.selectedType
        val openDrawer: () -> Unit = { scope.launch { drawerState.open() } }
        val serverInfo by viewModel.serverInfo.collectAsState()
        Column(Modifier.fillMaxSize()) {
            serverInfo?.let { ServerWarningBanner(it) }
            Box(Modifier.weight(1f)) {
                MainContent(selected, state, viewModel, openDrawer)
            }
        }
    }
}

/**
 * Warns about servers below the maintained window (same window as the README)
 * and about a missing or disabled Assistant app. Nothing is shown otherwise.
 */
@Composable
private fun ServerWarningBanner(info: ServerInfo) {
    val text =
        when {
            !info.isServerSupported ->
                stringResource(
                    R.string.unsupported_server,
                    info.serverMajor ?: 0,
                    SupportWindow.OLDEST_MAJOR,
                    SupportWindow.NEWEST_MAJOR,
                )
            !info.isAssistantUsable -> stringResource(R.string.assistant_unavailable)
            else -> return
        }
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
        Text(
            text,
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("unsupported-server"),
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun MainContent(
    selected: TaskType?,
    state: MainUiState,
    viewModel: MainViewModel,
    openDrawer: () -> Unit,
) {
    when {
        selected?.isChat == true ->
            ChatScreen(
                onOpenDrawer = openDrawer,
                startNew = state.newConversation,
                onStartedNew = viewModel::consumeNewConversation,
            )
        selected != null ->
            TaskScreen(
                type = selected,
                serverUrl = state.serverUrl.orEmpty(),
                shared = state.shared,
                onSharedConsumed = viewModel::consumeShared,
                onOpenDrawer = openDrawer,
                startRecording = state.startRecording,
                onStartedRecording = viewModel::consumeStartRecording,
            )
        else ->
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(stringResource(R.string.app_name)) },
                        navigationIcon = {
                            IconButton(onClick = openDrawer) { Icon(Icons.Default.Menu, stringResource(R.string.open_menu)) }
                        },
                        actions = {
                            IconButton(onClick = viewModel::refresh) { Icon(Icons.Default.Refresh, stringResource(R.string.refresh)) }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(),
                    )
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                    when {
                        state.loading -> CircularProgressIndicator()
                        else ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Text(
                                    state.error ?: stringResource(R.string.no_task_types),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Button(onClick = viewModel::refresh) { Text(stringResource(R.string.common_retry)) }
                            }
                    }
                }
            }
    }
}
