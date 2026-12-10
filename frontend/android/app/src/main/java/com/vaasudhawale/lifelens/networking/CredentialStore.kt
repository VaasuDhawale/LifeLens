package com.vaasudhawale.lifelens.networking

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class LaptopConnectionState(val wireName: String) {
    NOT_PAIRED("NOT_PAIRED"),
    PAIRING("PAIRING"),
    PENDING_APPROVAL("PENDING_APPROVAL"),
    CONNECTED("CONNECTED"),
    DISCONNECTED("DISCONNECTED"),
    OFFLINE("OFFLINE"),
    AUTHENTICATION_EXPIRED("AUTHENTICATION_EXPIRED"),
    ACCESS_REVOKED("ACCESS_REVOKED"),
    SERVER_UNAVAILABLE("SERVER_UNAVAILABLE"),
    INCOMPATIBLE_SERVER("INCOMPATIBLE_SERVER"),
    CONNECTION_ERROR("CONNECTION_ERROR");
}

data class PairedLaptopRecord(
    val laptopId: String,
    val displayName: String,
    val baseUrl: String,
    val deviceId: String,
    val scopes: List<String>,
    val connectionState: String,
    val pairedAt: Long,
    val lastConnectedAt: Long? = null,
)

/**
 * Android Keystore-backed credential store for paired laptop bearer tokens.
 * Tokens are encrypted with AES-256-GCM and never exposed to WebView JavaScript.
 */
object CredentialStore {
    private const val PREFS_NAME = "lifelens_secure_laptops"
    private const val KEY_ALIAS = "lifelens_laptop_token_key_v1"
    private const val KEY_RECORDS = "laptop_records_json"
    private const val KEY_TOKEN_PREFIX = "enc_tok_"

    @Volatile
    private var jvmFallbackKey: SecretKey? = null

    private fun getOrCreateKey(): SecretKey {
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            kg.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            kg.generateKey()
        } catch (exc: Exception) {
            val isRobolectric = Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
                Build.HARDWARE.equals("robolectric", ignoreCase = true)
            if (!isRobolectric) {
                throw IllegalStateException("AndroidKeyStore unavailable for credential encryption.", exc)
            }
            // Robolectric JVM fallback ONLY for unit tests where AndroidKeyStore provider is unavailable.
            jvmFallbackKey ?: synchronized(this) {
                jvmFallbackKey ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also {
                    jvmFallbackKey = it
                }
            }
        }
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String? {
        val parts = encoded.split(":", limit = 2)
        if (parts.size != 2) return null
        return try {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ct = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun savePairedLaptop(context: Context, record: PairedLaptopRecord, rawToken: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val list = listPairedLaptops(context).filterNot { it.laptopId == record.laptopId }.toMutableList()
        list.add(0, record)
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("laptopId", r.laptopId)
                    put("displayName", r.displayName)
                    put("baseUrl", r.baseUrl)
                    put("deviceId", r.deviceId)
                    put("scopes", JSONArray(r.scopes))
                    put("connectionState", r.connectionState)
                    put("pairedAt", r.pairedAt)
                    if (r.lastConnectedAt != null) put("lastConnectedAt", r.lastConnectedAt)
                },
            )
        }
        prefs.edit()
            .putString(KEY_RECORDS, arr.toString())
            .putString("$KEY_TOKEN_PREFIX${record.laptopId}", encrypt(rawToken))
            .apply()
    }

    fun getToken(context: Context, laptopId: String): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enc = prefs.getString("$KEY_TOKEN_PREFIX$laptopId", null) ?: return null
        return decrypt(enc)
    }

    fun updateState(context: Context, laptopId: String, state: LaptopConnectionState, lastConnectedAt: Long? = null) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val list = listPairedLaptops(context).map { r ->
            if (r.laptopId == laptopId) {
                r.copy(connectionState = state.wireName, lastConnectedAt = lastConnectedAt ?: r.lastConnectedAt)
            } else {
                r
            }
        }
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("laptopId", r.laptopId)
                    put("displayName", r.displayName)
                    put("baseUrl", r.baseUrl)
                    put("deviceId", r.deviceId)
                    put("scopes", JSONArray(r.scopes))
                    put("connectionState", r.connectionState)
                    put("pairedAt", r.pairedAt)
                    if (r.lastConnectedAt != null) put("lastConnectedAt", r.lastConnectedAt)
                },
            )
        }
        prefs.edit().putString(KEY_RECORDS, arr.toString()).apply()
    }

    fun listPairedLaptops(context: Context): List<PairedLaptopRecord> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RECORDS, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<PairedLaptopRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val scopesArr = obj.optJSONArray("scopes")
            val scopes = buildList {
                if (scopesArr != null) {
                    for (j in 0 until scopesArr.length()) add(scopesArr.optString(j))
                }
            }
            out.add(
                PairedLaptopRecord(
                    laptopId = obj.optString("laptopId"),
                    displayName = obj.optString("displayName"),
                    baseUrl = obj.optString("baseUrl"),
                    deviceId = obj.optString("deviceId"),
                    scopes = scopes,
                    connectionState = obj.optString("connectionState", LaptopConnectionState.DISCONNECTED.wireName),
                    pairedAt = obj.optLong("pairedAt", 0L),
                    lastConnectedAt = if (obj.has("lastConnectedAt")) obj.optLong("lastConnectedAt") else null,
                ),
            )
        }
        return out
    }

    fun forgetLaptop(context: Context, laptopId: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = listPairedLaptops(context)
        val next = existing.filterNot { it.laptopId == laptopId }
        val arr = JSONArray()
        next.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("laptopId", r.laptopId)
                    put("displayName", r.displayName)
                    put("baseUrl", r.baseUrl)
                    put("deviceId", r.deviceId)
                    put("scopes", JSONArray(r.scopes))
                    put("connectionState", r.connectionState)
                    put("pairedAt", r.pairedAt)
                    if (r.lastConnectedAt != null) put("lastConnectedAt", r.lastConnectedAt)
                },
            )
        }
        prefs.edit()
            .putString(KEY_RECORDS, arr.toString())
            .remove("$KEY_TOKEN_PREFIX$laptopId")
            .apply()
        return next.size < existing.size
    }
}
