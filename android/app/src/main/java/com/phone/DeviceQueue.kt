package com.phone

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.phone.storage.StorageBrowser
import com.phone.storage.StorageDiscovery
import com.phone.storage.StorageFileReader
import com.phone.storage.StorageInventory
import com.phone.storage.StorageRoot
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

private const val FULL_ACCESS_SYNC_KEY = "full_access_sync_pending"
private const val FULL_ACCESS_WORK_NAME = "phone-device-full-access"
private const val POLL_WORK_NAME = "phone-device-poll"
private const val ACTION_WORK_NAME = "phone-device-action-queue"
private const val ACTION_ID_KEY = "request_id"
private const val ACTION_APPROVED_KEY = "approved"
private const val ACTION_WORK_TAG = "phone-device-action"

internal object SecurityPreferences {
    private const val PREFS = "phone_security_preferences"
    private const val FULL_ACCESS = "full_access_enabled"

    fun isFullAccessEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(FULL_ACCESS, false)

    fun setFullAccessEnabled(context: Context, enabled: Boolean) {
        check(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(FULL_ACCESS, enabled)
            .putBoolean(FULL_ACCESS_SYNC_KEY, true)
            .commit()) {
            "Unable to persist the full-access setting."
        }
        DeviceQueueScheduler.syncFullAccess(context, enabled)
        if (enabled) DeviceQueueScheduler.approvePendingRequests(context)
    }

    fun isFullAccessSyncPending(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(FULL_ACCESS_SYNC_KEY, false)

    fun syncFromServer(context: Context, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(FULL_ACCESS_SYNC_KEY, false)) {
            prefs.edit().putBoolean(FULL_ACCESS, enabled).apply()
        }
    }

    fun markFullAccessSynced(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(FULL_ACCESS, enabled)
            .putBoolean(FULL_ACCESS_SYNC_KEY, false)
            .commit()
    }
}

internal object ApprovalStore {
    private const val PREFS = "phone_pending_approvals"
    private const val KEY = "requests"
    private const val MAX_PENDING = 50

    @Synchronized
    fun save(context: Context, job: JSONObject, locallyApproved: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = readArray(prefs.getString(KEY, null))
        val id = job.optString("id")
        require(id.isNotBlank()) { "Request identifier is missing." }
        val updated = JSONObject(job.toString()).put("localApproved", locallyApproved)
        val index = (0 until items.length()).firstOrNull {
            items.optJSONObject(it)?.optString("id") == id
        }
        if (index != null) items.put(index, updated)
        else {
            require(items.length() < MAX_PENDING) { "The approval inbox is full." }
            items.put(updated)
        }
        check(prefs.edit().putString(KEY, items.toString()).commit()) {
            "Unable to save the pending request."
        }
    }

    @Synchronized
    fun get(context: Context, requestId: String): JSONObject? {
        val items = readArray(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null))
        return (0 until items.length()).mapNotNull { items.optJSONObject(it) }
            .firstOrNull { it.optString("id") == requestId }
            ?.let { JSONObject(it.toString()) }
    }

    @Synchronized
    fun pendingForApproval(context: Context): List<JSONObject> {
        val items = readArray(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null))
        return (0 until items.length()).mapNotNull { items.optJSONObject(it) }
            .filterNot { it.optBoolean("localApproved", false) || it.optBoolean("localDenied", false) }
            .map { JSONObject(it.toString()) }
    }

    @Synchronized
    fun decidedActionsToResume(context: Context): List<Pair<String, Boolean>> {
        val items = readArray(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null))
        return (0 until items.length()).mapNotNull { items.optJSONObject(it) }
            .filter { it.optBoolean("localApproved", false) || it.optBoolean("localDenied", false) }
            .map { it.optString("id") to it.optBoolean("localApproved", false) }
            .filter { it.first.isNotBlank() }
    }

    @Synchronized
    fun markDecision(context: Context, requestId: String, approved: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = readArray(prefs.getString(KEY, null))
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            if (item.optString("id") == requestId) {
                item.put("localApproved", approved)
                item.put("localDenied", !approved)
                check(prefs.edit().putString(KEY, items.toString()).commit()) {
                    "Unable to save the approval decision."
                }
                return
            }
        }
    }

    @Synchronized
    fun remove(context: Context, requestId: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = readArray(prefs.getString(KEY, null))
        val kept = JSONArray()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            if (item.optString("id") != requestId) kept.put(item)
        }
        prefs.edit().putString(KEY, kept.toString()).commit()
    }

    @Synchronized
    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY).commit()
    }

    private fun readArray(raw: String?): JSONArray = runCatching {
        if (raw.isNullOrBlank()) JSONArray() else JSONArray(raw)
    }.getOrDefault(JSONArray())
}

