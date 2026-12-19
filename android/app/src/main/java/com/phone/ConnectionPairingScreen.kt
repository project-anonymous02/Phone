package com.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MCP_ENDPOINT = "https://phone-bridge-anonymousssssss.vercel.app/api/mcp"

@Composable
internal fun ConnectionPairingScreen(section: ConnectionSection, onSectionChange: (ConnectionSection) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf("") }
    var paired by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        paired = withContext(Dispatchers.IO) { DeviceCredentialStore.read(context) != null }
        if (paired) DeviceQueueScheduler.schedule(context)
    }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ConnectionSection.entries.forEach { item ->
                FilterChip(selected = section == item, onClick = { onSectionChange(item) }, label = { Text(item.title) })
            }
        }
        when (section) {
            ConnectionSection.Status -> {
                Text("Device connection", style = MaterialTheme.typography.headlineSmall)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (paired) "Paired" else "Not paired", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (paired) "Encrypted device credentials are stored using Android Keystore."
                            else "Create a one-time pairing code from the MCP client, then enter it below.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!paired) {
                            OutlinedTextField(
                                value = code,
                                onValueChange = { v -> code = v.filter { it in "0123456789abcdefABCDEF" }.take(20).uppercase() },
                                label = { Text("One-time pairing code") },
                                supportingText = { Text("${code.length}/20 hexadecimal characters") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    pairing = true
                                    message = null
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) { PairingClient.pair(context, code) }
                                            paired = true
                                            code = ""
                                            message = "Device paired successfully."
                                        } catch (e: Exception) {
                                            message = e.message ?: "Pairing failed."
                                        } finally { pairing = false }
                                    }
                                },
                                enabled = !pairing && code.length == 20
                            ) {
                                if (pairing) CircularProgressIndicator() else Text("Pair device")
                            }
                        } else {
                            TextButton(onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { DeviceCredentialStore.clear(context) }
                                    DeviceQueueScheduler.cancel(context)
                                    paired = false
                                    message = "Device credentials cleared from this phone."
                                }
                            }) { Text("Unpair this device") }
                        }
                        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    }
                }
                Text(
                    "Pairing needs the bridge database configured. The device token is generated on this phone and encrypted with Android Keystore.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (paired) ApprovalInboxPanel()
            }
            ConnectionSection.McpUrl -> {
                Text("MCP endpoint", style = MaterialTheme.typography.headlineSmall)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Streamable HTTP endpoint")
                        Text(MCP_ENDPOINT, fontFamily = FontFamily.Monospace)
                        Text(
                            "MCP client authentication uses a separate bearer token. Never put credentials in this URL.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            ConnectionSection.Log -> {
                Text("MCP activity", style = MaterialTheme.typography.headlineSmall)
                Text("Provider request logs will appear here after the device queue is connected.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
