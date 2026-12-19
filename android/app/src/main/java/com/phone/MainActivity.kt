package com.phone

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import com.phone.storage.DirectoryListing
import com.phone.storage.GrantedDocumentTree
import com.phone.storage.StorageBrowser
import com.phone.storage.StorageEntry
import com.phone.storage.StorageEntrySource
import com.phone.storage.StorageFileReader
import com.phone.storage.StorageReadResult
import com.phone.storage.StorageInventory
import com.phone.storage.StorageRoot
import com.phone.storage.StorageSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
        setContent { MaterialTheme { PhoneApp() } }
    }

    override fun onStart() {
        super.onStart()
        BackgroundStatusNotification.hide(this)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && DeviceCredentialStore.read(this) != null) {
            BackgroundStatusNotification.show(this)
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

internal enum class ConnectionSection(val title: String) {
    Status("Status"), McpUrl("MCP URL"), Log("Log")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var destination by rememberSaveable { mutableStateOf(Destination.Home) }
    var connectionSection by rememberSaveable { mutableStateOf(ConnectionSection.Status) }
    var fullAccess by rememberSaveable { mutableStateOf(SecurityPreferences.isFullAccessEnabled(context)) }
    var accessModeUpdating by remember { mutableStateOf(false) }
    var accessModeError by remember { mutableStateOf<String?>(null) }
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
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            val appSettings = Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            runCatching { context.startActivity(appSettings) }.onFailure {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                            }
                        } else {
                            permissionLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
                        }
                    }
                )
                Destination.Connection -> ConnectionScreen(connectionSection) {
                    connectionSection = it
                }
                Destination.Security -> SecurityScreen(fullAccess, accessModeUpdating, accessModeError) { enabled ->
                    scope.launch {
                        accessModeUpdating = true
                        accessModeError = null
                        try {
                            withContext(Dispatchers.IO) {
                                SecurityPreferences.setFullAccessEnabled(context, enabled)
                            }
                            fullAccess = enabled
                        } catch (error: Exception) {
                            accessModeError = error.message ?: "Unable to update access mode."
                        } finally {
                            accessModeUpdating = false
                        }
                    }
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
            if (snapshot == null) "ScanningÃ¢ÂÂ¦" else "Inventory ready",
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val browser = remember(context) { StorageBrowser(context) }
    val fileReader = remember(context) { StorageFileReader(context) }
    var previewName by remember { mutableStateOf("") }
    var previewResult by remember { mutableStateOf<StorageReadResult?>(null) }
    var previewLoading by remember { mutableStateOf(false) }
    var previewError by remember { mutableStateOf<String?>(null) }

    var selectedRoot by remember { mutableStateOf<StorageRoot?>(null) }
    var selectedTree by remember { mutableStateOf<GrantedDocumentTree?>(null) }
    var fileRelativePath by remember { mutableStateOf("") }
    var documentParentId by remember { mutableStateOf<String?>(null) }
    var documentAncestors by remember { mutableStateOf<List<String?>>(emptyList()) }
    var listing by remember { mutableStateOf<DirectoryListing?>(null) }
    var listingLoading by remember { mutableStateOf(false) }
    var listingError by remember { mutableStateOf<String?>(null) }
    var grantedTrees by remember { mutableStateOf<List<GrantedDocumentTree>>(emptyList()) }

    fun loadFileDirectory(root: StorageRoot, relativePath: String) {
        selectedRoot = root
        selectedTree = null
        fileRelativePath = relativePath
        listingLoading = true
        listingError = null
        scope.launch {
            try {
                listing = withContext(Dispatchers.IO) {
                    browser.listFileDirectory(root, relativePath)
                }
            } catch (failure: Exception) {
                listing = null
                listingError = failure.message ?: "Unable to list this directory."
            } finally {
                listingLoading = false
            }
        }
    }

    fun loadDocumentDirectory(
        tree: GrantedDocumentTree,
        parentId: String?,
        ancestors: List<String?>
    ) {
        selectedRoot = null
        selectedTree = tree
        documentParentId = parentId
        documentAncestors = ancestors
        listingLoading = true
        listingError = null
        scope.launch {
            try {
                listing = withContext(Dispatchers.IO) {
                    browser.listDocumentTree(tree, parentId)
                }
            } catch (failure: Exception) {
                listing = null
                listingError = failure.message ?: "Unable to list this folder."
            } finally {
                listingLoading = false
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                listingLoading = true
                listingError = null
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                    val tree = withContext(Dispatchers.IO) {
                        browser.describeDocumentTree(uri)
                    }
                    grantedTrees = withContext(Dispatchers.IO) {
                        browser.getPersistedDocumentTrees()
                    }
                    loadDocumentDirectory(tree, null, emptyList())
                } catch (failure: Exception) {
                    listingError = failure.message ?: "Could not retain folder access."
                } finally {
                    listingLoading = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        grantedTrees = withContext(Dispatchers.IO) {
            browser.getPersistedDocumentTrees()
        }
    }

    fun returnToLocations() {
        selectedRoot = null
        selectedTree = null
        fileRelativePath = ""
        documentParentId = null
        documentAncestors = emptyList()
        listing = null
        listingError = null
    }

    fun navigateUp() {
        val root = selectedRoot
        if (root != null) {
            val parentPath = fileRelativePath.substringBeforeLast('/', "")
            loadFileDirectory(root, parentPath)
            return
        }

        val tree = selectedTree ?: return
        if (documentAncestors.isNotEmpty()) {
            loadDocumentDirectory(
                tree,
                documentAncestors.last(),
                documentAncestors.dropLast(1)
            )
        } else {
            returnToLocations()
        }
    }

    fun openEntry(entry: StorageEntry) {
        if (!entry.isDirectory) return
        when (entry.source) {
            StorageEntrySource.APP_FILE -> {
                val root = selectedRoot ?: return
                val path = entry.relativePath ?: return
                loadFileDirectory(root, path)
            }
            StorageEntrySource.DOCUMENT_TREE -> {
                val tree = selectedTree ?: return
                val id = entry.documentId ?: return
                loadDocumentDirectory(
                    tree,
                    id,
                    documentAncestors + documentParentId
                )
            }
        }
    }

    fun openFile(entry: StorageEntry) {
        if (entry.isDirectory) return
        previewName = entry.name
        previewResult = null
        previewError = null
        previewLoading = true
        scope.launch {
            try {
                previewResult = withContext(Dispatchers.IO) {
                    when (entry.source) {
                        StorageEntrySource.APP_FILE -> {
                            val root = selectedRoot
                                ?: throw SecurityException("Storage root is no longer selected.")
                            val path = entry.relativePath
                                ?: throw SecurityException("File path is unavailable.")
                            fileReader.readAppFile(root, path)
                        }
                        StorageEntrySource.DOCUMENT_TREE -> {
                            val tree = selectedTree
                                ?: throw SecurityException("Granted folder is no longer selected.")
                            val id = entry.documentId
                                ?: throw SecurityException("Document identifier is unavailable.")
                            fileReader.readDocument(tree.uri, id)
                        }
                    }
                }
            } catch (failure: Exception) {
                previewError = failure.message ?: "Unable to read this file."
            } finally {
                previewLoading = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Text("Storage explorer", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Read-only browsing. Android still blocks other apps' private data and restricted system folders.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRefresh, enabled = !scanning) {
                Text(if (scanning) "ScanningÃ¢ÂÂ¦" else "Refresh inventory")
            }
            Button(onClick = { folderPicker.launch(null) }) {
                Text("Grant all files access")
            }
        }

        if (selectedRoot == null && selectedTree == null) {
            Text("Storage locations", style = MaterialTheme.typography.titleMedium)
            if (snapshot == null) {
                Text(if (scanning) "Scanning storageÃ¢ÂÂ¦" else "Inventory is not available yet.")
            } else {
                LazyColumn(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    items(snapshot.roots, key = { it.id }) { root ->
                        Card(
                            Modifier.fillMaxWidth().clickable(
                                enabled = root.detail.startsWith("Accessible")
                            ) { loadFileDirectory(root, "") }
                        ) {
                            Column(
                                Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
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
                    if (grantedTrees.isNotEmpty()) {
                        item {
                            Text(
                                "Folders granted through Android picker",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        items(grantedTrees, key = { it.uri.toString() }) { tree ->
                            Card(
                                Modifier.fillMaxWidth().clickable {
                                    loadDocumentDirectory(tree, null, emptyList())
                                }
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(tree.label, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "User-granted folder ÃÂ· read-only",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
            MediaLibraryScreen(
                snapshot = snapshot,
                onRequestPermissions = onRequestPermissions
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = ::returnToLocations) { Text("All locations") }
                Button(onClick = ::navigateUp, enabled = listing?.canGoUp == true) {
                    Text("Up")
                }
                Button(
                    onClick = {
                        selectedRoot?.let { loadFileDirectory(it, fileRelativePath) }
                        selectedTree?.let {
                            loadDocumentDirectory(it, documentParentId, documentAncestors)
                        }
                    },
                    enabled = !listingLoading
                ) { Text("Reload") }
            }
            Text(
                listing?.pathLabel ?: "Opening folderÃ¢ÂÂ¦",
                style = MaterialTheme.typography.titleMedium
            )
            if (listingLoading) Text("Loading folder contentsÃ¢ÂÂ¦")
            listingError?.let {
                Text("Folder error: $it", color = MaterialTheme.colorScheme.error)
            }
            listing?.let { current ->
                Text(
                    "${current.totalCount} items" +
                        if (current.truncated) " ÃÂ· showing first 500" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (current.entries.isEmpty()) {
                    Text("This folder is empty or contains no items readable by Phone.")
                } else {
                    LazyColumn(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(current.entries, key = { it.id }) { entry ->
                            Card(
                                Modifier.fillMaxWidth().clickable {
                                    if (entry.isDirectory) openEntry(entry) else openFile(entry)
                                }
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            (if (entry.isDirectory) "Ã°ÂÂÂ " else "Ã°ÂÂÂ ") + entry.name,
                                            fontWeight = if (entry.isDirectory) {
                                                FontWeight.SemiBold
                                            } else FontWeight.Normal
                                        )
                                        Text(
                                            if (entry.isDirectory) "Folder" else entry.mimeType ?: "File",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (!entry.isDirectory && entry.sizeBytes != null) {
                                        Text(
                                            formatBytes(entry.sizeBytes),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        error?.let { Text("Inventory error: $it", color = MaterialTheme.colorScheme.error) }
        if (previewLoading || previewResult != null || previewError != null) {
            FilePreviewDialog(
                fileName = previewName,
                result = previewResult,
                loading = previewLoading,
                error = previewError,
                onDismiss = {
                    previewResult = null
                    previewError = null
                    previewLoading = false
                }
            )
        }
    }
}

private fun formatBytes(value: Long): String {
    if (value < 1024L) return "$value B"
    val units = listOf("KB", "MB", "GB", "TB")
    var amount = value.toDouble()
    var unit = "B"
    for (candidate in units) {
        amount /= 1024.0
        unit = candidate
        if (amount < 1024.0 || candidate == "TB") break
    }
    return String.format(java.util.Locale.ROOT, "%.1f %s", amount, unit)
}

@Composable
private fun ConnectionScreen(
    section: ConnectionSection,
    onSectionChange: (ConnectionSection) -> Unit
) {
    ConnectionPairingScreen(section, onSectionChange)
}

@Composable
private fun SecurityScreen(
    fullAccess: Boolean,
    updating: Boolean,
    error: String?,
    onFullAccessChange: (Boolean) -> Unit
) {
    var confirmEnable by remember { mutableStateOf(false) }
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
                        if (fullAccess) "Enabled â skips per-operation approval."
                        else "Disabled â every operation requires approval.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(enabled = !updating, checked = fullAccess, onCheckedChange = { enabled ->
                    if (enabled) confirmEnable = true else onFullAccessChange(false)
                })
            }
        }
        if (updating) Text("Updating access mode…", style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Text(
            "This setting only controls Phone approval prompts. It never grants Android OS permissions or SAF folder access.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (confirmEnable) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmEnable = false },
                title = { Text("Enable Izin Penuh?") },
                text = {
                    Text("Phone will run supported read-only requests without asking for each operation. Android permissions and granted folders are still required. You can turn this off at any time.")
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        confirmEnable = false
                        onFullAccessChange(true)
                    }) { Text("Enable") }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        confirmEnable = false
                    }) { Text("Cancel") }
                }
            )
        }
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
