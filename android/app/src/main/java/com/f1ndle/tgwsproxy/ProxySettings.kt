package com.f1ndle.tgwsproxy

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom

enum class ProxyPreset(val id: String) {
    MOBILE("mobile"),
    WIFI("wifi"),
    HARD_DPI("hard_dpi"),
}

data class ProxyConfigData(
    val autostart: Boolean = false,
    val connectionMode: String = "hybrid",
    val cfNoTls: Boolean = true,
    val cfPriority: Boolean = true,
    val cfBalance: Boolean = false,
    val tcpFallback: Boolean = true,
    val defaultDomains: Boolean = true,
    val customDomain: String = "",
    val workerDomain: String = "",
    val faketlsDomain: String = "google.com",
    val poolSize: Int = 1,
    val port: Int = 1443,
    val secret: String = "",
    val quiet: Boolean = false,
    val themeMode: String = "dark",
    val keepAliveEnabled: Boolean = false,
    val keepAliveMode: String = "auto",
    val keepAliveProtectTelegram: Boolean = true,
    val keepAliveDisablePhantom: Boolean = true,
    val keepAliveOomLock: Boolean = true,
    val lanSharing: Boolean = false,
    val autoReconnect: Boolean = true,
    val frontingDomain: String = "",
    val upstreamMtproto: String = "",
    val outboundProxy: String = "",
) {
    private fun quoteIfNeeded(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.any { it.isWhitespace() || it == '"' || it == '\'' }) {
            "\"${trimmed.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        } else {
            trimmed
        }
    }

    fun buildCliArgs(): String {
        val parts = mutableListOf<String>()
        if (lanSharing) {
            parts.add("--host")
            parts.add("0.0.0.0")
            val lanIp = NetworkUtils.detectLocalIpv4()
            if (lanIp != null) {
                parts.add("--link-ip")
                parts.add(lanIp)
            }
        } else {
            parts.add("--host")
            parts.add("127.0.0.1")
            parts.add("--link-ip")
            parts.add("127.0.0.1")
        }

        parts.add("--port")
        parts.add(port.toString())
        parts.add("--pool-size")
        parts.add(poolSize.coerceIn(1, 16).toString())

        val safeMode = when (connectionMode) {
            "mtproto", "socks5", "hybrid" -> connectionMode
            else -> "hybrid"
        }
        parts.add("--mode")
        parts.add(safeMode)

        if (!tcpFallback) {
            parts.add("--no-tcp-fallback")
        }

        if (secret.isNotBlank()) {
            parts.add("--secret")
            parts.add(quoteIfNeeded(secret))
        }

        if (faketlsDomain.isNotBlank()) {
            parts.add("--listen-faketls-domain")
            parts.add(quoteIfNeeded(faketlsDomain))
        }

        if (customDomain.isNotBlank()) {
            parts.add("--cf-domain")
            parts.add(quoteIfNeeded(customDomain))
        }

        if (workerDomain.isNotBlank()) {
            parts.add("--cf-worker-domain")
            parts.add(quoteIfNeeded(workerDomain))
        }

        if (frontingDomain.isNotBlank()) {
            parts.add("--fronting-domain")
            parts.add(quoteIfNeeded(frontingDomain))
            // Domain fronting only engages on direct DC connections when --dc-ip is present.
            parts.add("--dc-ip")
            parts.add("2:149.154.167.220")
            parts.add("--dc-ip")
            parts.add("4:149.154.167.220")
        }

        val normalizedUpstream = NetworkUtils.normalizeMtprotoProxyList(upstreamMtproto)
        if (normalizedUpstream.isNotBlank()) {
            parts.add("--mtproto-proxy")
            parts.add(quoteIfNeeded(normalizedUpstream))
        }

        if (outboundProxy.isNotBlank()) {
            parts.add("--outbound-proxy")
            parts.add(quoteIfNeeded(outboundProxy))
        }

        if (defaultDomains) {
            parts.add("--default-domains")
        }

        if (cfNoTls) {
            parts.add("--cf-no-tls")
        }

        if (cfPriority) {
            parts.add("--cf-priority")
        }

        if (cfBalance) {
            parts.add("--cf-balance")
        }

        if (quiet) {
            parts.add("--quiet")
        }

        return parts.joinToString(" ")
    }

    fun expectedTgLinkForHost(host: String): String {
        val linkSecret = if (faketlsDomain.isNotBlank()) {
            val domainHex = faketlsDomain.trim().toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }
            val cleanSecret = secret.removePrefix("dd").removePrefix("ee")
            "ee$cleanSecret$domainHex"
        } else if (secret.startsWith("dd") || secret.startsWith("ee")) {
            secret
        } else {
            "dd$secret"
        }
        return "tg://proxy?server=$host&port=$port&secret=$linkSecret"
    }

    fun expectedSocks5LinkForHost(host: String): String =
        "tg://socks?server=$host&port=$port"

    val expectedTgLink: String
        get() = expectedTgLinkForHost("127.0.0.1")

    val expectedSocks5Link: String
        get() = expectedSocks5LinkForHost("127.0.0.1")

    val activePreset: ProxyPreset?
        get() = when {
            cfNoTls && cfPriority && cfBalance && defaultDomains && tcpFallback &&
                connectionMode == "hybrid" && poolSize == 2 && faketlsDomain == "google.com" -> ProxyPreset.MOBILE

            !cfNoTls && !cfPriority && !cfBalance && defaultDomains && tcpFallback &&
                connectionMode == "hybrid" && poolSize == 2 && faketlsDomain == "google.com" -> ProxyPreset.WIFI

            cfNoTls && cfPriority && cfBalance && defaultDomains && !tcpFallback &&
                connectionMode == "hybrid" && poolSize == 4 && faketlsDomain == "yandex.ru" -> ProxyPreset.HARD_DPI

            else -> null
        }
}

