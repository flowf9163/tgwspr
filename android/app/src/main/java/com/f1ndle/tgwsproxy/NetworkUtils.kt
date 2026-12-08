package com.f1ndle.tgwsproxy

import android.os.Build
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URLDecoder
import java.util.Locale

object NetworkUtils {
    /**
     * Find the device's best local LAN IPv4 address (preferring Wi-Fi / hotspot / Ethernet
     * interfaces) so other devices on the same network can connect when LAN sharing is enabled.
     */
    fun detectLocalIpv4(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            var fallbackIp: String? = null
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase(Locale.ROOT)
                if (name.startsWith("tun") || name.startsWith("wg") || name.startsWith("dummy")) {
                    continue
                }
                val isPreferredLan = name.startsWith("wlan") ||
                    name.startsWith("ap") ||
                    name.startsWith("swlan") ||
                    name.startsWith("eth") ||
                    name.startsWith("rndis")
                for (addr in iface.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (isPreferredLan) {
                            return ip
                        }
                        if (addr.isSiteLocalAddress && fallbackIp == null) {
                            fallbackIp = ip
                        }
                    }
                }
            }
            fallbackIp
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Format byte count into a compact human-readable Russian string (Б / КБ / МБ / ГБ).
     */
    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe < 1024L) return "$safe Б"
        val kb = safe / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f КБ", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f МБ", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f ГБ", gb)
    }

    /**
     * Format transfer speed in bytes/sec into a compact string.
     */
    fun formatSpeed(bytesPerSec: Long): String {
        val safe = bytesPerSec.coerceAtLeast(0L)
        if (safe < 1024L) return "$safe Б/с"
        val kb = safe / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f КБ/с", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.1f МБ/с", mb)
    }

    /**
     * Format session uptime from `startedAtMs` to `nowMs` as `MM:SS` or `HH:MM:SS`.
     */
    fun formatUptime(startedAtMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (startedAtMs <= 0L) return "00:00"
        val totalSec = ((nowMs - startedAtMs) / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /**
     * Convert user-provided upstream MTProto proxy entries into comma-separated
     * `HOST:PORT:SECRET` values expected by `--mtproto-proxy`.
     *
     * Supports:
     * - Direct `host:port:secret`
     * - Telegram proxy links (`tg://proxy?server=...&port=...&secret=...` or `https://t.me/proxy?...`)
     * - Multiple entries separated by commas, newlines, or whitespace
     */
    fun normalizeMtprotoProxyList(raw: String): String {
        val entries = raw
            .split(',', '\n', '\r', ';', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { normalizeSingleMtprotoEntry(it) }
        return entries.joinToString(",")
    }

    private fun normalizeSingleMtprotoEntry(entry: String): String? {
        if (entry.startsWith("tg://proxy?", ignoreCase = true) ||
            entry.contains("t.me/proxy?", ignoreCase = true)
        ) {
            val query = entry.substringAfter('?', "")
            val params = mutableMapOf<String, String>()
            for (pair in query.split('&')) {
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val key = pair.substring(0, eq).lowercase(Locale.ROOT)
                    val value = try {
                        URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                    } catch (_: Throwable) {
                        pair.substring(eq + 1)
                    }
                    params[key] = value.trim()
                }
            }
            val server = params["server"].orEmpty()
            val port = params["port"].orEmpty()
            val secret = params["secret"].orEmpty()
            if (server.isNotEmpty() && port.toIntOrNull() != null && secret.isNotEmpty()) {
                return "$server:$port:$secret"
            }
            return null
        }

        // Expect HOST:PORT:SECRET
        val lastColon = entry.lastIndexOf(':')
        if (lastColon <= 0) return null
        val prevColon = entry.lastIndexOf(':', lastColon - 1)
        if (prevColon <= 0) return null
        val host = entry.substring(0, prevColon).trim()
        val port = entry.substring(prevColon + 1, lastColon).trim()
        val secret = entry.substring(lastColon + 1).trim()
        if (host.isEmpty() || port.toIntOrNull() == null || secret.isEmpty()) return null
        return "$host:$port:$secret"
    }

    private val linkSecretRegex = Regex("""(secret=)[^\s&]+""", RegexOption.IGNORE_CASE)
    private val bannerSecretRegex = Regex("""(Secret:\s+)[0-9a-fA-F]+""")
    private val proxyAuthRegex = Regex("""((?:https?|socks5h?)://)([^:@/\s]+):([^@/\s]+)@""", RegexOption.IGNORE_CASE)

    /**
     * Produce a bug-report-ready log export with MTProto secrets and proxy credentials redacted.
     */
    fun sanitizeLogsForExport(
        logs: List<LogLine>,
        config: ProxyConfigData,
        appVersion: String,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("=== TG WS Proxy Diagnostic Report ===")
        sb.appendLine("App: $appVersion | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) | ${Build.MANUFACTURER} ${Build.MODEL}")
        sb.appendLine(
            "Mode: ${config.connectionMode} | Port: ${config.port} | LAN: ${config.lanSharing} | " +
                "CF-NoTLS: ${config.cfNoTls} | CF-Priority: ${config.cfPriority} | CF-Balance: ${config.cfBalance} | " +
                "TCP-Fallback: ${config.tcpFallback} | DefaultDomains: ${config.defaultDomains} | Pool: ${config.poolSize}",
        )
        if (config.customDomain.isNotBlank()) sb.appendLine("Custom CF domain: ${config.customDomain}")
        if (config.workerDomain.isNotBlank()) sb.appendLine("CF Worker: ${config.workerDomain}")
        if (config.frontingDomain.isNotBlank()) sb.appendLine("Fronting SNI: ${config.frontingDomain}")
        if (config.upstreamMtproto.isNotBlank()) sb.appendLine("Upstream MTProto: configured")
        if (config.outboundProxy.isNotBlank()) sb.appendLine("Outbound proxy: configured")
        sb.appendLine("=====================================")

        val cleanSecret = config.secret.removePrefix("dd").removePrefix("ee")
        for (entry in logs) {
            var line = entry.text
            if (config.secret.length >= 16) {
                line = line.replace(config.secret, "<REDACTED_SECRET>", ignoreCase = true)
            }
            if (cleanSecret.length >= 16) {
                line = line.replace(cleanSecret, "<REDACTED_SECRET>", ignoreCase = true)
            }
            line = linkSecretRegex.replace(line, "$1<REDACTED>")
            line = bannerSecretRegex.replace(line, "$1<REDACTED>")
            line = proxyAuthRegex.replace(line, "$1<REDACTED>@")
            sb.appendLine(line)
        }
        return sb.toString().trimEnd()
    }
}
