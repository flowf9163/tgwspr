package com.f1ndle.tgwsproxy

import android.content.Context
import android.media.MediaDrm
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val tunnelActiveNow: Boolean = false,
    val freeVlessEnabled: Boolean = false,
    val freeVlessActiveNow: Boolean = false,
    val onMobileNetwork: Boolean = false,
    val directVpnRunning: Boolean = false,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    val isActiveAndEnabled: Boolean
        get() = hasSubscription && !isExpired && tunnelActiveNow

    val anyVlessActiveNow: Boolean
        get() = tunnelActiveNow || freeVlessActiveNow

    val isEnabled: Boolean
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
    val sealedTransport: String,
)

private data class FreeVaultRecord(
    val sealedTransport: String,
    val fetchedAt: Long,
)

/**
 * Manages BOTH:
 * 1. Paid / trial whitelist-bypass subscriptions (strictly mobile cellular only, via CDN).
 * 2. Free Direct VLESS (Telegram-only, no white-lists, works on BOTH Wi-Fi and Mobile).
 *
 * Security design:
 * - Zero transport endpoints, paths, or UUIDs exist in APK or source code.
 * - API requests are authenticated with native Rust HMAC-SHA256 headers
 *   (`X-Client-Ts`, `X-Client-Nonce`, `X-Client-Sig`).
 * - Server returns device-bound `sealed_transport` blobs stored inside Android Keystore
 *   (AES-256-GCM) and unsealed strictly inside native Rust RAM.
 */
object WhitelistManager {
    private const val API_BASE = "https://ota.f1ndle.biz/api/sub"
    const val SALES_BOT_URL = "https://t.me/tgwsbsbot"
    const val AQUAVPN_BOT_URL = "https://t.me/AquaVPNRobot"

    private const val PREFS_NAME = "tgws_wl_vault"
    private const val KEY_BLOB = "enc_blob"
    private const val KEY_ENABLED = "wl_enabled"
    private const val KEY_MODE_LEGACY = "wl_mode"
    private const val KEY_FREE_BLOB = "enc_free_blob"
    private const val KEY_FREE_ENABLED = "free_vless_enabled"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "tgws_wl_vault_v1"
    private const val FREE_CACHE_TTL_SECS = 24L * 3600L

    const val CHANNEL_NONE = "none"
    const val CHANNEL_PAID = "paid"
    const val CHANNEL_FREE = "free"

    private val WIDEVINE_UUID = UUID(-0x121074568629b532L, -0x5c37d8232ae2de13L)

    private val _stateVersion = MutableStateFlow(0L)
    val stateVersion: StateFlow<Long> = _stateVersion.asStateFlow()

    @Volatile
    private var cachedDeviceHash: String? = null

    @Volatile
    private var cachedWidevineHash: String? = null

    @Volatile
    private var activeChannel: String = CHANNEL_NONE

    fun currentActiveChannel(): String = activeChannel

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun getWidevineHash(): String {
        cachedWidevineHash?.let { return it }
        val wvHex = readWidevineIdHex()
        val hash = if (wvHex.isNotBlank()) sha256Hex("tgws-wv-v1|$wvHex") else ""
        cachedWidevineHash = hash
        return hash
    }

    fun getDeviceHash(context: Context): String {
        cachedDeviceHash?.let { return it }
        val widevineHex = readWidevineIdHex()
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val hw = "${Build.BOARD}:${Build.BRAND}:${Build.MODEL}"
        val hex = sha256Hex("tgws-v1|$widevineHex|$androidId|$hw")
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

    /**
     * Returns true ONLY when the device is on mobile cellular data (no Wi-Fi or Ethernet).
     */
    @Suppress("DEPRECATION")
    fun isOnMobileCellularOnly(context: Context): Boolean {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE)
            as? ConnectivityManager ?: return false
        return try {
            var hasWifiOrEth = false
            var hasCellular = false
            for (net in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                ) {
                    hasWifiOrEth = true
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    hasCellular = true
                }
            }
            if (hasWifiOrEth) {
                false
            } else if (hasCellular) {
                true
            } else {
                val activeCaps = cm.getNetworkCapabilities(cm.activeNetwork)
                activeCaps != null &&
                    activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                    !activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    !activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            }
        } catch (_: Throwable) {
            false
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

    private fun readSavedEnabled(context: Context): Boolean {
        val p = prefs(context)
        if (p.contains(KEY_ENABLED)) {
            return p.getBoolean(KEY_ENABLED, false)
        }
        val legacyMode = p.getString(KEY_MODE_LEGACY, null)
        return legacyMode == "auto_mobile" || legacyMode == "always"
    }

    private fun readSavedFreeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FREE_ENABLED, false)

