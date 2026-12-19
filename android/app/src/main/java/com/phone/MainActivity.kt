package com.phone

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.phone.storage.StorageInventory
import com.phone.storage.StorageSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { PhoneApp() } }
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
    Status("Status"), McpUrl("MCP URL"), Log("Log")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var destination by rememberSaveable { mutableStateOf(Destination.Home) }
    var connectionSection by rememberSaveable { mutableStateOf(ConnectionSection.Status) }
    var fullAccess by rememberSaveable { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<StorageSnapshot?>(null) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }

    suspend fun scanStorage() {
        scanning = true
        scanError = null
        try {
            snapshot = withContext(Dispatchers.IO) {
                StorageInventory(context.applicationContext).scan()
            }
        } catch (error: Exception) {
            scanError = error.message ?: "Storage scan failed"
        } finally {
            scanning = false
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        scope.launch { scanStorage() }
    }

    LaunchedEffect(Unit) { scanStorage() }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Column {
                    Text("Phone", fontWeight = FontWeight.SemiBold)
                    Text(
                        destination.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            })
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
            Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp)
        ) {
            when (destination) {
                Destination.Home -> HomeScreen(snapshot)
                Destination.Explorer -> ExplorerScreen(
                    snapshot = snapshot,
                    scanning = scanning,
                    error = scanError,
                    onRefresh = { scope.launch { scanStorage() } },
                    onRequestPermissions = {
                        val permissions = if (Build.VERSION.SDK_INT >= 33) {
                            listOf(
                                Manifest.permission.READ_MEDIA_IMAGES,
                                Manifest.permission.READ_MEDIA_VIDEO,
                                Manifest.permission.READ_MEDIA_AUDIO
                            )
                        } else {
                            listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                        }
                        permissionLauncher.launch(permissions.toTypedArray())
                    }
                )
                Destination.Connection -> ConnectionScreen(connectionSection) {
                    connectionSection = it
                }
                Destination.Security -> SecurityScreen(fullAccess) {
                    fullAccess = it
                }
                Destination.Settings -> PlaceholderScreen(
                    "Settings", "Application preferences will be added in a later phase."
                )
            }
        }
    }
}

@Composable
private fun HomeScreen(snapshot: StorageSnapshot?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(8.dp))
        Text("Device overview", style = MaterialTheme.typography.headlineSmall)
        InfoCard("Connection", "Not paired", "Pairing is not implemented yet.")
        InfoCard(
            "Storage access",
            if (snapshot == null) "Scanning…" else "Inventory ready",
            snapshot?.let {
                "${it.roots.count { root -> root.detail.startsWith("Accessible") }} app-accessible locations found."
            } ?: "Checking app-accessible locations."
        )
        InfoCard("Security", "Approval mode", "Full access is OFF by default.")
    }
}

@Composable
private fun ExplorerScreen(
    snapshot: StorageSnapshot?,
    scanning: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onRequestPermissions: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(8.dp))
        Text("Storage inventory", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Read-only scan. Android private app data and restricted system folders are not exposed.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(onClick = onRefresh, enabled = !scanning) {
                Text(if (scanning) "Scanning…" else "Refresh")
            }
            Button(onClick = onRequestPermissions) { Text("Request media access") }
        }
        error?.let { Text("Scan error: $it", color = MaterialTheme.colorScheme.error) }
        snapshot?.let { data ->
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Shared media visible through MediaStore", fontWeight = FontWeight.SemiBold)
                    Text("Images: ${data.images?.toString() ?: "Permission required"}")
                    Text("Videos: ${data.videos?.toString() ?: "Permission required"}")
                    Text("Audio: ${data.audio?.toString() ?: "Permission required"}")
                }
            }
            Text("App-accessible directories", style = MaterialTheme.typography.titleMedium)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(data.roots, key = { it.id }) { root ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(root.label, fontWeight = FontWeight.SemiBold)
                            Text(
                                root.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(root.location, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            if (data.missingPermissions.isNotEmpty()) {
                Text(
                    "Media permissions not granted: ${data.missingPermissions.joinToString()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } ?: Text("Storage inventory has not completed.")
    }
}

@Composable
private fun ConnectionScreen(
    section: ConnectionSection,
    onSectionChange: (ConnectionSection) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ConnectionSection.entries.forEach { item ->
                FilterChip(
                    selected = section == item,
                    onClick = { onSectionChange(item) },
                    label = { Text(item.title) }
                )
            }
        }
        when (section) {
            ConnectionSection.Status -> PlaceholderScreen(
                "Connection status", "This device has not been paired with the Vercel backend."
            )
            ConnectionSection.McpUrl -> PlaceholderScreen(
                "MCP endpoint", "The endpoint will appear after secure device pairing. No token is stored in the URL."
            )
            ConnectionSection.Log -> PlaceholderScreen(
                "MCP activity", "Live provider logs will appear after backend integration."
            )
        }
    }
}

@Composable
private fun SecurityScreen(fullAccess: Boolean, onFullAccessChange: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(8.dp))
        Text("Access control", style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Izin Penuh", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (fullAccess) "Enabled — approval policy preview only."
                        else "Disabled — approval mode is the default.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = fullAccess, onCheckedChange = onFullAccessChange)
            }
        }
        Text(
            "This switch is still a UI preview. It does not authorize operations or grant Android permissions.",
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
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.titleMedium)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
