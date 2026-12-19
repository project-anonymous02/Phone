package com.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun DeviceLogPanel(paired: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var logs by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        if (!paired) return
        loading = true
        try {
            logs = fetchDeviceLogs(context)
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Unable to load activity log."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(paired) {
        if (paired) {
            while (true) {
                refresh()
                delay(10_000)
            }
        } else {
            logs = emptyList()
            error = null
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("MCP activity", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Provider identity comes from its individual MCP credential. The log contains metadata only, not file contents or tokens.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!paired) {
            Text("Pair this phone to view activity.")
        } else {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Button(onClick = { scope.launch { refresh() } }, enabled = !loading) {
                    if (loading) CircularProgressIndicator() else Text("Refresh")
                }
                Text("  Last 50 events", style = MaterialTheme.typography.bodySmall)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (logs.isEmpty() && !loading && error == null) {
                Text("No MCP activity recorded yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            logs.forEach { item ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.optString("clientName", "MCP client"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${item.optString("action")} · ${item.optString("outcome")}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(item.optString("createdAt"), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val requestId = item.optString("requestId")
                        if (requestId.isNotBlank() && requestId != "null") {
                            Text("Request: ${requestId.take(8)}…", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
