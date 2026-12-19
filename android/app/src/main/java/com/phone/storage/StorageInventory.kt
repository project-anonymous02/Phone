package com.phone.storage

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.io.File

/** Read-only inventory of app-owned directories and shared media exposed by MediaStore. */
data class StorageRoot(
    val id: String,
    val label: String,
    val location: String,
    val detail: String
)

data class StorageSnapshot(
    val roots: List<StorageRoot>,
    val images: Int?,
    val videos: Int?,
    val audio: Int?,
    val visualMediaAccess: String,
    val audioAccess: Boolean,
    val missingPermissions: List<String>,
    val scannedAtMillis: Long
)

class StorageInventory(private val context: Context) {
    fun scan(): StorageSnapshot {
        val roots = buildList {
            addRoot("internal_files", "App files", context.filesDir)
            addRoot("internal_cache", "App cache", context.cacheDir)
            context.getExternalFilesDirs(null).forEachIndexed { index, file ->
                if (file != null) {
                    addRoot("external_app_$index", "App external storage ${index + 1}", file)
                }
            }
            context.externalCacheDirs.forEachIndexed { index, file ->
                if (file != null) {
                    addRoot("external_cache_$index", "External cache ${index + 1}", file)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
                addRoot("shared_storage", "All shared storage", Environment.getExternalStorageDirectory())
            }
        }

        val legacyRead = hasLegacyReadPermission()
        val imagesFull = legacyRead || hasPermission(Manifest.permission.READ_MEDIA_IMAGES)
        val videosFull = legacyRead || hasPermission(Manifest.permission.READ_MEDIA_VIDEO)
        val selectedVisual = Build.VERSION.SDK_INT >= 34 &&
            hasPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        val audioGranted = legacyRead || hasPermission(Manifest.permission.READ_MEDIA_AUDIO)

        val images = if (imagesFull || selectedVisual) {
            count(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        } else null
        val videos = if (videosFull || selectedVisual) {
            count(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        } else null
        val audio = if (audioGranted) {
            count(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
        } else null

        val visualAccess = when {
            imagesFull && videosFull -> "Full access"
            selectedVisual -> "Selected photos/videos only"
            imagesFull || videosFull -> "Limited by media type"
            else -> "Not granted"
        }
        val missing = buildList {
            if (!imagesFull && !selectedVisual) add("Photos")
            if (!videosFull && !selectedVisual) add("Videos")
            if (!audioGranted) add("Audio")
        }

        return StorageSnapshot(
            roots = roots,
            images = images,
            videos = videos,
            audio = audio,
            visualMediaAccess = visualAccess,
            audioAccess = audioGranted,
            missingPermissions = missing,
            scannedAtMillis = System.currentTimeMillis()
        )
    }

    private fun MutableList<StorageRoot>.addRoot(id: String, label: String, file: File) {
        val canonical = runCatching { file.canonicalFile }.getOrNull() ?: file
        add(
            StorageRoot(
                id = id,
                label = label,
                location = canonical.absolutePath,
                detail = if (canonical.exists() && canonical.canRead()) {
                    "Accessible to this app"
                } else {
                    "Unavailable"
                }
            )
        )
    }

    private fun count(uri: android.net.Uri): Int? = runCatching {
        context.contentResolver.query(uri, arrayOf("_id"), null, null, null)?.use { it.count }
    }.getOrNull()

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasLegacyReadPermission(): Boolean =
        Build.VERSION.SDK_INT <= 32 &&
            hasPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
}
