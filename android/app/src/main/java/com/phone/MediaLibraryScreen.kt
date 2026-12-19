package com.phone

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.phone.storage.StorageSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

internal enum class MediaKind(val label: String) {
    Images("Photos"), Videos("Videos"), Audio("Audio")
}

private data class MediaItem(
    val id: Long,
    val name: String,
    val mimeType: String?,
    val sizeBytes: Long?,
    val modifiedAtMillis: Long?,
    val relativePath: String?,
    val uri: Uri
)

private data class MediaListing(
    val items: List<MediaItem> = emptyList(),
    val accessMessage: String,
    val error: String? = null,
    val truncated: Boolean = false
)

@Composable
internal fun MediaLibraryScreen(
    snapshot: StorageSnapshot?,
    onRequestPermissions: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val browser = remember(context) { MediaStoreBrowser(context.applicationContext) }
    var kind by remember { mutableStateOf(MediaKind.Images) }
    var search by remember { mutableStateOf("") }
    var listing by remember { mutableStateOf<MediaListing?>(null) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(kind, search, snapshot?.scannedAtMillis) {
        loading = true
        listing = withContext(Dispatchers.IO) { browser.list(kind, search.trim()) }
        loading = false
    }

    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Shared media", fontWeight = FontWeight.SemiBold)
            Text(
                "Read-only MediaStore view. Android only returns items this app is currently allowed to see.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MediaKind.entries.forEach { option ->
                    FilterChip(
                        selected = kind == option,
                        onClick = { kind = option },
                        label = { Text(option.label) }
                    )
                }
            }
            OutlinedTextField(
                value = search,
                onValueChange = { search = it.take(120) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Search file name") }
            )
            val current = listing
            when {
                loading -> CircularProgressIndicator()
                current == null -> Text("Loading media…")
                current.error != null -> Text(
                    current.error,
                    color = MaterialTheme.colorScheme.error
                )
                current.accessMessage.isNotEmpty() -> {
                    Text(current.accessMessage, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Grant the required Android media permission to browse this category.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    androidx.compose.material3.Button(onClick = onRequestPermissions) {
                        Text("Request media access")
                    }
                }
                current.items.isEmpty() -> Text("No accessible media matched this search.")
                else -> {
                    Text(
                        "${current.items.size} items${if (current.truncated) " · showing first 100" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        items(current.items, key = { "${kind.name}:${it.id}" }) { item ->
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(item.name, fontWeight = FontWeight.Medium)
                                Text(
                                    listOfNotNull(
                                        item.mimeType,
                                        item.sizeBytes?.let(::formatMediaBytes),
                                        item.modifiedAtMillis?.let {
                                            DateFormat.getDateTimeInstance().format(Date(it))
                                        }
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                item.relativePath?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private class MediaStoreBrowser(private val context: Context) {
    fun list(kind: MediaKind, search: String): MediaListing {
        val access = MediaAccessPolicy.canRead(kind, Build.VERSION.SDK_INT) { permission ->
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }
        if (!access) return MediaListing(accessMessage = "Permission not granted for ${kind.label.lowercase()}.")

        return try {
            val collection = when (kind) {
                MediaKind.Images -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                MediaKind.Videos -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                MediaKind.Audio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
            val projection = buildList {
                add(BaseColumns._ID)
                add(MediaStore.MediaColumns.DISPLAY_NAME)
                add(MediaStore.MediaColumns.MIME_TYPE)
                add(MediaStore.MediaColumns.SIZE)
                add(MediaStore.MediaColumns.DATE_MODIFIED)
                if (Build.VERSION.SDK_INT >= 29) add(MediaStore.MediaColumns.RELATIVE_PATH)
            }.toTypedArray()
            val selection = if (search.isBlank()) null else "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
            val args = if (search.isBlank()) null else arrayOf("%$search%")
            val items = mutableListOf<MediaItem>()
            var truncated = false
            context.contentResolver.query(
                collection, projection, selection, args,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(BaseColumns._ID)
                val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val sizeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modifiedIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val pathIndex = if (Build.VERSION.SDK_INT >= 29) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                } else -1
                while (cursor.moveToNext()) {
                    if (items.size == MAX_ITEMS) {
                        truncated = true
                        break
                    }
                    val id = cursor.getLong(idIndex)
                    val modified = if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) {
                        cursor.getLong(modifiedIndex) * 1000L
                    } else null
                    items += MediaItem(
                        id = id,
                        name = cursor.getString(nameIndex) ?: "Unnamed media",
                        mimeType = if (mimeIndex >= 0) cursor.getString(mimeIndex) else null,
                        sizeBytes = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null,
                        modifiedAtMillis = modified,
                        relativePath = if (pathIndex >= 0) cursor.getString(pathIndex) else null,
                        uri = ContentUris.withAppendedId(collection, id)
                    )
                }
            } ?: return MediaListing(error = "Media provider did not return a query cursor.", accessMessage = "")
            MediaListing(items = items, accessMessage = "", truncated = truncated)
        } catch (security: SecurityException) {
            MediaListing(error = "Media access changed or was revoked. Refresh permissions and try again.", accessMessage = "")
        } catch (failure: Exception) {
            MediaListing(error = failure.message ?: "Unable to query media provider.", accessMessage = "")
        }
    }

    companion object { private const val MAX_ITEMS = 100 }
}

internal object MediaAccessPolicy {
    fun canRead(kind: MediaKind, sdk: Int, granted: (String) -> Boolean): Boolean {
        if (sdk <= 32) return granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        val fullPermission = when (kind) {
            MediaKind.Images -> Manifest.permission.READ_MEDIA_IMAGES
            MediaKind.Videos -> Manifest.permission.READ_MEDIA_VIDEO
            MediaKind.Audio -> Manifest.permission.READ_MEDIA_AUDIO
        }
        if (granted(fullPermission)) return true
        return sdk >= 34 && kind != MediaKind.Audio &&
            granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    }
}

private fun formatMediaBytes(value: Long): String {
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
