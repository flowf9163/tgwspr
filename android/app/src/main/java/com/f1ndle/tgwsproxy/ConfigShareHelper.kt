package com.f1ndle.tgwsproxy

import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder

data class ImportedConfig(
    val connectionMode: String? = null,
    val cfNoTls: Boolean? = null,
    val cfPriority: Boolean? = null,
    val cfBalance: Boolean? = null,
    val tcpFallback: Boolean? = null,
    val defaultDomains: Boolean? = null,
    val customDomain: String? = null,
    val workerDomain: String? = null,
    val faketlsDomain: String? = null,
    val poolSize: Int? = null,
    val port: Int? = null,
    val frontingDomain: String? = null,
    val cfIp: String? = null,
    val dohMode: String? = null,
    val upstreamMtproto: String? = null,
)

object ConfigShareHelper {
    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun dec(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (_: Throwable) {
        value
    }

    /**
     * Build a compact shareable `tgws://config?...` link.
     * Deliberately excludes the user's private MTProto secret and outbound proxy credentials.
     */
    fun exportToUri(config: ProxyConfigData): String {
        val params = mutableListOf(
            "v=1",
            "mode=${enc(config.connectionMode)}",
            "cf_no_tls=${if (config.cfNoTls) 1 else 0}",
            "cf_priority=${if (config.cfPriority) 1 else 0}",
            "cf_balance=${if (config.cfBalance) 1 else 0}",
            "tcp_fallback=${if (config.tcpFallback) 1 else 0}",
            "default_domains=${if (config.defaultDomains) 1 else 0}",
            "pool=${config.poolSize.coerceIn(1, 16)}",
            "port=${config.port.coerceIn(1, 65535)}",
        )
        if (config.faketlsDomain.isNotBlank()) params.add("faketls=${enc(config.faketlsDomain.trim())}")
        if (config.customDomain.isNotBlank()) params.add("domain=${enc(config.customDomain.trim())}")
        if (config.workerDomain.isNotBlank()) params.add("worker=${enc(config.workerDomain.trim())}")
        if (config.frontingDomain.isNotBlank()) params.add("fronting=${enc(config.frontingDomain.trim())}")
        if (config.cfIp.isNotBlank()) params.add("cf_ip=${enc(config.cfIp.trim())}")
        if (config.dohMode.isNotBlank() && config.dohMode != "off") params.add("doh=${enc(config.dohMode.trim())}")
        if (config.upstreamMtproto.isNotBlank()) params.add("upstream=${enc(config.upstreamMtproto.trim())}")
        return "tgws://config?${params.joinToString("&")}"
    }

    /**
     * Build human-readable JSON config (without private MTProto secret or outbound proxy passwords).
     */
    fun exportToJson(config: ProxyConfigData): String {
        val obj = JSONObject()
        obj.put("schema", 1)
        obj.put("connectionMode", config.connectionMode)
        obj.put("port", config.port)
        obj.put("faketlsDomain", config.faketlsDomain)
        obj.put("cfNoTls", config.cfNoTls)
        obj.put("cfPriority", config.cfPriority)
        obj.put("cfBalance", config.cfBalance)
        obj.put("tcpFallback", config.tcpFallback)
        obj.put("defaultDomains", config.defaultDomains)
        obj.put("customDomain", config.customDomain)
        obj.put("workerDomain", config.workerDomain)
        obj.put("poolSize", config.poolSize)
        obj.put("frontingDomain", config.frontingDomain)
        obj.put("cfIp", config.cfIp)
        obj.put("dohMode", config.dohMode)
        if (config.upstreamMtproto.isNotBlank()) {
            obj.put("upstreamMtproto", config.upstreamMtproto)
        }
        return obj.toString(2)
    }

    /**
     * Parse either a `tgws://config?...` URI or a JSON config blob.
     */
    fun parseImport(rawInput: String): ImportedConfig? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("tgws://", ignoreCase = true)) {
            return parseUri(trimmed)
        }
        if (trimmed.startsWith("{")) {
            return parseJson(trimmed)
        }
        // Try extracting a tgws:// link embedded inside a message/post from Telegram channel.
        val match = Regex("""tgws://config\?[^\s]+""", RegexOption.IGNORE_CASE).find(trimmed)
        if (match != null) {
            return parseUri(match.value)
        }
        return null
    }

    private fun parseUri(uriStr: String): ImportedConfig? {
        val query = uriStr.substringAfter('?', "")
        if (query.isBlank()) return null
        val map = mutableMapOf<String, String>()
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val key = pair.substring(0, eq).lowercase()
                val value = dec(pair.substring(eq + 1))
                map[key] = value
            }
        }
        if (map.isEmpty()) return null
        fun boolOf(k: String): Boolean? = map[k]?.let { it == "1" || it.equals("true", ignoreCase = true) }

        return ImportedConfig(
            connectionMode = map["mode"]?.takeIf { it in listOf("hybrid", "mtproto", "socks5") },
            cfNoTls = boolOf("cf_no_tls"),
            cfPriority = boolOf("cf_priority"),
            cfBalance = boolOf("cf_balance"),
            tcpFallback = boolOf("tcp_fallback"),
            defaultDomains = boolOf("default_domains"),
            customDomain = map["domain"],
            workerDomain = map["worker"],
            faketlsDomain = map["faketls"],
            poolSize = map["pool"]?.toIntOrNull()?.coerceIn(1, 16),
            port = map["port"]?.toIntOrNull()?.takeIf { it in 1..65535 },
            frontingDomain = map["fronting"],
            cfIp = map["cf_ip"],
            dohMode = map["doh"],
            upstreamMtproto = map["upstream"],
        )
    }

    private fun parseJson(jsonStr: String): ImportedConfig? {
        return try {
            val obj = JSONObject(jsonStr)
            ImportedConfig(
                connectionMode = obj.optString("connectionMode", "").takeIf { it in listOf("hybrid", "mtproto", "socks5") },
                cfNoTls = if (obj.has("cfNoTls")) obj.optBoolean("cfNoTls") else null,
                cfPriority = if (obj.has("cfPriority")) obj.optBoolean("cfPriority") else null,
                cfBalance = if (obj.has("cfBalance")) obj.optBoolean("cfBalance") else null,
                tcpFallback = if (obj.has("tcpFallback")) obj.optBoolean("tcpFallback") else null,
                defaultDomains = if (obj.has("defaultDomains")) obj.optBoolean("defaultDomains") else null,
                customDomain = if (obj.has("customDomain")) obj.optString("customDomain") else null,
                workerDomain = if (obj.has("workerDomain")) obj.optString("workerDomain") else null,
                faketlsDomain = if (obj.has("faketlsDomain")) obj.optString("faketlsDomain") else null,
                poolSize = if (obj.has("poolSize")) obj.optInt("poolSize").coerceIn(1, 16) else null,
                port = if (obj.has("port")) obj.optInt("port").takeIf { it in 1..65535 } else null,
                frontingDomain = if (obj.has("frontingDomain")) obj.optString("frontingDomain") else null,
                cfIp = if (obj.has("cfIp")) obj.optString("cfIp") else null,
                dohMode = if (obj.has("dohMode")) obj.optString("dohMode") else null,
                upstreamMtproto = if (obj.has("upstreamMtproto")) obj.optString("upstreamMtproto") else null,
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun summarize(imported: ImportedConfig): String {
        val lines = mutableListOf<String>()
        imported.connectionMode?.let { lines.add("• Режим: $it") }
        imported.port?.let { lines.add("• Порт: $it") }
        imported.cfNoTls?.let { lines.add("• CF WS/80 (без TLS): ${if (it) "Вкл" else "Выкл"}") }
        imported.cfPriority?.let { lines.add("• Приоритет CF: ${if (it) "Вкл" else "Выкл"}") }
        imported.cfBalance?.let { lines.add("• Ротация CF: ${if (it) "Вкл" else "Выкл"}") }
        imported.tcpFallback?.let { lines.add("• TCP-резерв: ${if (it) "Вкл" else "Выкл"}") }
        imported.customDomain?.takeIf { it.isNotBlank() }?.let { lines.add("• CF-домен: $it") }
        imported.workerDomain?.takeIf { it.isNotBlank() }?.let { lines.add("• CF Worker: $it") }
        imported.cfIp?.takeIf { it.isNotBlank() }?.let { lines.add("• Clean CF IP: $it") }
        imported.dohMode?.takeIf { it.isNotBlank() && it != "off" }?.let { lines.add("• DoH: $it") }
        imported.frontingDomain?.takeIf { it.isNotBlank() }?.let { lines.add("• Fronting SNI: $it") }
        imported.faketlsDomain?.takeIf { it.isNotBlank() }?.let { lines.add("• FakeTLS: $it") }
        imported.poolSize?.let { lines.add("• Пул: $it") }
        if (lines.isEmpty()) {
            lines.add("• Базовые параметры конфигурации")
        }
        return lines.joinToString("\n")
    }
}
