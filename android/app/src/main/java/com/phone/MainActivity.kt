package com.phone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                PhoneApp()
            }
        }
    }
}

private enum class Destination(val title: String, val icon: ImageVector) {
    Home("Home", Icons.Default.Home),
    Explorer("Explorer", Icons.Default.Folder),
    Connection("Connection", Icons.Default.Link),
    Security("Security", Icons.Default.Security),
    Settings("Settings", Icons.Default.Settings)
}

private enum class ConnectionSection(val title: String) {
    Status("Status"),
    McpUrl("MCP URL"),
    Log("Log")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneApp() {
    var destination by rememberSaveable { mutableStateOf(Destination.Home) }
    var connectionSection by rememberSaveable { mutableStateOf(ConnectionSection.Status) }
    var fullAccess by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Phone", fontWeight = FontWeight.SemiBold)
                        Text(
                            destination.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach { item ->
                    NavigationBarItem(
                        selected = destination == item,
                        onClick = { destination = item },
                        icon = { Icon(item.icon, contentDescription = item.title) },
                        label = { Text(item.title) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            when (destination) {
                Destination.Home -> HomeScreen()
                Destination.Explorer -> PlaceholderScreen(
                    title = "File Explorer",
                    description = "File discovery will be added in the File Access Engine phase."
                )
                Destination.Connection -> ConnectionScreen(
                    section = connectionSection,
                    onSectionChange = { connectionSection = it }
                )
                Destination.Security -> SecurityScreen(
                    fullAccess = fullAccess,
                    onFullAccessChange = { fullAccess = it }
                )
                Destination.Settings -> PlaceholderScreen(
                    title = "Settings",
                    description = "Application preferences will be added in a later phase."
                )
            }
        }
    }
}

@Composable
private fun HomeScreen() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(8.dp))
        Text("Device overview", style = MaterialTheme.typography.headlineSmall)
        InfoCard("Connection", "Not paired", "Pairing is not implemented yet.")
        InfoCard("Storage access", "Not initialized", "No storage has been scanned.")
        InfoCard("Security", "Approval mode", "Full access is OFF by default.")
    }
}

@Composable
private fun ConnectionScreen(
    section: ConnectionSection,
    onSectionChange: (ConnectionSection) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ConnectionSection.entries.forEach { item ->
                androidx.compose.material3.FilterChip(
                    selected = section == item,
                    onClick = { onSectionChange(item) },
                    label = { Text(item.title) }
                )
            }
        }

        when (section) {
            ConnectionSection.Status -> PlaceholderScreen(
                title = "Connection status",
                description = "This device has not been paired with the Vercel backend."
            )
            ConnectionSection.McpUrl -> PlaceholderScreen(
                title = "MCP endpoint",
                description = "The endpoint will appear after secure device pairing. No token is stored in the URL."
            )
            ConnectionSection.Log -> ConnectionLogScreen()
        }
    }
}

@Composable
private fun ConnectionLogScreen() {
    val entries = emptyList<LogEntry>()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("MCP activity", style = MaterialTheme.typography.titleLarge)
            Text(
                "All providers",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (entries.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Link, contentDescription = null)
                    Text("No MCP activity yet", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Requests from ChatGPT and other connected MCP providers will appear here.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(entries) { entry -> LogEntryCard(entry) }
            }
        }
    }
}

@Composable
private fun LogEntryCard(entry: LogEntry) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(entry.provider, fontWeight = FontWeight.SemiBold)
            Text(entry.tool, style = MaterialTheme.typography.bodyMedium)
            Text(
                entry.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SecurityScreen(
    fullAccess: Boolean,
    onFullAccessChange: (Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(8.dp))
        Text("Access control", style = MaterialTheme.typography.headlineSmall)
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Izin Penuh", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (fullAccess) "Enabled — per-operation approval is disabled."
                        else "Disabled — approval is required for protected operations.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = fullAccess, onCheckedChange = onFullAccessChange)
            }
        }
        Text(
            "Prototype note: this switch is temporary UI state only. It does not grant Android permissions or authorize file operations yet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PlaceholderScreen(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun InfoCard(title: String, value: String, detail: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private data class LogEntry(
    val provider: String,
    val tool: String,
    val summary: String
)
