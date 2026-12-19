package com.phone

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.UUID

internal object PairingClient {
    private const val PAIR_URL = "https://phone-bridge-anonymousssssss.vercel.app/api/device/pair"
    private const val UNPAIR_URL = "https://phone-bridge-anonymousssssss.vercel.app/api/device/unpair"

    fun pair(context: Context, code: String) {
        require(code.matches(Regex("^[A-Fa-f0-9]{20}$"))) { "Pairing code must be 20 hexadecimal characters." }
        val deviceId = UUID.randomUUID().toString()
        val tokenBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val token = Base64.encodeToString(tokenBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val connection = (URL(PAIR_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 10_000
            doOutput = true
            instanceFollowRedirects = false
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val payload = JSONObject().put("code", code.uppercase())
                .put("deviceId", deviceId).put("deviceToken", token)
                .toString().toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(payload) }
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IllegalStateException(when (status) {
                    503 -> "Bridge database is not configured yet. Pairing is temporarily unavailable."
                    401 -> "Pairing code is invalid, expired, or already used."
                    else -> "Pairing failed (HTTP $status)."
                })
            }
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            check(JSONObject(response).optBoolean("paired", false)) { "Server did not confirm pairing." }
            DeviceCredentialStore.write(context, DeviceCredentials(deviceId, token, code.uppercase()))
            SecurityPreferences.resetFullAccess(context)
            DeviceQueueScheduler.schedule(context)
        } finally {
            connection.disconnect()
            tokenBytes.fill(0)
        }
    }
    fun unpair(context: Context) {
        val credentials = DeviceCredentialStore.read(context) ?: return
        val connection = (URL(UNPAIR_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 10_000
            doOutput = true
            instanceFollowRedirects = false
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Phone-Device-Id", credentials.deviceId)
            setRequestProperty("Authorization", "Bearer ${credentials.token}")
        }
        try {
            connection.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            if (status !in 200..299) {
                val detail = (if (status >= 400) connection.errorStream else connection.inputStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IllegalStateException(when (status) {
                    401 -> "Device could not be securely unpaired. Reconnect and try again."
                    503 -> "Bridge database is temporarily unavailable. Try again."
                    else -> "Unpair failed (HTTP $status). ${detail.take(180)}"
                })
            }
            check(JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                .optBoolean("unpaired", false)) { "Server did not confirm unpairing." }
            DeviceCredentialStore.clear(context)
        } finally {
            connection.disconnect()
        }
    }

}
