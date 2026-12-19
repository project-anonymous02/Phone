package com.phone

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.os.Process
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.phone.storage.SafePathResolver
import com.phone.storage.StorageRoot
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.ArrayDeque

/** Bounded device diagnostics; directory monitoring stores metadata snapshots only. */
internal object DeviceDiagnosticsOperations {
    fun execute(context: Context, tool: String, args: JSONObject, root: StorageRoot? = null): JSONObject = when (tool) {
        "phone_get_permissions" -> permissions(context)
        "phone_connection_info" -> connection(context)
        "phone_performance_info" -> performance(context)
        "phone_directory_changes" -> directoryChanges(context, requireNotNull(root), args)
        else -> throw IllegalArgumentException("Unsupported diagnostics operation.")
    }

    private fun permissions(context: Context): JSONObject {
        fun granted(permission: String): Boolean = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        val media = JSONObject()
        if (Build.VERSION.SDK_INT >= 33) {
            media.put("images", granted(Manifest.permission.READ_MEDIA_IMAGES))
                .put("videos", granted(Manifest.permission.READ_MEDIA_VIDEO))
                .put("audio", granted(Manifest.permission.READ_MEDIA_AUDIO))
            if (Build.VERSION.SDK_INT >= 34) media.put("selectedVisualMedia", granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
        } else {
            media.put("legacyExternalStorageRead", granted(Manifest.permission.READ_EXTERNAL_STORAGE))
        }
        val persisted = context.contentResolver.persistedUriPermissions
        val readGrants = persisted.count { it.isReadPermission }
        val writeGrants = persisted.count { it.isWritePermission }
        return JSONObject()
            .put("allFilesAccess", if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else JSONObject.NULL)
            .put("notifications", if (Build.VERSION.SDK_INT >= 33) granted(Manifest.permission.POST_NOTIFICATIONS) else true)
            .put("media", media)
            .put("safPersistedGrantCount", persisted.size)
            .put("safReadGrantCount", readGrants)
            .put("safWriteGrantCount", writeGrants)
            .put("capturedAtMillis", System.currentTimeMillis())
    }

    private fun connection(context: Context): JSONObject {
        val credentialsPresent = DeviceCredentialStore.read(context) != null
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
        val transports = JSONArray()
        if (capabilities != null) {
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transports.put("wifi")
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transports.put("cellular")
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transports.put("ethernet")
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transports.put("vpn")
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) transports.put("bluetooth")
        }
        return JSONObject().put("paired", credentialsPresent)
            .put("networkConnected", capabilities != null)
            .put("validatedInternet", capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ?: false)
            .put("metered", manager.isActiveNetworkMetered)
            .put("transports", transports).put("checkedAtMillis", System.currentTimeMillis())
    }

    private fun performance(context: Context): JSONObject {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val runtime = Runtime.getRuntime()
        val usedHeap = runtime.totalMemory() - runtime.freeMemory()
        return JSONObject().put("availableProcessors", runtime.availableProcessors())
            .put("uptimeMillis", SystemClock.uptimeMillis())
            .put("processCpuTimeMillis", Process.getElapsedCpuTime())
            .put("systemTotalRamBytes", memory.totalMem).put("systemAvailableRamBytes", memory.availMem)
            .put("systemLowMemory", memory.lowMemory)
            .put("appHeapUsedBytes", usedHeap).put("appHeapAllocatedBytes", runtime.totalMemory())
            .put("appHeapMaxBytes", runtime.maxMemory())
            .put("nativeHeapAllocatedBytes", Debug.getNativeHeapAllocatedSize())
            .put("capturedAtMillis", System.currentTimeMillis())
    }

    private fun directoryChanges(context: Context, root: StorageRoot, args: JSONObject): JSONObject {
        val base = File(root.location).canonicalFile
        val relative = args.optString("relativePath", "")
        val start = if (relative.isBlank()) base else SafePathResolver.resolve(base, relative)
        require(start.isDirectory && start.canRead()) { "Target must be a readable directory." }
        val maxDepth = args.optInt("maxDepth", 5)
        val maxEntries = args.optInt("maxEntries", 500)
        require(maxDepth in 0..8 && maxEntries in 1..500) { "Directory snapshot bounds are invalid." }
        val keyBytes = MessageDigest.getInstance("SHA-256").digest((root.id + "|" + relative).toByteArray())
        val key = "snapshot_" + keyBytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val prefs = context.getSharedPreferences("phone_directory_snapshots", Context.MODE_PRIVATE)
        val oldText = prefs.getString(key, null)
        val current = JSONObject()
        val queue = ArrayDeque<Node>()
        queue.add(Node(start, relative, 0))
        var visited = 0
        var truncated = false
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val stream = try { Files.newDirectoryStream(node.file.toPath()) } catch (_: Exception) { truncated = true; continue }
            try {
            for (childPath in stream) {
                if (visited >= maxEntries) { truncated = true; break }
                val child = childPath.toFile()
                if (runCatching { Files.isSymbolicLink(child.toPath()) }.getOrDefault(true)) continue
                val canonical = runCatching { child.canonicalFile }.getOrNull() ?: continue
                if (!SafePathResolver.isWithinRoot(base, canonical)) continue
                visited++
                val childPath = if (node.relative.isBlank()) child.name else "${node.relative}/${child.name}"
                current.put(childPath, JSONObject().put("directory", child.isDirectory)
                    .put("sizeBytes", if (child.isFile) child.length() else 0L)
                    .put("modifiedAtMillis", child.lastModified()))
                if (child.isDirectory) {
                    if (node.depth < maxDepth) queue.add(Node(child, childPath, node.depth + 1))
                    else truncated = true
                }
            }
            } finally { stream.close() }
            if (truncated && visited >= maxEntries) break
        }
        if (truncated) return JSONObject().put("baselineUpdated", false).put("truncated", true)
            .put("visitedEntries", visited).put("changes", JSONArray())
            .put("message", "Snapshot was incomplete; baseline was not changed to avoid false deletions.")
        if (oldText == null) {
            prefs.edit().putString(key, current.toString()).apply()
            return JSONObject().put("baselineCreated", true).put("baselineUpdated", true)
                .put("truncated", false).put("visitedEntries", visited).put("changes", JSONArray())
        }
        val old = runCatching { JSONObject(oldText) }.getOrDefault(JSONObject())
        val changes = JSONArray()
        val currentKeys = current.keys()
        while (currentKeys.hasNext()) {
            val path = currentKeys.next()
            val now = current.getJSONObject(path)
            if (!old.has(path)) {
                changes.put(JSONObject().put("path", path).put("change", "created"))
            } else {
                val before = old.optJSONObject(path) ?: JSONObject()
                if (before.optLong("sizeBytes", -1) != now.optLong("sizeBytes", -1) ||
                    before.optLong("modifiedAtMillis", -1) != now.optLong("modifiedAtMillis", -1) ||
                    before.optBoolean("directory") != now.optBoolean("directory")) {
                    changes.put(JSONObject().put("path", path).put("change", "modified"))
                }
            }
        }
        val oldKeys = old.keys()
        while (oldKeys.hasNext()) {
            val path = oldKeys.next()
            if (!current.has(path)) changes.put(JSONObject().put("path", path).put("change", "deleted"))
        }
        prefs.edit().putString(key, current.toString()).apply()
        return JSONObject().put("baselineCreated", false).put("baselineUpdated", true)
            .put("truncated", false).put("visitedEntries", visited).put("changes", changes)
            .put("changeCount", changes.length())
    }

    private data class Node(val file: File, val relative: String, val depth: Int)
}