    private fun readVault(context: Context): VaultRecord? {
        val blob = prefs(context).getString(KEY_BLOB, null) ?: return null
        val jsonStr = decrypt(blob) ?: return null
        return try {
            val obj = JSONObject(jsonStr)
            val token = obj.optString("session_token", "")
            if (token.isBlank()) return null
            val sealed = obj.optString("sealed_transport", "")
            VaultRecord(
                sessionToken = token,
                expiresAt = obj.optLong("expires_at", 0L),
                planCode = obj.optString("plan_code", ""),
                planName = obj.optString("plan_name", ""),
                isTrial = obj.optBoolean("is_trial", false),
                sealedTransport = sealed,
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun readFreeVault(context: Context): FreeVaultRecord? {
        val blob = prefs(context).getString(KEY_FREE_BLOB, null) ?: return null
        val jsonStr = decrypt(blob) ?: return null
        return try {
            val obj = JSONObject(jsonStr)
            val sealed = obj.optString("sealed_transport", "")
            if (sealed.isBlank()) return null
            FreeVaultRecord(
                sealedTransport = sealed,
                fetchedAt = obj.optLong("fetched_at", 0L),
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
            put("sealed_transport", record.sealedTransport)
        }
        val enc = encrypt(obj.toString())
        prefs(context).edit().apply {
            putString(KEY_BLOB, enc)
            remove(KEY_MODE_LEGACY)
            if (enabled != null) {
                putBoolean(KEY_ENABLED, enabled)
            }
        }.apply()
    }

    private fun saveFreeVault(context: Context, sealedTransport: String) {
        val obj = JSONObject().apply {
            put("sealed_transport", sealedTransport)
            put("fetched_at", System.currentTimeMillis() / 1000L)
        }
        val enc = encrypt(obj.toString())
        prefs(context).edit().putString(KEY_FREE_BLOB, enc).apply()
    }

    fun clearVault(context: Context) {
        prefs(context).edit()
            .remove(KEY_BLOB)
            .remove(KEY_MODE_LEGACY)
            .putBoolean(KEY_ENABLED, false)
            .apply()
        applyToNative(context)
        if (!readSavedFreeEnabled(context)) {
            TgDirectVpnService.stop(context)
        }
        notifyChanged()
    }

    fun notifyChanged() {
        _stateVersion.value = _stateVersion.value + 1L
    }

    fun readUiState(context: Context): WhitelistUiState {
        val now = System.currentTimeMillis() / 1000L
        val onMobile = isOnMobileCellularOnly(context)
        val vpnOn = TgDirectVpnService.isRunning ||
            runCatching { NativeProxy.nativeIsTunRunning() }.getOrDefault(false)
        val freeEnabled = readSavedFreeEnabled(context)
        val freeRec = readFreeVault(context)
        val rec = readVault(context)

        val expired = rec != null && rec.expiresAt in 1..now
        val active = rec != null && rec.expiresAt > now
        val paidEnabled = active && readSavedEnabled(context)
        // Paid whitelist bypass is strictly mobile-cellular only.
        val paidNow = paidEnabled && onMobile && !rec?.sealedTransport.isNullOrBlank()
        // Free Direct VLESS works on BOTH Wi-Fi and Mobile when paid whitelist is not active.
        val freeNow = !paidNow && freeEnabled && freeRec != null && freeRec.sealedTransport.isNotBlank()

        return WhitelistUiState(
            hasSubscription = active,
            isExpired = expired,
            isTrial = rec?.isTrial == true,
            planName = rec?.planName.orEmpty(),
            expiresAt = rec?.expiresAt ?: 0L,
            enabled = paidEnabled,
            tunnelActiveNow = paidNow,
            freeVlessEnabled = freeEnabled,
            freeVlessActiveNow = freeNow,
            onMobileNetwork = onMobile,
            directVpnRunning = vpnOn,
        )
    }

    /**
     * Evaluate active channel (Priority 1: Paid Whitelist on mobile;
     * Priority 2: Free Direct VLESS on Wi-Fi or mobile; Fallback: Cloudflare WS)
     * and unseal/load the right transport inside native Rust RAM.
     * Returns true if any VLESS+XHTTP tunnel is active right now.
     */
    fun applyToNative(context: Context): Boolean {
        val now = System.currentTimeMillis() / 1000L
        val rec = readVault(context)
        val paidEnabled = readSavedEnabled(context)
        val onMobile = isOnMobileCellularOnly(context)
        val devHash = getDeviceHash(context)

        // Priority 1: Paid Whitelist Bypass (strictly mobile cellular only)
        if (rec != null &&
            rec.expiresAt > now &&
            rec.sealedTransport.isNotBlank() &&
            paidEnabled &&
            onMobile
        ) {
            val err = runCatching {
                NativeProxy.nativeSetWhitelistSealedConfig(true, rec.sealedTransport, devHash)
            }.getOrElse { it.message ?: "native error" }
            if (err == null) {
                activeChannel = CHANNEL_PAID
                return true
            }
        }

        // Priority 2: Free Direct VLESS (works on BOTH Wi-Fi and Mobile, Telegram-only)
        val freeEnabled = readSavedFreeEnabled(context)
        val freeRec = readFreeVault(context)
        if (freeEnabled && freeRec != null && freeRec.sealedTransport.isNotBlank()) {
            val err = runCatching {
                NativeProxy.nativeSetWhitelistSealedConfig(true, freeRec.sealedTransport, devHash)
            }.getOrElse { it.message ?: "native error" }
            if (err == null) {
                activeChannel = CHANNEL_FREE
                return true
            }
        }

        // Fallback: Cloudflare WS
        runCatching { NativeProxy.nativeSetWhitelistSealedConfig(false, "", "") }
        activeChannel = CHANNEL_NONE
        return false
    }

    fun setEnabled(context: Context, enabled: Boolean): WhitelistUiState {
        val state = readUiState(context)
        val effective = enabled && state.hasSubscription && !state.isExpired
        prefs(context).edit()
            .remove(KEY_MODE_LEGACY)
            .putBoolean(KEY_ENABLED, effective)
            .apply()
        applyToNative(context)
        notifyChanged()
        return readUiState(context)
    }

    suspend fun ensureFreeTransport(context: Context, force: Boolean = false): Pair<Boolean, String?> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis() / 1000L
            val cached = readFreeVault(context)
            if (!force && cached != null && cached.sealedTransport.isNotBlank() && (now - cached.fetchedAt) < FREE_CACHE_TTL_SECS) {
                return@withContext true to null
            }
            val devHash = getDeviceHash(context)
            val wvHash = getWidevineHash()
            val authHeaders = buildSignedHeaders("free", "free", devHash, wvHash)
                ?: return@withContext (cached != null) to "Ошибка подписи клиента. Обновите приложение."

            val payload = JSONObject().apply {
                put("device_hash", devHash)
                if (wvHash.isNotBlank()) put("widevine_hash", wvHash)
            }
            val resp = postJson("$API_BASE/free-transport", payload, authHeaders)
            if (resp == null) {
                return@withContext if (cached != null) {
                    true to null
                } else {
                    false to "Нет связи с сервером для получения бесплатного VLESS. Проверьте интернет."
                }
            }
            val (httpCode, json) = resp
            if (httpCode != 200 || !json.optBoolean("ok", false)) {
                val msg = json.optString("message", "").ifBlank {
                    "Бесплатный VLESS временно недоступен (ошибка $httpCode)"
                }
                return@withContext if (cached != null && httpCode >= 500) {
                    true to null
                } else {
                    false to msg
                }
            }
            val sealed = json.optString("sealed_transport", "")
            if (sealed.isBlank()) {
                return@withContext (cached != null) to "Сервер вернул пустой конфиг бесплатного VLESS."
            }
            saveFreeVault(context, sealed)
            true to null
        }

    suspend fun setFreeVlessEnabled(context: Context, enabled: Boolean): WhitelistUiState =
        withContext(Dispatchers.IO) {
            if (enabled) {
                val (ok, err) = ensureFreeTransport(context, force = false)
                if (!ok) {
                    return@withContext readUiState(context).copy(
                        errorMessage = err ?: "Не удалось включить бесплатный VLESS",
                    )
                }
            }
            prefs(context).edit().putBoolean(KEY_FREE_ENABLED, enabled).apply()
            applyToNative(context)
            notifyChanged()
            readUiState(context)
        }

    private fun buildSignedHeaders(
        action: String,
        subject: String,
        deviceHash: String,
        widevineHash: String,
    ): Map<String, String>? {
        val raw = runCatching {
            NativeProxy.nativeSignSubRequest(action, subject, deviceHash, widevineHash)
        }.getOrNull() ?: return null
        val parts = raw.split("|")
        if (parts.size != 3 || parts.any { it.isBlank() }) return null
        return mapOf(
            "X-Client-Ts" to parts[0],
            "X-Client-Nonce" to parts[1],
            "X-Client-Sig" to parts[2],
        )
    }

    suspend fun activateCode(context: Context, rawCode: String): WhitelistUiState =
        withContext(Dispatchers.IO) {
            val cleanCode = rawCode.trim().uppercase(Locale.US)
            if (cleanCode.length < 4) {
                return@withContext readUiState(context).copy(
                    errorMessage = "Введите корректный код активации",
                )
            }
            val devHash = getDeviceHash(context)
            val wvHash = getWidevineHash()
            val authHeaders = buildSignedHeaders("activate", cleanCode, devHash, wvHash)
                ?: return@withContext readUiState(context).copy(
                    errorMessage = "Ошибка подписи клиента. Обновите приложение до официальной сборки.",
                )

            val payload = JSONObject().apply {
                put("code", cleanCode)
                put("device_hash", devHash)
                if (wvHash.isNotBlank()) put("widevine_hash", wvHash)
            }
            val resp = postJson("$API_BASE/activate", payload, authHeaders)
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
            val sealedTransport = json.optString("sealed_transport", "")
            val token = json.optString("session_token", "")
            val expiresAt = json.optLong("expires_at", 0L)
            if (sealedTransport.isBlank() || token.isBlank() || expiresAt <= 0L) {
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
                sealedTransport = sealedTransport,
            )
            saveVault(context, record, enabled = true)
            applyToNative(context)
            notifyChanged()
            readUiState(context).copy(
                statusMessage = if (record.isTrial) {
                    "Пробный доступ на 1 день активирован (работает на моб. сети)"
                } else {
                    "Подписка активирована (работает на моб. сети)"
                },
            )
        }

    suspend fun refreshStatus(context: Context, silent: Boolean): WhitelistUiState =
        withContext(Dispatchers.IO) {
            if (readSavedFreeEnabled(context)) {
                ensureFreeTransport(context, force = false)
            }
            val existing = readVault(context)
            if (existing == null) {
                applyToNative(context)
                return@withContext readUiState(context)
            }
            val devHash = getDeviceHash(context)
            val wvHash = getWidevineHash()
            val authHeaders = buildSignedHeaders("status", existing.sessionToken, devHash, wvHash)
            if (authHeaders == null) {
                applyToNative(context)
                val cached = readUiState(context)
                return@withContext if (silent) {
                    cached
                } else {
                    cached.copy(errorMessage = "Ошибка подписи клиента. Обновите приложение.")
                }
            }
            val payload = JSONObject().apply {
                put("session_token", existing.sessionToken)
                put("device_hash", devHash)
                if (wvHash.isNotBlank()) put("widevine_hash", wvHash)
            }
            val resp = postJson("$API_BASE/status", payload, authHeaders)
            if (resp == null) {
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
                return@withContext readUiState(context).copy(
                    errorMessage = json.optString(
                        "message",
                        "Подписка перенесена на другое устройство или отозвана.",
                    ),
                )
            }
            if (httpCode != 200) {
                applyToNative(context)
                val msg = if (!silent) json.optString("message", "").ifBlank { null } else null
                return@withContext readUiState(context).copy(errorMessage = msg)
            }
            val active = json.optBoolean("active", false)
            if (!active) {
                val expiredRec = existing.copy(
                    expiresAt = json.optLong("expires_at", 1L).coerceAtMost(System.currentTimeMillis() / 1000L),
                    sealedTransport = "",
                )
                saveVault(context, expiredRec, enabled = false)
                applyToNative(context)
                if (!readSavedFreeEnabled(context)) {
                    TgDirectVpnService.stop(context)
                }
                notifyChanged()
                return@withContext readUiState(context).copy(
                    errorMessage = if (silent) null else "Срок действия подписки истёк",
                )
            }
            val freshSealed = json.optString("sealed_transport", "").ifBlank { existing.sealedTransport }
            val updated = existing.copy(
                expiresAt = json.optLong("expires_at", existing.expiresAt),
                planCode = json.optString("plan_code", existing.planCode),
                planName = json.optString("plan_name", existing.planName),
                isTrial = json.optBoolean("is_trial", existing.isTrial),
                sealedTransport = freshSealed,
            )
            saveVault(context, updated, enabled = null)
            applyToNative(context)
            notifyChanged()
            readUiState(context).copy(
                statusMessage = if (silent) null else "Подписка подтверждена",
            )
        }

    private fun postJson(
        urlStr: String,
        body: JSONObject,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Pair<Int, JSONObject>? {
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
                for ((k, v) in extraHeaders) {
                    setRequestProperty(k, v)
                }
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
