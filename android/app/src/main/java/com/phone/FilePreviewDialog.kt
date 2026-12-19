package com.phone

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.phone.storage.StorageReadResult
import java.nio.charset.StandardCharsets
import java.util.Locale

@Composable
internal fun FilePreviewDialog(
    fileName: String,
    result: StorageReadResult?,
    loading: Boolean,
    error: String?,
    onDismiss: () -> Unit
) {
    val extension = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val textExtensions = setOf(
        "txt", "md", "markdown", "json", "xml", "csv", "log", "kt", "java",
        "js", "ts", "html", "css", "yaml", "yml", "toml", "ini", "properties",
        "gradle", "sh", "py", "sql"
    )
    val bytes = result?.bytes
    val looksText = result?.mimeType?.startsWith("text/", ignoreCase = true) == true ||
        extension in textExtensions
    val textContent = if (bytes != null && looksText && bytes.none { it == 0.toByte() }) {
        String(bytes, StandardCharsets.UTF_8)
    } else null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(fileName) },
        text = {
            when {
                loading -> CircularProgressIndicator()
                error != null -> Text(error, color = MaterialTheme.colorScheme.error)
                result == null -> Text("No file content available.")
                textContent != null -> Column(
                    Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())
                ) {
                    Text(
                        textContent.ifEmpty { "(Empty file)" },
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (result.truncated) {
                        Text(
                            "Preview limited to ${result.requestedBytes} bytes. Use a range read for more.",
                            modifier = Modifier.padding(top = 8.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                else -> Text(
                    "Binary file · ${result.bytes.size} bytes loaded" +
                        (result.sizeBytes?.let { " · ${it} bytes total" } ?: "") +
                        "\nBinary content is not rendered in the text preview."
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
