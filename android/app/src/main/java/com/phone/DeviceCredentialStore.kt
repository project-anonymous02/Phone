package com.phone

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class DeviceCredentials(val deviceId: String, val token: String, val mcpPairingCode: String? = null)

internal object DeviceCredentialStore {
    private const val PREFS = "phone_device_credentials"
    private const val VALUE = "encrypted_credentials"
    private const val KEY_ALIAS = "phone.device.credentials.v1"

    fun read(context: Context): DeviceCredentials? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val encoded = prefs.getString(VALUE, null) ?: return null
        return try {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            require(packed.size > 12)
            val iv = packed.copyOfRange(0, 12)
            val ciphertext = packed.copyOfRange(12, packed.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            val json = JSONObject(String(cipher.doFinal(ciphertext), Charsets.UTF_8))
            val deviceId = json.getString("deviceId")
            val token = json.getString("token")
            val pairingCode = json.optString("mcpPairingCode").takeIf { it.matches(Regex("^[A-F0-9]{20}$")) }
            if (deviceId.isBlank() || token.length < 40) null else DeviceCredentials(deviceId, token, pairingCode)
        } catch (_: Exception) {
            prefs.edit().remove(VALUE).apply()
            null
        }
    }

    fun write(context: Context, credentials: DeviceCredentials) {
        require(credentials.deviceId.isNotBlank() && credentials.token.length >= 40)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(
            JSONObject().put("deviceId", credentials.deviceId).put("token", credentials.token)
                .put("mcpPairingCode", credentials.mcpPairingCode)
                .toString().toByteArray(Charsets.UTF_8)
        )
        val encoded = Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
        check(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(VALUE, encoded).commit()) { "Unable to persist device credentials." }
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(VALUE).commit()
        runCatching {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            store.deleteEntry(KEY_ALIAS)
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }
}
