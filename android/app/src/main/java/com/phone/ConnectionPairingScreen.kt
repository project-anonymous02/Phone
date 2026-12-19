package com.phone

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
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
    val displayedMcpEndpoint = if (paired && code.length == 20) "$MCP_ENDPOINT?pairing_code=$code" else MCP_ENDPOINT
    var code by rememberSaveable { mutableStateOf("") }
    var paired by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val credentials = withContext(Dispatchers.IO) { DeviceCredentialStore.read(context) }
        paired = credentials != null
        code = credentials?.mcpPairingCode.orEmpty()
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
                            else "This phone is not connected to the Phone bridge yet.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!paired) {
                            Text("Cara menyambungkan pairing code", style = MaterialTheme.typography.titleSmall)
                            Text("1. Hubungkan MCP Phone bridge memakai URL pada tab MCP URL.")
                            Text("2. Dari MCP yang sudah terhubung, jalankan tool phone_create_pairing_code.")
                            Text("3. Salin kode 20 karakter hexadecimal yang dikembalikan. Kode hanya berlaku 5 menit dan hanya bisa dipakai sekali.")
                            Text("4. Tempel kode ke kolom di bawah tanpa spasi, lalu tekan Pair device.")
                            Text("5. Jika berhasil, status berubah menjadi Paired dan inbox persetujuan akan muncul.")
                            Text("Pairing code menjadi kunci akses MCP setelah perangkat dipasangkan. Simpan URL MCP lengkap sebagai rahasia; siapa pun yang mendapat URL lengkap dapat mengakses perangkat.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            Text(
                                "MCP bisa disambungkan dengan Authentication: None. Permintaan baca file tetap harus disetujui langsung dari HP.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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
                                    code = ""
                                    paired = false
                                    message = "Device credentials cleared from this phone."
                                }
                            }) { Text("Unpair this device") }
                        }
                        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    }
                }
                Text(
                    "Device credential dibuat otomatis di HP saat pairing, lalu disimpan terenkripsi memakai Android Keystore. Credential perangkat ini tidak perlu ditempel ke ChatGPT.",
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
                        Text(displayedMcpEndpoint, fontFamily = FontFamily.Monospace)
                        Button(onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Phone MCP endpoint", displayedMcpEndpoint))
                            Toast.makeText(context, "MCP URL disalin", Toast.LENGTH_SHORT).show()
                        }) { Text("Salin MCP URL") }
                        Text(
                            if (paired && code.length == 20) "URL ini sudah berisi pairing code. Masukkan sebagai server MCP Streamable HTTP dan pilih Authentication: None. Device token internal tetap hanya dipakai HP untuk komunikasi dengan bridge."
                            else "Hubungkan URL dasar ini terlebih dahulu, jalankan phone_create_pairing_code, masukkan kode ke Phone, lalu salin URL lengkap di sini setelah pairing. Di ChatGPT pilih Authentication: None.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            ConnectionSection.Log -> DeviceLogPanel(paired)
        }
    }
}
