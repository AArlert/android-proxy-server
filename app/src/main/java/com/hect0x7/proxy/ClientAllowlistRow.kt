package com.hect0x7.proxy

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hect0x7.proxy.core.ClientAllowlist

@Composable
internal fun ClientAllowlistRow(settings: ProxySettings, onSave: (ProxySettings) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val rules = settings.clientAllowlist
    val summary = when {
        rules == null -> "Off · Any reachable client can connect"
        rules.size == 0 -> "Invalid rules · All clients blocked"
        rules.allowsAll -> "All IPv4 clients allowed by /0"
        rules.size == 1 -> "On · 1 rule for HTTP and SOCKS5"
        else -> "On · ${rules.size} rules for HTTP and SOCKS5"
    }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Edit client allowlist") { editing = true }
            .padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Client allowlist", style = MaterialTheme.typography.bodyLarge)
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = if (rules?.size == 0) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = { editing = true }) { Text("Edit") }
    }
    if (editing) {
        AllowlistDialog(settings, onDismiss = { editing = false }) {
            editing = false
            onSave(it)
        }
    }
}

@Composable
private fun AllowlistDialog(
    settings: ProxySettings,
    onDismiss: () -> Unit,
    onSave: (ProxySettings) -> Unit,
) {
    var enabled by rememberSaveable { mutableStateOf(settings.allowlistEnabled) }
    var text by rememberSaveable { mutableStateOf(settings.allowlistRules) }
    val validation = remember(text, enabled) {
        if (!enabled) null else runCatching {
            ClientAllowlist.parse(text)
        }
    }
    val issue = validation?.exceptionOrNull()?.message
    val unrestricted = validation?.getOrNull()?.allowsAll == true
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Client allowlist") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().toggleable(
                        value = enabled, role = Role.Switch, onValueChange = { enabled = it },
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Restrict HTTP and SOCKS5", modifier = Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = null)
                }
                Text("Enter one client IPv4 address or CIDR network per line. Rules apply on every network.")
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    enabled = enabled,
                    label = { Text("Allowed clients") },
                    placeholder = { Text("192.0.2.14\n198.51.100.0/24") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    minLines = 3,
                    maxLines = 5,
                    isError = issue != null,
                    supportingText = {
                        if (issue != null) Text(issue)
                        else if (unrestricted) Text("The /0 rule allows every IPv4 client.")
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (settings.enabled) {
                    Text("Changing access rules disconnects current clients.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = validation?.isFailure != true,
                onClick = { onSave(settings.copy(allowlistEnabled = enabled, allowlistRules = text.trim())) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
