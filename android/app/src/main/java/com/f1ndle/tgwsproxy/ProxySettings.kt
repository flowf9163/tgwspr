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
    val autoSwitchPreset: Boolean = false,
    val autoOpenTelegram: Boolean = false,
    val frontingDomain: String = "",
    val upstreamMtproto: String = "",
    val outboundProxy: String = "",
    val cfIp: String = "",
    val dohMode: String = "off",
    val watchdogEnabled: Boolean = true,
    val preconnectEnabled: Boolean = true,
    val preferIpv6: Boolean = false,
    val tlsFragEnabled: Boolean = false,
    val cfRaceEnabled: Boolean = false,
    val compactMode: Boolean = false,
    val accentColor: String = "blue",
    val autoPauseOnVpn: Boolean = false,
    val extraSecrets: String = "",
    val wsConnectTimeout: Int = 10,
    val cfConnectTimeout: Int = 10,
    val cfFailCooldown: Int = 60,
    val poolMaxAge: Int = 55,
    val maxConnections: Int = 0,
    val skipTlsVerify: Boolean = false,
    val updateChannel: String = "stable",
    val activeProfileName: String = "",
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

        val allSecrets = buildList {
            if (secret.isNotBlank()) add(secret.trim())
            extraSecretsList().forEach { extra ->
                if (extra != secret.trim()) add(extra)
            }
        }
        if (allSecrets.isNotEmpty()) {
            parts.add("--secret")
            parts.add(quoteIfNeeded(allSecrets.joinToString(",")))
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

        if (cfIp.isNotBlank()) {
            parts.add("--cf-ip")
            parts.add(quoteIfNeeded(cfIp))
        }

        if (dohMode.isNotBlank() && !dohMode.equals("off", ignoreCase = true)) {
            parts.add("--doh")
            parts.add(quoteIfNeeded(dohMode))
        }

        if (defaultDomains) {
            parts.add("--domains-url")
            parts.add(ProxySettingsRepository.OTA_DOMAINS_URL)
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

        if (watchdogEnabled) {
            parts.add("--watchdog")
        }

        if (preconnectEnabled) {
            parts.add("--preconnect")
        }

        if (preferIpv6) {
            parts.add("--prefer-ipv6")
        }

        if (tlsFragEnabled) {
            parts.add("--tls-frag")
        }

        if (cfRaceEnabled) {
            parts.add("--cf-race")
        }

        if (wsConnectTimeout != 10) {
            parts.add("--ws-connect-timeout")
            parts.add(wsConnectTimeout.coerceIn(2, 30).toString())
        }

        if (cfConnectTimeout != 10) {
            parts.add("--cf-connect-timeout")
            parts.add(cfConnectTimeout.coerceIn(2, 30).toString())
        }

        if (cfFailCooldown != 60) {
            parts.add("--cf-fail-cooldown")
            parts.add(cfFailCooldown.coerceIn(5, 600).toString())
        }

        if (poolMaxAge != 55) {
            parts.add("--pool-max-age")
            parts.add(poolMaxAge.coerceIn(10, 300).toString())
        }

        if (maxConnections > 0) {
            parts.add("--max-connections")
            parts.add(maxConnections.coerceIn(16, 2048).toString())
        }

        if (skipTlsVerify) {
            parts.add("--danger-accept-invalid-certs")
        }

        if (quiet) {
            parts.add("--quiet")
        }

        return parts.joinToString(" ")
    }

    fun extraSecretsList(): List<String> =
        extraSecrets.split(',', ' ', '\n')
            .map { it.trim().lowercase() }
            .filter { it.length >= 32 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' } }
            .distinct()

    fun expectedTgLinkForHostAndSecret(host: String, targetSecret: String): String {
        val linkSecret = if (faketlsDomain.isNotBlank()) {
            val domainHex = faketlsDomain.trim().toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }
            val cleanSecret = targetSecret.removePrefix("dd").removePrefix("ee")
            "ee$cleanSecret$domainHex"
        } else if (targetSecret.startsWith("dd") || targetSecret.startsWith("ee")) {
            targetSecret
        } else {
            "dd$targetSecret"
        }
        return "tg://proxy?server=$host&port=$port&secret=$linkSecret"
    }

    fun expectedTgLinkForHost(host: String): String =
        expectedTgLinkForHostAndSecret(host, secret)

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

    fun reload() {
        _config.value = loadConfig()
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
            autoSwitchPreset = prefs.getBoolean(KEY_AUTO_SWITCH_PRESET, false),
            autoOpenTelegram = prefs.getBoolean(KEY_AUTO_OPEN_TG, false),
            frontingDomain = prefs.getString(KEY_FRONTING_DOMAIN, "") ?: "",
            upstreamMtproto = prefs.getString(KEY_UPSTREAM_MTPROTO, "") ?: "",
            outboundProxy = prefs.getString(KEY_OUTBOUND_PROXY, "") ?: "",
            cfIp = prefs.getString(KEY_CF_IP, "") ?: "",
            dohMode = prefs.getString(KEY_DOH_MODE, "off") ?: "off",
            watchdogEnabled = prefs.getBoolean(KEY_WATCHDOG, true),
            preconnectEnabled = prefs.getBoolean(KEY_PRECONNECT, true),
            preferIpv6 = prefs.getBoolean(KEY_PREFER_IPV6, false),
            tlsFragEnabled = prefs.getBoolean(KEY_TLS_FRAG, false),
            cfRaceEnabled = prefs.getBoolean(KEY_CF_RACE, false),
            compactMode = prefs.getBoolean(KEY_COMPACT_MODE, false),
            accentColor = prefs.getString(KEY_ACCENT_COLOR, "blue") ?: "blue",
            autoPauseOnVpn = prefs.getBoolean(KEY_AUTO_PAUSE_VPN, false),
            extraSecrets = prefs.getString(KEY_EXTRA_SECRETS, "") ?: "",
            wsConnectTimeout = prefs.getInt(KEY_WS_TIMEOUT, 10),
            cfConnectTimeout = prefs.getInt(KEY_CF_TIMEOUT, 10),
            cfFailCooldown = prefs.getInt(KEY_CF_COOLDOWN, 60),
            poolMaxAge = prefs.getInt(KEY_POOL_MAX_AGE, 55),
            maxConnections = prefs.getInt(KEY_MAX_CONNECTIONS, 0),
            skipTlsVerify = prefs.getBoolean(KEY_SKIP_TLS_VERIFY, false),
            updateChannel = prefs.getString(KEY_UPDATE_CHANNEL, "stable") ?: "stable",
            activeProfileName = prefs.getString(KEY_ACTIVE_PROFILE, "") ?: "",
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
            putString(KEY_ACTIVE_PROFILE, "")
        }
        _config.value = next.copy(activeProfileName = "")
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

    fun updateCfIp(value: String) {
        prefs.edit { putString(KEY_CF_IP, value) }
        _config.value = _config.value.copy(cfIp = value)
    }

    fun updateDohMode(value: String) {
        prefs.edit { putString(KEY_DOH_MODE, value) }
        _config.value = _config.value.copy(dohMode = value)
    }

    fun updateAutoSwitchPreset(value: Boolean) {
        prefs.edit { putBoolean(KEY_AUTO_SWITCH_PRESET, value) }
        _config.value = _config.value.copy(autoSwitchPreset = value)
    }

    fun updateAutoOpenTelegram(value: Boolean) {
        prefs.edit { putBoolean(KEY_AUTO_OPEN_TG, value) }
        _config.value = _config.value.copy(autoOpenTelegram = value)
    }

    fun updateWatchdogEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_WATCHDOG, value) }
        _config.value = _config.value.copy(watchdogEnabled = value)
    }

    fun updatePreconnectEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_PRECONNECT, value) }
        _config.value = _config.value.copy(preconnectEnabled = value)
    }

    fun updatePreferIpv6(value: Boolean) {
        prefs.edit { putBoolean(KEY_PREFER_IPV6, value) }
        _config.value = _config.value.copy(preferIpv6 = value)
    }

    fun updateTlsFragEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_TLS_FRAG, value) }
        _config.value = _config.value.copy(tlsFragEnabled = value)
    }

    fun updateCompactMode(value: Boolean) {
        prefs.edit { putBoolean(KEY_COMPACT_MODE, value) }
        _config.value = _config.value.copy(compactMode = value)
    }

    fun updateCfRaceEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_CF_RACE, value) }
        _config.value = _config.value.copy(cfRaceEnabled = value)
    }

    fun updateAccentColor(value: String) {
        prefs.edit { putString(KEY_ACCENT_COLOR, value) }
        _config.value = _config.value.copy(accentColor = value)
    }

    fun updateAutoPauseOnVpn(value: Boolean) {
        prefs.edit { putBoolean(KEY_AUTO_PAUSE_VPN, value) }
        _config.value = _config.value.copy(autoPauseOnVpn = value)
    }

    fun updateExtraSecrets(value: String) {
        prefs.edit { putString(KEY_EXTRA_SECRETS, value) }
        _config.value = _config.value.copy(extraSecrets = value)
    }

    fun updateCoreTuning(
        wsTimeout: Int,
        cfTimeout: Int,
        cfCooldown: Int,
        poolMaxAge: Int,
        maxConns: Int,
        skipTlsVerify: Boolean,
    ) {
        val ws = wsTimeout.coerceIn(2, 30)
        val cf = cfTimeout.coerceIn(2, 30)
        val cd = cfCooldown.coerceIn(5, 600)
        val age = poolMaxAge.coerceIn(10, 300)
        val mc = maxConns.coerceIn(0, 2048)
        prefs.edit {
            putInt(KEY_WS_TIMEOUT, ws)
            putInt(KEY_CF_TIMEOUT, cf)
            putInt(KEY_CF_COOLDOWN, cd)
            putInt(KEY_POOL_MAX_AGE, age)
            putInt(KEY_MAX_CONNECTIONS, mc)
            putBoolean(KEY_SKIP_TLS_VERIFY, skipTlsVerify)
        }
        _config.value = _config.value.copy(
            wsConnectTimeout = ws,
            cfConnectTimeout = cf,
            cfFailCooldown = cd,
            poolMaxAge = age,
            maxConnections = mc,
            skipTlsVerify = skipTlsVerify,
        )
    }

    fun updateUpdateChannel(value: String) {
        val safe = if (value == "beta") "beta" else "stable"
        prefs.edit { putString(KEY_UPDATE_CHANNEL, safe) }
        _config.value = _config.value.copy(updateChannel = safe)
    }

    fun applyProfile(profile: SavedProfile) {
        val next = _config.value.copy(
            connectionMode = profile.connectionMode,
            cfNoTls = profile.cfNoTls,
            cfPriority = profile.cfPriority,
            cfBalance = profile.cfBalance,
            tcpFallback = profile.tcpFallback,
            defaultDomains = profile.defaultDomains,
            customDomain = profile.customDomain,
            workerDomain = profile.workerDomain,
            faketlsDomain = profile.faketlsDomain,
            poolSize = profile.poolSize,
            port = profile.port,
            frontingDomain = profile.frontingDomain,
            upstreamMtproto = profile.upstreamMtproto,
            outboundProxy = profile.outboundProxy,
            cfIp = profile.cfIp,
            dohMode = profile.dohMode,
            watchdogEnabled = profile.watchdogEnabled,
            preconnectEnabled = profile.preconnectEnabled,
            preferIpv6 = profile.preferIpv6,
            tlsFragEnabled = profile.tlsFragEnabled,
            activeProfileName = profile.name,
        )
        prefs.edit {
            putString(KEY_CONNECTION_MODE, next.connectionMode)
            putBoolean(KEY_CF_NO_TLS, next.cfNoTls)
            putBoolean(KEY_CF_PRIORITY, next.cfPriority)
            putBoolean(KEY_CF_BALANCE, next.cfBalance)
            putBoolean(KEY_TCP_FALLBACK, next.tcpFallback)
            putBoolean(KEY_DEFAULT_DOMAINS, next.defaultDomains)
            putString(KEY_CUSTOM_DOMAIN, next.customDomain)
            putString(KEY_WORKER_DOMAIN, next.workerDomain)
            putString(KEY_FAKETLS_DOMAIN, next.faketlsDomain)
            putInt(KEY_POOL_SIZE, next.poolSize)
            putInt(KEY_PORT, next.port)
            putString(KEY_FRONTING_DOMAIN, next.frontingDomain)
            putString(KEY_UPSTREAM_MTPROTO, next.upstreamMtproto)
            putString(KEY_OUTBOUND_PROXY, next.outboundProxy)
            putString(KEY_CF_IP, next.cfIp)
            putString(KEY_DOH_MODE, next.dohMode)
            putBoolean(KEY_WATCHDOG, next.watchdogEnabled)
            putBoolean(KEY_PRECONNECT, next.preconnectEnabled)
            putBoolean(KEY_PREFER_IPV6, next.preferIpv6)
            putBoolean(KEY_TLS_FRAG, next.tlsFragEnabled)
            putString(KEY_ACTIVE_PROFILE, next.activeProfileName)
        }
        _config.value = next
    }

    fun importConfig(imported: ImportedConfig) {
        val current = _config.value
        val next = current.copy(
            connectionMode = imported.connectionMode ?: current.connectionMode,
            cfNoTls = imported.cfNoTls ?: current.cfNoTls,
            cfPriority = imported.cfPriority ?: current.cfPriority,
            cfBalance = imported.cfBalance ?: current.cfBalance,
            tcpFallback = imported.tcpFallback ?: current.tcpFallback,
            defaultDomains = imported.defaultDomains ?: current.defaultDomains,
            customDomain = imported.customDomain ?: current.customDomain,
            workerDomain = imported.workerDomain ?: current.workerDomain,
            faketlsDomain = imported.faketlsDomain ?: current.faketlsDomain,
            poolSize = imported.poolSize ?: current.poolSize,
            port = imported.port ?: current.port,
            frontingDomain = imported.frontingDomain ?: current.frontingDomain,
            cfIp = imported.cfIp ?: current.cfIp,
            dohMode = imported.dohMode ?: current.dohMode,
            upstreamMtproto = imported.upstreamMtproto ?: current.upstreamMtproto,
        )
        prefs.edit {
            putString(KEY_CONNECTION_MODE, next.connectionMode)
            putBoolean(KEY_CF_NO_TLS, next.cfNoTls)
            putBoolean(KEY_CF_PRIORITY, next.cfPriority)
            putBoolean(KEY_CF_BALANCE, next.cfBalance)
            putBoolean(KEY_TCP_FALLBACK, next.tcpFallback)
            putBoolean(KEY_DEFAULT_DOMAINS, next.defaultDomains)
            putString(KEY_CUSTOM_DOMAIN, next.customDomain)
            putString(KEY_WORKER_DOMAIN, next.workerDomain)
            putString(KEY_FAKETLS_DOMAIN, next.faketlsDomain)
            putInt(KEY_POOL_SIZE, next.poolSize)
            putInt(KEY_PORT, next.port)
            putString(KEY_FRONTING_DOMAIN, next.frontingDomain)
            putString(KEY_CF_IP, next.cfIp)
            putString(KEY_DOH_MODE, next.dohMode)
            putString(KEY_UPSTREAM_MTPROTO, next.upstreamMtproto)
        }
        _config.value = next
    }

    fun resetToDefaults() {
        val preservedSecret = _config.value.secret
        val preservedTheme = _config.value.themeMode
        val defaults = ProxyConfigData(
            secret = preservedSecret,
            themeMode = preservedTheme,
        )
        prefs.edit {
            putBoolean(KEY_AUTOSTART, defaults.autostart)
            putString(KEY_CONNECTION_MODE, defaults.connectionMode)
            putBoolean(KEY_CF_NO_TLS, defaults.cfNoTls)
            putBoolean(KEY_CF_PRIORITY, defaults.cfPriority)
            putBoolean(KEY_CF_BALANCE, defaults.cfBalance)
            putBoolean(KEY_TCP_FALLBACK, defaults.tcpFallback)
            putBoolean(KEY_DEFAULT_DOMAINS, defaults.defaultDomains)
            putString(KEY_CUSTOM_DOMAIN, defaults.customDomain)
            putString(KEY_WORKER_DOMAIN, defaults.workerDomain)
            putString(KEY_FAKETLS_DOMAIN, defaults.faketlsDomain)
            putInt(KEY_POOL_SIZE, defaults.poolSize)
            putInt(KEY_PORT, defaults.port)
            putBoolean(KEY_QUIET, defaults.quiet)
            putBoolean(KEY_LAN_SHARING, defaults.lanSharing)
            putBoolean(KEY_AUTO_RECONNECT, defaults.autoReconnect)
            putBoolean(KEY_AUTO_SWITCH_PRESET, defaults.autoSwitchPreset)
            putBoolean(KEY_AUTO_OPEN_TG, defaults.autoOpenTelegram)
            putString(KEY_FRONTING_DOMAIN, defaults.frontingDomain)
            putString(KEY_UPSTREAM_MTPROTO, defaults.upstreamMtproto)
            putString(KEY_OUTBOUND_PROXY, defaults.outboundProxy)
            putString(KEY_CF_IP, defaults.cfIp)
            putString(KEY_DOH_MODE, defaults.dohMode)
            putBoolean(KEY_WATCHDOG, defaults.watchdogEnabled)
            putBoolean(KEY_PRECONNECT, defaults.preconnectEnabled)
            putBoolean(KEY_PREFER_IPV6, defaults.preferIpv6)
            putBoolean(KEY_TLS_FRAG, defaults.tlsFragEnabled)
            putBoolean(KEY_CF_RACE, defaults.cfRaceEnabled)
            putBoolean(KEY_COMPACT_MODE, defaults.compactMode)
            putBoolean(KEY_AUTO_PAUSE_VPN, defaults.autoPauseOnVpn)
            putInt(KEY_WS_TIMEOUT, defaults.wsConnectTimeout)
            putInt(KEY_CF_TIMEOUT, defaults.cfConnectTimeout)
            putInt(KEY_CF_COOLDOWN, defaults.cfFailCooldown)
            putInt(KEY_POOL_MAX_AGE, defaults.poolMaxAge)
            putInt(KEY_MAX_CONNECTIONS, defaults.maxConnections)
            putBoolean(KEY_SKIP_TLS_VERIFY, defaults.skipTlsVerify)
            putString(KEY_ACTIVE_PROFILE, "")
        }
        _config.value = defaults
    }

    companion object {
        const val OTA_DOMAINS_URL = "https://ota.f1ndle.biz/api/domains.txt"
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
        const val KEY_AUTO_SWITCH_PRESET = "auto_switch_preset"
        const val KEY_AUTO_OPEN_TG = "auto_open_tg"
        const val KEY_FRONTING_DOMAIN = "fronting_domain"
        const val KEY_UPSTREAM_MTPROTO = "upstream_mtproto"
        const val KEY_OUTBOUND_PROXY = "outbound_proxy"
        const val KEY_CF_IP = "cf_ip"
        const val KEY_DOH_MODE = "doh_mode"
        const val KEY_WATCHDOG = "watchdog_enabled"
        const val KEY_PRECONNECT = "preconnect_enabled"
        const val KEY_PREFER_IPV6 = "prefer_ipv6"
        const val KEY_TLS_FRAG = "tls_frag_enabled"
        const val KEY_CF_RACE = "cf_race_enabled"
        const val KEY_COMPACT_MODE = "compact_mode"
        const val KEY_ACCENT_COLOR = "accent_color"
        const val KEY_AUTO_PAUSE_VPN = "auto_pause_on_vpn"
        const val KEY_EXTRA_SECRETS = "extra_lan_secrets"
        const val KEY_WS_TIMEOUT = "ws_connect_timeout"
        const val KEY_CF_TIMEOUT = "cf_connect_timeout"
        const val KEY_CF_COOLDOWN = "cf_fail_cooldown"
        const val KEY_POOL_MAX_AGE = "pool_max_age"
        const val KEY_MAX_CONNECTIONS = "max_connections"
        const val KEY_SKIP_TLS_VERIFY = "skip_tls_verify"
        const val KEY_UPDATE_CHANNEL = "update_channel"
        const val KEY_ACTIVE_PROFILE = "active_profile_name"

        fun isAutoPauseOnVpnEnabled(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getBoolean(KEY_AUTO_PAUSE_VPN, false)
        }

        fun getUpdateChannel(context: Context): String {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getString(KEY_UPDATE_CHANNEL, "stable") ?: "stable"
        }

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

        fun isAutoSwitchPresetEnabled(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getBoolean(KEY_AUTO_SWITCH_PRESET, false)
        }
    }
}
