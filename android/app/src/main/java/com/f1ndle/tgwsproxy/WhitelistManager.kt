package com.f1ndle.tgwsproxy

import android.content.Context
import android.media.MediaDrm
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class WhitelistUiState(
    val hasSubscription: Boolean = false,
    val isExpired: Boolean = false,
    val isTrial: Boolean = false,
    val planName: String = "",
    val expiresAt: Long = 0L,
    val enabled: Boolean = false,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    val isActiveAndEnabled: Boolean
        get() = hasSubscription && !isExpired && enabled

    fun formattedExpiry(): String {
        if (expiresAt <= 0L) return ""
        val pattern = if (isTrial) "dd.MM.yyyy HH:mm" else "dd.MM.yyyy"
        val fmt = SimpleDateFormat(pattern, Locale("ru", "RU")).apply {
            timeZone = TimeZone.getTimeZone("Europe/Moscow")
        }
        return fmt.format(Date(expiresAt * 1000L))
    }
}

private data class VaultRecord(
    val sessionToken: String,
    val expiresAt: Long,
    val planCode: String,
    val planName: String,
    val isTrial: Boolean,
    val transportJson: String,
)

/**
 * Manages paid / trial whitelist-bypass subscriptions.
 *
 * Security design:
 * - Zero transport endpoints, paths, or UUIDs exist in APK or source code.
 * - Transport config is fetched only after server-verified activation/status
 *   and stored encrypted via Android Keystore (AES-256-GCM).
 * - Passed to Rust strictly in-memory via [NativeProxy.nativeSetWhitelistConfig]
 *   and never written to CLI arguments, logs, or exported configs.
 */
object WhitelistManager {
    private const val API_BASE = "https://ota.f1ndle.biz/api/sub"
    const val SALES_BOT_URL = "https://t.me/tgwsbsbot"
    const val AQUAVPN_BOT_URL = "https://t.me/AquaVPNRobot"

    private const val PREFS_NAME = "tgws_wl_vault"
    private const val KEY_BLOB = "enc_blob"
    private const val KEY_ENABLED = "wl_enabled"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "tgws_wl_vault_v1"

    private val WIDEVINE_UUID = UUID(-0x121074568629b532L, -0x5c37d8232ae2de13L)

    @Volatile
    private var cachedDeviceHash: String? = null

    fun getDeviceHash(context: Context): String {
        cachedDeviceHash?.let { return it }
        val widevineHex = readWidevineIdHex()
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val hw = "${Build.BOARD}:${Build.BRAND}:${Build.MODEL}"
        val raw = "tgws-v1|$widevineHex|$androidId|$hw"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        cachedDeviceHash = hex
        return hex
    }