fun isPortAvailable(port: Int): Boolean {
    if (port <= 0 || port > 65535) return false
    return try {
        java.net.ServerSocket().use { s ->
            s.reuseAddress = true
            s.bind(java.net.InetSocketAddress("127.0.0.1", port))
            true
        }
    } catch (_: Throwable) {
        false
    }
}

fun findNextAvailablePort(startPort: Int): Int {
    for (candidate in startPort..65535) {
        if (candidate != startPort && isPortAvailable(candidate)) {
            return candidate
        }
    }
    for (candidate in 1443..65535) {
        if (candidate != startPort && isPortAvailable(candidate)) {
            return candidate
        }
    }
    return 1444
}

class ProxySettingsRepository(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<ProxyConfigData> = _config.asStateFlow()

    private val _showWelcomeBanner = MutableStateFlow(checkShouldShowWelcomeBanner())
    val showWelcomeBanner: StateFlow<Boolean> = _showWelcomeBanner.asStateFlow()

    private fun checkShouldShowWelcomeBanner(): Boolean {
        if (prefs.getBoolean(KEY_WELCOME_BANNER_DISMISSED, false)) {
            return false
        }
        val isExistingInstall = prefs.contains(KEY_PORT) ||
            prefs.contains(KEY_SECRET) ||
            prefs.contains(KEY_THEME_MODE) ||
            prefs.contains(KEY_AUTOSTART)

        if (isExistingInstall) {
            prefs.edit { putBoolean(KEY_WELCOME_BANNER_DISMISSED, true) }
            return false
        }
        return true
    }

    fun dismissWelcomeBanner() {
        prefs.edit { putBoolean(KEY_WELCOME_BANNER_DISMISSED, true) }
        _showWelcomeBanner.value = false
    }

    private fun loadConfig(): ProxyConfigData {
        var secret = prefs.getString(KEY_SECRET, null)
        if (secret.isNullOrBlank()) {
            secret = generateSecret()
            prefs.edit { putString(KEY_SECRET, secret) }
        }

        return ProxyConfigData(
            autostart = prefs.getBoolean(KEY_AUTOSTART, false),
            connectionMode = prefs.getString(KEY_CONNECTION_MODE, "hybrid") ?: "hybrid",
            cfNoTls = prefs.getBoolean(KEY_CF_NO_TLS, true),
            cfPriority = prefs.getBoolean(KEY_CF_PRIORITY, true),
            cfBalance = prefs.getBoolean(KEY_CF_BALANCE, false),
            tcpFallback = prefs.getBoolean(KEY_TCP_FALLBACK, true),
            defaultDomains = prefs.getBoolean(KEY_DEFAULT_DOMAINS, true),
            customDomain = prefs.getString(KEY_CUSTOM_DOMAIN, "") ?: "",
            workerDomain = prefs.getString(KEY_WORKER_DOMAIN, "") ?: "",
            faketlsDomain = prefs.getString(KEY_FAKETLS_DOMAIN, "google.com") ?: "google.com",
            poolSize = prefs.getInt(KEY_POOL_SIZE, 1),
            port = prefs.getInt(KEY_PORT, 1443),
            secret = secret,
            quiet = prefs.getBoolean(KEY_QUIET, false),
            themeMode = prefs.getString(KEY_THEME_MODE, "dark") ?: "dark",
            keepAliveEnabled = prefs.getBoolean(KEY_KEEPALIVE_ENABLED, false),
            keepAliveMode = prefs.getString(KEY_KEEPALIVE_MODE, "auto") ?: "auto",
            keepAliveProtectTelegram = prefs.getBoolean(KEY_KEEPALIVE_PROTECT_TG, true),
            keepAliveDisablePhantom = prefs.getBoolean(KEY_KEEPALIVE_DISABLE_PHANTOM, true),
            keepAliveOomLock = prefs.getBoolean(KEY_KEEPALIVE_OOM_LOCK, true),
            lanSharing = prefs.getBoolean(KEY_LAN_SHARING, false),
            autoReconnect = prefs.getBoolean(KEY_AUTO_RECONNECT, true),
            frontingDomain = prefs.getString(KEY_FRONTING_DOMAIN, "") ?: "",
            upstreamMtproto = prefs.getString(KEY_UPSTREAM_MTPROTO, "") ?: "",
            outboundProxy = prefs.getString(KEY_OUTBOUND_PROXY, "") ?: "",
        )
    }

    fun applyPreset(preset: ProxyPreset) {
        val next = when (preset) {
            ProxyPreset.MOBILE -> _config.value.copy(
                connectionMode = "hybrid",
                cfNoTls = true,
                cfPriority = true,
                cfBalance = true,
                defaultDomains = true,
                tcpFallback = true,
                poolSize = 2,
                faketlsDomain = "google.com",
            )

            ProxyPreset.WIFI -> _config.value.copy(
                connectionMode = "hybrid",
                cfNoTls = false,
                cfPriority = false,
                cfBalance = false,
                defaultDomains = true,
                tcpFallback = true,
                poolSize = 2,
                faketlsDomain = "google.com",
            )

            ProxyPreset.HARD_DPI -> _config.value.copy(
                connectionMode = "hybrid",
                cfNoTls = true,
                cfPriority = true,
                cfBalance = true,
                defaultDomains = true,
                tcpFallback = false,
                poolSize = 4,
                faketlsDomain = "yandex.ru",
            )
        }
        prefs.edit {
            putString(KEY_CONNECTION_MODE, next.connectionMode)
            putBoolean(KEY_CF_NO_TLS, next.cfNoTls)
            putBoolean(KEY_CF_PRIORITY, next.cfPriority)
            putBoolean(KEY_CF_BALANCE, next.cfBalance)
            putBoolean(KEY_DEFAULT_DOMAINS, next.defaultDomains)
            putBoolean(KEY_TCP_FALLBACK, next.tcpFallback)
            putInt(KEY_POOL_SIZE, next.poolSize)
            putString(KEY_FAKETLS_DOMAIN, next.faketlsDomain)
        }
        _config.value = next
    }

    fun updateConnectionMode(value: String) {
        prefs.edit { putString(KEY_CONNECTION_MODE, value) }
        _config.value = _config.value.copy(connectionMode = value)
    }

    fun updateFaketlsDomain(value: String) {
        prefs.edit { putString(KEY_FAKETLS_DOMAIN, value) }
        _config.value = _config.value.copy(faketlsDomain = value)
    }

    fun updateWorkerDomain(value: String) {
        prefs.edit { putString(KEY_WORKER_DOMAIN, value) }
        _config.value = _config.value.copy(workerDomain = value)
    }

    fun updatePoolSize(value: Int) {
        val safe = value.coerceIn(1, 16)
        prefs.edit { putInt(KEY_POOL_SIZE, safe) }
        _config.value = _config.value.copy(poolSize = safe)
    }

    fun updateSecret(value: String) {
        prefs.edit { putString(KEY_SECRET, value) }
        _config.value = _config.value.copy(secret = value)
    }

    fun regenerateSecret(): String {
        val newSecret = generateSecret()
        updateSecret(newSecret)
        return newSecret
    }

    fun updateTcpFallback(value: Boolean) {
        prefs.edit { putBoolean(KEY_TCP_FALLBACK, value) }
        _config.value = _config.value.copy(tcpFallback = value)
    }

    fun updateKeepAliveEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_KEEPALIVE_ENABLED, value) }
        _config.value = _config.value.copy(keepAliveEnabled = value)
    }

    fun updateKeepAliveMode(value: String) {
        prefs.edit { putString(KEY_KEEPALIVE_MODE, value) }
        _config.value = _config.value.copy(keepAliveMode = value)
    }

    fun updateKeepAliveProtectTelegram(value: Boolean) {
        prefs.edit { putBoolean(KEY_KEEPALIVE_PROTECT_TG, value) }
        _config.value = _config.value.copy(keepAliveProtectTelegram = value)
    }

    fun updateKeepAliveDisablePhantom(value: Boolean) {
        prefs.edit { putBoolean(KEY_KEEPALIVE_DISABLE_PHANTOM, value) }
        _config.value = _config.value.copy(keepAliveDisablePhantom = value)
    }

    fun updateKeepAliveOomLock(value: Boolean) {
        prefs.edit { putBoolean(KEY_KEEPALIVE_OOM_LOCK, value) }
        _config.value = _config.value.copy(keepAliveOomLock = value)
    }

    fun updateAutostart(value: Boolean) {
        prefs.edit { putBoolean(KEY_AUTOSTART, value) }
        _config.value = _config.value.copy(autostart = value)
    }

    fun updateCfNoTls(value: Boolean) {
        prefs.edit { putBoolean(KEY_CF_NO_TLS, value) }
        _config.value = _config.value.copy(cfNoTls = value)
    }

    fun updateCfPriority(value: Boolean) {
        prefs.edit { putBoolean(KEY_CF_PRIORITY, value) }
        _config.value = _config.value.copy(cfPriority = value)
    }

    fun updateCfBalance(value: Boolean) {
        prefs.edit { putBoolean(KEY_CF_BALANCE, value) }
        _config.value = _config.value.copy(cfBalance = value)
    }

    fun updateDefaultDomains(value: Boolean) {
        prefs.edit { putBoolean(KEY_DEFAULT_DOMAINS, value) }
        _config.value = _config.value.copy(defaultDomains = value)
    }

    fun updateCustomDomain(value: String) {
        prefs.edit { putString(KEY_CUSTOM_DOMAIN, value) }
        _config.value = _config.value.copy(customDomain = value)
    }

    fun updatePort(value: Int) {
        prefs.edit { putInt(KEY_PORT, value) }
        _config.value = _config.value.copy(port = value)
    }

    fun updateQuiet(value: Boolean) {
        prefs.edit { putBoolean(KEY_QUIET, value) }
        _config.value = _config.value.copy(quiet = value)
    }

    fun updateThemeMode(value: String) {
        prefs.edit { putString(KEY_THEME_MODE, value) }
        _config.value = _config.value.copy(themeMode = value)
    }

    fun updateLanSharing(value: Boolean) {
        prefs.edit { putBoolean(KEY_LAN_SHARING, value) }
        _config.value = _config.value.copy(lanSharing = value)
    }

    fun updateAutoReconnect(value: Boolean) {
        prefs.edit { putBoolean(KEY_AUTO_RECONNECT, value) }
        _config.value = _config.value.copy(autoReconnect = value)
    }

    fun updateFrontingDomain(value: String) {
        prefs.edit { putString(KEY_FRONTING_DOMAIN, value) }
        _config.value = _config.value.copy(frontingDomain = value)
    }

    fun updateUpstreamMtproto(value: String) {
        prefs.edit { putString(KEY_UPSTREAM_MTPROTO, value) }
        _config.value = _config.value.copy(upstreamMtproto = value)
    }

    fun updateOutboundProxy(value: String) {
        prefs.edit { putString(KEY_OUTBOUND_PROXY, value) }
        _config.value = _config.value.copy(outboundProxy = value)
    }

    companion object {
        const val PREFS_NAME = "tg_ws_proxy_settings"
        const val KEY_AUTOSTART = "autostart"
        const val KEY_CONNECTION_MODE = "connection_mode"
        const val KEY_CF_NO_TLS = "cf_no_tls"
        const val KEY_CF_PRIORITY = "cf_priority"
        const val KEY_CF_BALANCE = "cf_balance"
        const val KEY_TCP_FALLBACK = "tcp_fallback"
        const val KEY_DEFAULT_DOMAINS = "default_domains"
        const val KEY_CUSTOM_DOMAIN = "custom_domain"
        const val KEY_WORKER_DOMAIN = "worker_domain"
        const val KEY_FAKETLS_DOMAIN = "faketls_domain"
        const val KEY_POOL_SIZE = "pool_size"
        const val KEY_PORT = "port"
        const val KEY_SECRET = "secret"
        const val KEY_QUIET = "quiet"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_KEEPALIVE_ENABLED = "keepalive_enabled"
        const val KEY_KEEPALIVE_MODE = "keepalive_mode"
        const val KEY_KEEPALIVE_PROTECT_TG = "keepalive_protect_tg"
        const val KEY_KEEPALIVE_DISABLE_PHANTOM = "keepalive_disable_phantom"
        const val KEY_KEEPALIVE_OOM_LOCK = "keepalive_oom_lock"
        const val KEY_WELCOME_BANNER_DISMISSED = "welcome_banner_dismissed"
        const val KEY_LAN_SHARING = "lan_sharing"
        const val KEY_AUTO_RECONNECT = "auto_reconnect"
        const val KEY_FRONTING_DOMAIN = "fronting_domain"
        const val KEY_UPSTREAM_MTPROTO = "upstream_mtproto"
        const val KEY_OUTBOUND_PROXY = "outbound_proxy"

        fun generateSecret(): String {
            val bytes = ByteArray(16)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun getSavedArgs(context: Context): String {
            val repo = ProxySettingsRepository(context)
            return repo.config.value.buildCliArgs()
        }

        fun isAutostartEnabled(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getBoolean(KEY_AUTOSTART, false)
        }

        fun isAutoReconnectEnabled(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getBoolean(KEY_AUTO_RECONNECT, true)
        }
    }
}
