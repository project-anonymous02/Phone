package com.phone

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.MediaStore
import android.util.DisplayMetrics
import com.phone.storage.StorageInventory
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.TimeZone

internal object DeviceInfoOperations {
    fun execute(context: Context, tool: String, args: JSONObject): JSONObject = when (tool) {
        "phone_storage_info" -> storage(context)
        "phone_battery" -> battery(context)
        "phone_network_info" -> network(context)
        "phone_app_list" -> apps(context, args.optInt("limit", 50).coerceIn(1, 100))
        "phone_device_info" -> device()
        "phone_media_list" -> media(context, args.optString("mediaType", "image"), args.optInt("limit", 50).coerceIn(1, 100))
        "phone_recent_files" -> recent(context, args.optInt("limit", 30).coerceIn(1, 100))
        "phone_screen_info" -> screen(context)
        "phone_system_info" -> system(context)
        else -> throw IllegalArgumentException("Unsupported device information operation.")
    }

    private fun storage(context: Context): JSONObject {
        val roots = StorageInventory(context).scan().roots
        val out = JSONArray()
        roots.forEach { root ->
            val stat = runCatching { StatFs(root.location) }.getOrNull()
            out.put(JSONObject().put("id", root.id).put("label", root.label)
                .put("availableBytes", stat?.availableBytes ?: JSONObject.NULL)
                .put("totalBytes", stat?.totalBytes ?: JSONObject.NULL))
        }
        return JSONObject().put("externalStorageMounted", Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED)
            .put("roots", out).put("rootCount", roots.size)
    }

    private fun battery(context: Context): JSONObject {
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val intent = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra("level", -1) ?: -1
        val scale = intent?.getIntExtra("scale", -1) ?: -1
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        return JSONObject().put("levelPercent", pct)
            .put("isCharging", manager.isCharging)
            .put("temperatureTenthsC", intent?.getIntExtra("temperature", -1) ?: -1)
            .put("plugged", intent?.getIntExtra("plugged", 0) ?: 0)
            .put("batteryStatus", intent?.getIntExtra("status", -1) ?: -1)
    }

    private fun network(context: Context): JSONObject {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val connected = caps != null
        val transports = JSONArray()
        if (caps != null) {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transports.put("wifi")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transports.put("cellular")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transports.put("ethernet")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) transports.put("bluetooth")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transports.put("vpn")
        }
        return JSONObject().put("connected", connected).put("validatedInternet", caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ?: false)
            .put("metered", cm.isActiveNetworkMetered).put("transports", transports)
    }

    @Suppress("DEPRECATION")
    private fun apps(context: Context, limit: Int): JSONObject {
        val pm = context.packageManager
        val items = pm.getInstalledApplications(0).asSequence()
            .filter { it.packageName != context.packageName }
            .sortedBy { runCatching { pm.getApplicationLabel(it).toString().lowercase(Locale.ROOT) }.getOrDefault(it.packageName) }
            .take(limit).map { info ->
                JSONObject().put("packageName", info.packageName)
                    .put("label", runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(info.packageName))
                    .put("enabled", info.enabled)
            }.toList()
        return JSONObject().put("count", items.size).put("limit", limit)
            .put("packageVisibility", "Android package-visibility rules apply")
            .put("apps", JSONArray(items))
    }

    private fun device() = JSONObject().put("manufacturer", Build.MANUFACTURER)
        .put("brand", Build.BRAND).put("model", Build.MODEL).put("device", Build.DEVICE)
        .put("product", Build.PRODUCT).put("hardware", Build.HARDWARE)
        .put("androidRelease", Build.VERSION.RELEASE).put("androidSdk", Build.VERSION.SDK_INT)
        .put("securityPatch", if (Build.VERSION.SDK_INT >= 23) Build.VERSION.SECURITY_PATCH else JSONObject.NULL)

    private fun media(context: Context, type: String, limit: Int): JSONObject {
        require(type in setOf("image", "video", "audio")) { "mediaType must be image, video, or audio." }
        val collection = when (type) {
            "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.MIME_TYPE)
        val rows = JSONArray()
        context.contentResolver.query(collection, projection, null, null, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { cursor ->
            val name = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val size = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val date = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
            val mime = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            var count = 0
            while (cursor.moveToNext() && count < limit) {
                rows.put(JSONObject().put("name", if (name >= 0) cursor.getString(name) else "")
                    .put("sizeBytes", if (size >= 0) cursor.getLong(size) else JSONObject.NULL)
                    .put("modifiedAtEpochSeconds", if (date >= 0) cursor.getLong(date) else JSONObject.NULL)
                    .put("mimeType", if (mime >= 0) cursor.getString(mime) else JSONObject.NULL))
                count++
            }
        }
        return JSONObject().put("mediaType", type).put("count", rows.length()).put("items", rows)
    }

    private fun recent(context: Context, limit: Int): JSONObject {
        val rows = JSONArray()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.MIME_TYPE)
        context.contentResolver.query(uri, projection, null, null, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { cursor ->
            val name = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val size = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val date = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
            val mime = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            var count = 0
            while (cursor.moveToNext() && count < limit) {
                rows.put(JSONObject().put("name", if (name >= 0) cursor.getString(name) else "")
                    .put("sizeBytes", if (size >= 0) cursor.getLong(size) else JSONObject.NULL)
                    .put("modifiedAtEpochSeconds", if (date >= 0) cursor.getLong(date) else JSONObject.NULL)
                    .put("mimeType", if (mime >= 0) cursor.getString(mime) else JSONObject.NULL))
                count++
            }
        }
        return JSONObject().put("count", rows.length()).put("items", rows)
    }

    @Suppress("DEPRECATION")
    private fun screen(context: Context): JSONObject {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(metrics)
        return JSONObject().put("widthPixels", metrics.widthPixels).put("heightPixels", metrics.heightPixels)
            .put("density", metrics.density).put("densityDpi", metrics.densityDpi)
            .put("scaledDensity", metrics.scaledDensity).put("rotation", wm.defaultDisplay.rotation)
    }

    private fun system(context: Context): JSONObject {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        return JSONObject().put("uptimeMillis", SystemClock.uptimeMillis())
            .put("totalRamBytes", memory.totalMem).put("availableRamBytes", memory.availMem)
            .put("lowMemory", memory.lowMemory).put("lowMemoryThresholdBytes", memory.threshold)
            .put("locale", Locale.getDefault().toLanguageTag()).put("timeZone", TimeZone.getDefault().id)
            .put("appPackage", context.packageName)
    }
}
