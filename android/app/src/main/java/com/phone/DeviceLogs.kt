package com.phone

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

internal suspend fun fetchDeviceLogs(context: Context): List<JSONObject> {
    val credentials = DeviceCredentialStore.read(context)
        ?: throw IOException("Pair this phone to view its activity log.")
    val response = withContext(Dispatchers.IO) {
        DeviceApi.post("/logs", credentials, JSONObject().put("limit", 50))
    }
    val items: JSONArray = response.optJSONArray("logs") ?: JSONArray()
    return (0 until items.length()).mapNotNull { index ->
        items.optJSONObject(index)?.let { JSONObject(it.toString()) }
    }
}