internal object DeviceQueuePolicy {
    fun nextPollDelaySeconds(hasQueuedJob: Boolean): Long = if (hasQueuedJob) 1L else 15L
}

internal object DeviceQueueScheduler {
    fun schedule(context: Context) {
        if (DeviceCredentialStore.read(context) == null) return
        if (SecurityPreferences.isFullAccessSyncPending(context)) {
            syncFullAccess(context, SecurityPreferences.isFullAccessEnabled(context))
        }
        enqueuePoll(context, 10, ExistingWorkPolicy.KEEP)
    }

    fun syncFullAccess(context: Context, enabled: Boolean) {
        if (DeviceCredentialStore.read(context) == null) return
        val request = OneTimeWorkRequestBuilder<DeviceSettingsWorker>()
            .setInputData(workDataOf("full_access_enabled" to enabled))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            FULL_ACCESS_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun scheduleNext(context: Context, hasQueuedJob: Boolean) {
        if (DeviceCredentialStore.read(context) == null) return
        // Drain an active queue quickly, but keep idle polling conservative.
        enqueuePoll(context, DeviceQueuePolicy.nextPollDelaySeconds(hasQueuedJob), ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    fun cancel(context: Context) {
        val manager = WorkManager.getInstance(context.applicationContext)
        manager.cancelUniqueWork(POLL_WORK_NAME)
        manager.cancelUniqueWork(FULL_ACCESS_WORK_NAME)
        manager.cancelAllWorkByTag(ACTION_WORK_TAG)
        ApprovalStore.clear(context)
    }

    fun enqueueAction(context: Context, requestId: String, approved: Boolean) {
        val request = OneTimeWorkRequestBuilder<DeviceActionWorker>()
            .setInputData(workDataOf(ACTION_ID_KEY to requestId, ACTION_APPROVED_KEY to approved))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .addTag(ACTION_WORK_TAG)
            .build()
        // A single unique chain prevents two device operations from mutating
        // local state concurrently when several MCP requests arrive together.
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            ACTION_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }

    fun resumeDecidedActions(context: Context) {
        ApprovalStore.decidedActionsToResume(context).forEach { (id, approved) ->
            enqueueAction(context, id, approved)
        }
    }

    fun approvePendingRequests(context: Context) {
        if (!SecurityPreferences.isFullAccessEnabled(context)) return
        ApprovalStore.pendingForApproval(context).forEach { job ->
            val requestId = job.optString("id")
            if (requestId.isNotBlank()) {
                ApprovalStore.markDecision(context, requestId, approved = true)
                enqueueAction(context, requestId, approved = true)
            }
        }
    }

    private fun enqueuePoll(context: Context, delaySeconds: Long, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<DevicePollWorker>()
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            POLL_WORK_NAME, policy, request
        )
    }
}

private class DeviceUnauthorizedException : IOException("The paired device credential was rejected.")
private class DeviceConflictException : IOException("The request is no longer active.")

internal object DeviceApi {
    fun post(path: String, credentials: DeviceCredentials, body: JSONObject): JSONObject {
        val connection = (URL(BridgeEndpoints.DEVICE_API_BASE + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = false
            doOutput = true
            setRequestProperty("Authorization", "Bearer ${credentials.token}")
            setRequestProperty("X-Phone-Device-Id", credentials.deviceId)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-store")
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status == 401) throw DeviceUnauthorizedException()
            if (status == 409) throw DeviceConflictException()
            if (status !in 200..299) throw IOException("Device bridge returned HTTP $status.")
            return if (response.isBlank()) JSONObject() else JSONObject(response)
        } finally {
            connection.disconnect()
        }
    }
}

class DevicePollWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val credentials = DeviceCredentialStore.read(applicationContext) ?: return Result.success()
        if (SecurityPreferences.isFullAccessSyncPending(applicationContext)) {
            // Do not fetch work under the old server policy while a newer setting is being synced.
            return Result.retry()
        }
        DeviceQueueScheduler.resumeDecidedActions(applicationContext)
        return try {
            val response = DeviceApi.post("/poll", credentials, JSONObject())
            if (response.has("fullAccessEnabled")) {
                SecurityPreferences.syncFromServer(
                    applicationContext,
                    response.optBoolean("fullAccessEnabled", false)
                )
            }
            val job = response.optJSONObject("job")
            if (job != null) {
                val requestId = job.optString("id")
                if (requestId.isBlank()) throw IOException("The bridge returned a request without an ID.")
                val fullAccess = SecurityPreferences.isFullAccessEnabled(applicationContext)
                val authenticatedProvider = job.optBoolean("authenticatedProvider", false)
                val serverRequiresApproval = if (job.has("approval_required")) {
                    job.optBoolean("approval_required", true)
                } else null
                val requiresApproval = DeviceSecurityPolicy.requiresApproval(
                    serverRequiresApproval,
                    fullAccess,
                    authenticatedProvider
                )
                ApprovalStore.save(applicationContext, job, locallyApproved = !requiresApproval)
                try {
                    val nextState = if (requiresApproval) "awaiting_approval" else "executing"
                    val acknowledgement = DeviceApi.post(
                        "/ack", credentials,
                        JSONObject().put("requestId", requestId).put("state", nextState)
                    )
                    if (!acknowledgement.optBoolean("accepted", false)) {
                        ApprovalStore.remove(applicationContext, requestId)
                    } else if (!requiresApproval) {
                        DeviceQueueScheduler.enqueueAction(applicationContext, requestId, approved = true)
                    }
                } catch (conflict: DeviceConflictException) {
                    ApprovalStore.remove(applicationContext, requestId)
                }
            }
            DeviceQueueScheduler.scheduleNext(applicationContext, hasQueuedJob = job != null)
            Result.success()
        } catch (_: DeviceUnauthorizedException) {
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

class DeviceSettingsWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val enabled = inputData.getBoolean("full_access_enabled", false)
        val credentials = DeviceCredentialStore.read(applicationContext) ?: return Result.failure()
        return try {
            val response = DeviceApi.post(
                "/settings",
                credentials,
                JSONObject().put("fullAccessEnabled", enabled)
            )
            if (!response.optBoolean("updated", false) ||
                !response.has("fullAccessEnabled") ||
                response.optBoolean("fullAccessEnabled") != enabled
            ) return Result.retry()
            SecurityPreferences.markFullAccessSynced(applicationContext, enabled)
            Result.success()
        } catch (_: DeviceUnauthorizedException) {
            Result.failure()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

class DeviceActionWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val requestId = inputData.getString(ACTION_ID_KEY) ?: return Result.failure()
        val approved = inputData.getBoolean(ACTION_APPROVED_KEY, false)
        val credentials = DeviceCredentialStore.read(applicationContext) ?: return Result.failure()
        val job = ApprovalStore.get(applicationContext, requestId) ?: return Result.success()
        return try {
            if (!approved) {
                DeviceApi.post(
                    "/result", credentials,
                    JSONObject().put("requestId", requestId).put("state", "denied")
                        .put("result", JSONObject().put("message", "Denied by the device user."))
                )
            } else {
                DeviceApi.post(
                    "/ack", credentials,
                    JSONObject().put("requestId", requestId).put("state", "executing")
                )
                val result = try {
                    DeviceOperationRunner.execute(applicationContext, job)
                } catch (error: Exception) {
                    DeviceApi.post(
                        "/result", credentials,
                        JSONObject().put("requestId", requestId).put("state", "failed")
                            .put("error", (error.message ?: "Operation failed").take(400))
                    )
                    ApprovalStore.remove(applicationContext, requestId)
                    return Result.success()
                }
                DeviceApi.post(
                    "/result", credentials,
                    JSONObject().put("requestId", requestId).put("state", "completed").put("result", result)
                )
            }
            ApprovalStore.remove(applicationContext, requestId)
            Result.success()
        } catch (_: DeviceConflictException) {
            ApprovalStore.remove(applicationContext, requestId)
            Result.success()
        } catch (_: DeviceUnauthorizedException) {
            Result.failure()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

private object DeviceOperationRunner {
    fun execute(context: Context, job: JSONObject): JSONObject {
        val tool = job.optString("tool_name")
        if (!DeviceSecurityPolicy.supportsOperation(tool)) {
            throw IllegalArgumentException("This operation is not supported by the installed app.")
        }
        val args = job.optJSONObject("arguments") ?: JSONObject()
        if (tool == "phone_multi_execution") {
            val operations = args.getJSONArray("operations")
            require(operations.length() in 1..5) { "A batch must contain 1 to 5 operations." }
            val stopOnError = args.optBoolean("stopOnError", true)
            val results = JSONArray()
            var completed = 0
            var failed = false
            var resultLimitReached = false
            var totalResultBytes = 0L
            for (index in 0 until operations.length()) {
                val item = operations.getJSONObject(index)
                val childTool = item.getString("tool")
                require(childTool != "phone_multi_execution") { "Nested batches are not supported." }
                val childArgs = item.optJSONObject("arguments") ?: JSONObject()
                try {
                    val childResult = execute(context, JSONObject().put("tool_name", childTool).put("arguments", childArgs))
                    val resultBytes = childResult.toString().toByteArray(Charsets.UTF_8).size.toLong()
                    if (totalResultBytes + resultBytes > 1_200_000L) {
                        completed++
                        resultLimitReached = true
                        results.put(JSONObject().put("tool", childTool).put("success", true)
                            .put("resultOmitted", true).put("resultSizeBytes", resultBytes)
                            .put("message", "Operation completed, but its result exceeded the batch response budget; remaining operations were not run."))
                        break
                    }
                    totalResultBytes += resultBytes
                    results.put(JSONObject().put("tool", childTool).put("success", true).put("result", childResult))
                    completed++
                } catch (error: Exception) {
                    failed = true
                    results.put(JSONObject().put("tool", childTool).put("success", false)
                        .put("error", error.message ?: "Operation failed."))
                    if (stopOnError) break
                }
            }
            return JSONObject().put("success", !failed).put("resultLimitReached", resultLimitReached)
                .put("completedOperations", completed).put("requestedOperations", operations.length())
                .put("results", results)
        }
        if (tool in setOf("phone_storage_info", "phone_battery", "phone_network_info", "phone_app_list", "phone_device_info", "phone_media_list", "phone_recent_files", "phone_screen_info", "phone_system_info")) {
            return DeviceInfoOperations.execute(context, tool, args)
        }
        if (tool in setOf("phone_get_permissions", "phone_connection_info", "phone_performance_info", "phone_directory_changes")) {
            val root = if (tool == "phone_directory_changes") resolveRoot(context, args.getString("rootId")) else null
            return DeviceDiagnosticsOperations.execute(context, tool, args, root)
        }
        if (tool in setOf("phone_validate_json", "phone_patch_json", "phone_compress_files", "phone_extract_archive")) {
            val root = resolveRoot(context, args.getString("rootId"))
            return com.phone.storage.StorageArchiveJsonOperations.execute(root, tool, args)
        }
        if (tool == "phone_read_file_range") return readFile(context, args)
        if (tool == "phone_file_preview") {
            val root = resolveRoot(context, args.getString("rootId"))
            return com.phone.storage.StorageFileOperations.execute(root, tool, args)
        }
        if (tool == "phone_batch_stat") {
            val root = resolveRoot(context, args.getString("rootId"))
            val discovery = StorageDiscovery(context)
            val results = JSONArray()
            val paths = args.getJSONArray("paths")
            for (index in 0 until paths.length()) {
                val path = paths.getString(index)
                try {
                    val metadata = discovery.statAppFile(root, path)
                    results.put(JSONObject().put("path", path).put("success", true)
                        .put("name", metadata.name).put("isDirectory", metadata.isDirectory)
                        .put("sizeBytes", metadata.sizeBytes ?: JSONObject.NULL)
                        .put("modifiedAtMillis", metadata.modifiedAtMillis ?: JSONObject.NULL)
                        .put("mimeType", metadata.mimeType ?: JSONObject.NULL))
                } catch (_: Exception) {
                    results.put(JSONObject().put("path", path).put("success", false).put("error", "Unable to read metadata for this path."))
                }
            }
            return JSONObject().put("results", results).put("count", results.length())
        }
        if (tool == "phone_folder_size" || tool == "phone_generate_directory_tree") {
            val root = resolveRoot(context, args.getString("rootId"))
            return com.phone.storage.StorageDirectoryOperations.execute(root, tool, args)
        }
        if (tool in setOf("phone_file_exists", "phone_file_hash", "phone_compare_files", "phone_edit_file", "phone_replace_text", "phone_insert_text")) {
            val root = resolveRoot(context, args.getString("rootId"))
            return com.phone.storage.StorageFileOperations.execute(root, tool, args)
        }
        if (tool in setOf("phone_write_file", "phone_append_file", "phone_create_directory", "phone_copy_file", "phone_rename_file", "phone_move_file")) {
            val root = resolveRoot(context, args.getString("rootId"))
            val writer = com.phone.storage.StorageFileWriter()
            val file = when (tool) {
                "phone_write_file" -> writer.write(root, args.getString("relativePath"), args.getString("contentBase64"), args.optBoolean("overwrite", false))
                "phone_append_file" -> writer.append(root, args.getString("relativePath"), args.getString("contentBase64"))
                "phone_create_directory" -> writer.createDirectory(root, args.getString("relativePath"))
                "phone_copy_file" -> writer.copy(root, args.getString("sourcePath"), args.getString("targetPath"), args.optBoolean("overwrite", false))
                "phone_move_file" -> writer.move(root, args.getString("sourcePath"), args.getString("targetPath"))
                else -> writer.rename(root, args.getString("sourcePath"), args.getString("targetPath"))
            }
            return JSONObject().put("success", true).put("path", file.relativeTo(java.io.File(root.location)).invariantSeparatorsPath)
                .put("isDirectory", file.isDirectory).put("sizeBytes", if (file.isFile) file.length() else JSONObject.NULL)
        }
        return when (tool) {
            "phone_status" -> JSONObject()
                .put("deviceId", DeviceCredentialStore.read(context)?.deviceId)
                .put("manufacturer", Build.MANUFACTURER)
                .put("model", Build.MODEL)
                .put("androidSdk", Build.VERSION.SDK_INT)
                .put("appPackage", context.packageName)
                .put("capturedAt", System.currentTimeMillis())
            "phone_list" -> listDirectory(context, args)
            "phone_stat" -> statItem(context, args)
            "phone_search" -> searchFiles(context, args)
            "phone_read" -> readFile(context, args)
            else -> throw IllegalArgumentException("This operation is not supported by the installed app.")
        }
    }

    private fun listDirectory(context: Context, args: JSONObject): JSONObject {
        val browser = StorageBrowser(context)
        val listing = if (args.has("rootId")) {
            val root = resolveRoot(context, args.getString("rootId"))
            browser.listFileDirectory(root, args.optString("relativePath", ""))
        } else {
            val tree = resolveTree(context, args.getString("treeId"))
            browser.listDocumentTree(tree, args.optString("documentId").takeIf { it.isNotBlank() })
        }
        return JSONObject().put("title", listing.title).put("path", listing.pathLabel)
            .put("totalCount", listing.totalCount).put("truncated", listing.truncated)
            .put("entries", JSONArray().apply { listing.entries.forEach { put(entryJson(it)) } })
    }

    private fun statItem(context: Context, args: JSONObject): JSONObject {
        val discovery = StorageDiscovery(context)
        val metadata = if (args.has("rootId")) {
            discovery.statAppFile(resolveRoot(context, args.getString("rootId")), args.optString("relativePath", ""))
        } else {
            discovery.statDocument(resolveTree(context, args.getString("treeId")), args.getString("documentId"))
        }
        return JSONObject().put("name", metadata.name).put("isDirectory", metadata.isDirectory)
            .put("sizeBytes", metadata.sizeBytes ?: JSONObject.NULL)
            .put("modifiedAtMillis", metadata.modifiedAtMillis ?: JSONObject.NULL)
            .put("mimeType", metadata.mimeType ?: JSONObject.NULL)
            .put("source", metadata.source.name)
            .put("relativePath", metadata.relativePath ?: JSONObject.NULL)
            .put("documentId", metadata.documentId ?: JSONObject.NULL)
    }

    private fun searchFiles(context: Context, args: JSONObject): JSONObject {
        val discovery = StorageDiscovery(context)
        val query = args.getString("query")
        val depth = args.optInt("maxDepth", 5).also { require(it in 0..12) }
        val limit = args.optInt("maxResults", 100).also { require(it in 1..200) }
        val entries = if (args.has("rootId")) {
            discovery.searchAppFiles(resolveRoot(context, args.getString("rootId")), query, depth, limit)
        } else {
            discovery.searchDocumentTree(resolveTree(context, args.getString("treeId")), query, depth, limit)
        }
        return JSONObject().put("query", query).put("count", entries.size)
            .put("entries", JSONArray().apply { entries.forEach { put(entryJson(it)) } })
    }

    private fun readFile(context: Context, args: JSONObject): JSONObject {
        val reader = StorageFileReader(context)
        val offset = args.optLong("offset", 0L)
        val length = args.optInt("length", 65_536).also { require(it in 1..1_048_576) }
        val read = if (args.has("rootId")) {
            reader.readAppFile(resolveRoot(context, args.getString("rootId")),
                args.getString("relativePath"), offset, length)
        } else {
            reader.readDocument(resolveTree(context, args.getString("treeId")).uri,
                args.getString("documentId"), offset, length)
        }
        return JSONObject().put("encoding", "base64")
            .put("dataBase64", Base64.encodeToString(read.bytes, Base64.NO_WRAP))
            .put("offset", read.offset).put("bytesRead", read.bytes.size)
            .put("requestedBytes", read.requestedBytes).put("truncated", read.truncated)
            .put("mimeType", read.mimeType ?: JSONObject.NULL)
            .put("sizeBytes", read.sizeBytes ?: JSONObject.NULL)
    }

    private fun resolveRoot(context: Context, rootId: String): StorageRoot =
        StorageInventory(context).scan().roots.firstOrNull { it.id == rootId }
            ?: throw SecurityException("The requested storage root is not available to this app.")

    private fun resolveTree(context: Context, treeId: String): com.phone.storage.GrantedDocumentTree {
        val uri = Uri.parse(treeId)
        val hasGrant = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        if (!hasGrant) throw SecurityException("The selected folder is not currently granted to this app.")
        return StorageBrowser(context).describeDocumentTree(uri)
    }

    private fun entryJson(entry: com.phone.storage.StorageEntry): JSONObject =
        JSONObject().put("id", entry.id).put("name", entry.name)
            .put("isDirectory", entry.isDirectory).put("source", entry.source.name)
            .put("relativePath", entry.relativePath ?: JSONObject.NULL)
            .put("documentId", entry.documentId ?: JSONObject.NULL)
            .put("mimeType", entry.mimeType ?: JSONObject.NULL)
            .put("sizeBytes", entry.sizeBytes ?: JSONObject.NULL)
            .put("modifiedAtMillis", entry.modifiedAtMillis ?: JSONObject.NULL)
}
