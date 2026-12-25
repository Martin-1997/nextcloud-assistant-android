package com.zeitlerit.ncassistant.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zeitlerit.ncassistant.R

/** The active account in the drawer header; tapping it shows the other accounts and "Add account". */
@Composable
internal fun AccountSwitcher(
    state: MainUiState,
    onSwitch: (accountId: String) -> Unit,
    onAddAccount: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .heightIn(min = 48.dp)
                    .padding(start = 28.dp, end = 28.dp)
                    .testTag("account-switcher"),
        ) {
            Text(
                listOfNotNull(state.userDisplayName, state.serverUrl?.removePrefix("https://")).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, stringResource(R.string.accounts))
        }
        if (expanded) {
            state.otherAccounts.forEach { account ->
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.AccountCircle, contentDescription = null) },
                    label = {
                        Column {
                            Text(account.username, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                account.serverUrl.removePrefix("https://"),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    selected = false,
                    onClick = { onSwitch(account.id) },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).testTag("account-${account.id}"),
                )
            }
            NavigationDrawerItem(
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                label = { Text(stringResource(R.string.add_account)) },
                selected = false,
                onClick = onAddAccount,
                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).testTag("add-account"),
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
        }
    }
}
