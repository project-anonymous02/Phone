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
                            Text("Keamanan: MCP tanpa login bisa dipanggil siapa pun yang mengetahui URL. Jangan setujui permintaan yang tidak lu kenal. Jika ditolak, data file tidak dikirim.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            Text(
                                "MCP memakai Authentication: None. Siapa pun yang mengetahui URL dapat mengirim permintaan. Saat Izin Penuh aktif, permintaan langsung dijalankan tanpa konfirmasi per operasi.",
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
                        Text(BridgeEndpoints.MCP_ENDPOINT, fontFamily = FontFamily.Monospace)
                        Button(onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Phone MCP endpoint", BridgeEndpoints.MCP_ENDPOINT))
                            Toast.makeText(context, "MCP URL disalin", Toast.LENGTH_SHORT).show()
                        }) { Text("Salin MCP URL") }
                        Text(
                            "Masukkan URL ini sebagai server MCP Streamable HTTP dan pilih Authentication: None. Device token dibuat otomatis saat pairing dan hanya dipakai HP untuk berkomunikasi dengan bridge. Perhatian: Izin Penuh melewati persetujuan per operasi, jadi jangan bagikan URL MCP kepada orang yang tidak dipercaya.",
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
