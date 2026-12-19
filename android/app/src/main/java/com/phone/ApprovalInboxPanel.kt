package com.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONObject

@Composable
internal fun ApprovalInboxPanel() {
    val context = LocalContext.current
    var pending by remember { mutableStateOf(ApprovalStore.pendingForApproval(context)) }

    LaunchedEffect(Unit) {
        while (true) {
            pending = ApprovalStore.pendingForApproval(context)
            delay(1_500)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Pending device requests", style = MaterialTheme.typography.titleLarge)
        if (pending.isEmpty()) {
            Text(
                "No operations are waiting for approval.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        pending.forEach { job ->
            ApprovalRequestCard(
                job = job,
                onDecision = { approved ->
                    val id = job.optString("id")
                    ApprovalStore.markDecision(context, id, approved)
                    DeviceQueueScheduler.enqueueAction(context, id, approved)
                    pending = ApprovalStore.pendingForApproval(context)
                }
            )
        }
    }
}

@Composable
private fun ApprovalRequestCard(job: JSONObject, onDecision: (Boolean) -> Unit) {
    val toolName = job.optString("tool_name", "Unknown operation")
    val arguments = job.optJSONObject("arguments")?.toString() ?: "{}"
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(toolName, style = MaterialTheme.typography.titleMedium)
            Text(
                arguments.take(360),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "This request can access only app-owned storage or folders you previously granted.",
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onDecision(true) }) { Text("Approve") }
                TextButton(onClick = { onDecision(false) }) { Text("Deny") }
            }
        }
    }
}