    private fun readWidevineIdHex(): String {
        var drm: MediaDrm? = null
        return try {
            drm = MediaDrm(WIDEVINE_UUID)
            val idBytes = drm.getPropertyByteArray(MediaDrm.PROPERTY_DEVICE_UNIQUE_ID)
            idBytes.joinToString("") { "%02x".format(it) }
        } catch (_: Throwable) {
            ""
        } finally {
            try {
                if (drm != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        drm.close()
                    } else {
                        @Suppress("DEPRECATION")
                        drm.release()
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String? {
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= 12) return null
            val iv = combined.copyOfRange(0, 12)
            val ciphertext = combined.copyOfRange(12, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun readVault(context: Context): VaultRecord? {
        val blob = prefs(context).getString(KEY_BLOB, null) ?: return null
        val jsonStr = decrypt(blob) ?: return null
        return try {
            val obj = JSONObject(jsonStr)
            val token = obj.optString("session_token", "")
            val transport = obj.optString("transport_json", "")
            if (token.isBlank() || transport.isBlank()) return null
            VaultRecord(
                sessionToken = token,
                expiresAt = obj.optLong("expires_at", 0L),
                planCode = obj.optString("plan_code", ""),
                planName = obj.optString("plan_name", ""),
                isTrial = obj.optBoolean("is_trial", false),
                transportJson = transport,
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun saveVault(context: Context, record: VaultRecord, enabled: Boolean? = null) {
        val obj = JSONObject().apply {
            put("session_token", record.sessionToken)
            put("expires_at", record.expiresAt)
            put("plan_code", record.planCode)
            put("plan_name", record.planName)
            put("is_trial", record.isTrial)
            put("transport_json", record.transportJson)
        }
        val enc = encrypt(obj.toString())
        prefs(context).edit().apply {
            putString(KEY_BLOB, enc)
            if (enabled != null) {
                putBoolean(KEY_ENABLED, enabled)
            }
        }.apply()
    }

    fun clearVault(context: Context) {
        prefs(context).edit()
            .remove(KEY_BLOB)
            .putBoolean(KEY_ENABLED, false)
            .apply()
        runCatching { NativeProxy.nativeSetWhitelistConfig(false, "") }
    }

    fun readUiState(context: Context): WhitelistUiState {
        val now = System.currentTimeMillis() / 1000L
        val enabled = prefs(context).getBoolean(KEY_ENABLED, false)
        val rec = readVault(context) ?: return WhitelistUiState()
        val expired = rec.expiresAt in 1..now
        val active = rec.expiresAt > now
        return WhitelistUiState(
            hasSubscription = active,
            isExpired = expired,
            isTrial = rec.isTrial,
            planName = rec.planName,
            expiresAt = rec.expiresAt,
            enabled = enabled && active,
        )
    }

    /** Push decrypted Keystore transport into Rust RAM (or disable if inactive/expired). */
    fun applyToNative(context: Context): Boolean {
        val now = System.currentTimeMillis() / 1000L
        val enabled = prefs(context).getBoolean(KEY_ENABLED, false)
        val rec = readVault(context)
        if (enabled && rec != null && rec.expiresAt > now && rec.transportJson.isNotBlank()) {
            val err = runCatching {
                NativeProxy.nativeSetWhitelistConfig(true, rec.transportJson)
            }.getOrElse { it.message ?: "native error" }
            return err == null
        }
        runCatching { NativeProxy.nativeSetWhitelistConfig(false, "") }
        return false
    }

    fun setEnabled(context: Context, enabled: Boolean): WhitelistUiState {
        val state = readUiState(context)
        val effective = enabled && state.hasSubscription && !state.isExpired
        prefs(context).edit().putBoolean(KEY_ENABLED, effective).apply()
        applyToNative(context)
        return readUiState(context)
    }

    suspend fun activateCode(context: Context, rawCode: String): WhitelistUiState =
        withContext(Dispatchers.IO) {
            val cleanCode = rawCode.trim().uppercase(Locale.US)
            if (cleanCode.length < 4) {
                return@withContext readUiState(context).copy(
                    errorMessage = "Введите корректный код активации",
                )
            }
            val payload = JSONObject().apply {
                put("code", cleanCode)
                put("device_hash", getDeviceHash(context))
            }
            val resp = postJson("$API_BASE/activate", payload)
            if (resp == null) {
                return@withContext readUiState(context).copy(
                    errorMessage = "Нет связи с сервером активации. Проверьте интернет и повторите.",
                )
            }
            val (httpCode, json) = resp
            if (httpCode != 200 || !json.optBoolean("ok", false)) {
                val msg = json.optString("message", "").ifBlank {
                    "Не удалось активировать код (ошибка $httpCode)"
                }
                return@withContext readUiState(context).copy(errorMessage = msg)
            }
            val transportObj = json.optJSONObject("transport")
            val token = json.optString("session_token", "")
            val expiresAt = json.optLong("expires_at", 0L)
            if (transportObj == null || token.isBlank() || expiresAt <= 0L) {
                return@withContext readUiState(context).copy(
                    errorMessage = "Сервер вернул неполный ответ активации.",
                )
            }
            val record = VaultRecord(
                sessionToken = token,
                expiresAt = expiresAt,
                planCode = json.optString("plan_code", ""),
                planName = json.optString("plan_name", ""),
                isTrial = json.optBoolean("is_trial", false),
                transportJson = transportObj.toString(),
            )
            saveVault(context, record, enabled = true)
            applyToNative(context)
            readUiState(context).copy(
                statusMessage = if (record.isTrial) {
                    "Пробный доступ на 1 день активирован"
                } else {
                    "Подписка активирована"
                },
            )
        }

    suspend fun refreshStatus(context: Context, silent: Boolean): WhitelistUiState =
        withContext(Dispatchers.IO) {
            val existing = readVault(context)
            if (existing == null) {
                applyToNative(context)
                return@withContext readUiState(context)
            }
            val payload = JSONObject().apply {
                put("session_token", existing.sessionToken)
                put("device_hash", getDeviceHash(context))
            }
            val resp = postJson("$API_BASE/status", payload)
            if (resp == null) {
                // Offline resilience: under white-lists ota.f1ndle.biz may be unreachable;
                // keep the Keystore-cached transport usable until local expiry.
                applyToNative(context)
                val cached = readUiState(context)
                return@withContext if (silent) {
                    cached
                } else {
                    cached.copy(statusMessage = "Оффлайн-режим: используется сохранённый ключ")
                }
            }
            val (httpCode, json) = resp
            if (httpCode == 401) {
                clearVault(context)
                return@withContext WhitelistUiState(
                    errorMessage = json.optString(
                        "message",
                        "Подписка перенесена на другое устройство или отозвана.",
                    ),
                )
            }
            if (httpCode != 200) {
                applyToNative(context)
                return@withContext readUiState(context)
            }
            val active = json.optBoolean("active", false)
            if (!active) {
                val expiredRec = existing.copy(
                    expiresAt = json.optLong("expires_at", 1L).coerceAtMost(System.currentTimeMillis() / 1000L),
                )
                saveVault(context, expiredRec, enabled = false)
                applyToNative(context)
                return@withContext readUiState(context).copy(
                    errorMessage = if (silent) null else "Срок действия подписки истёк",
                )
            }
            val transportObj = json.optJSONObject("transport")
            val updated = existing.copy(
                expiresAt = json.optLong("expires_at", existing.expiresAt),
                planCode = json.optString("plan_code", existing.planCode),
                planName = json.optString("plan_name", existing.planName),
                isTrial = json.optBoolean("is_trial", existing.isTrial),
                transportJson = transportObj?.toString() ?: existing.transportJson,
            )
            saveVault(context, updated, enabled = null)
            applyToNative(context)
            readUiState(context).copy(
                statusMessage = if (silent) null else "Подписка подтверждена",
            )
        }

    private fun postJson(urlStr: String, body: JSONObject): Pair<Int, JSONObject>? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "TGWS-Android")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body.toString())
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val obj = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            code to obj
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
