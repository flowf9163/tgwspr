package com.f1ndle.tgwsproxy

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class SavedProfile(
    val id: String,
    val name: String,
    val connectionMode: String,
    val cfNoTls: Boolean,
    val cfPriority: Boolean,
    val cfBalance: Boolean,
    val tcpFallback: Boolean,
    val defaultDomains: Boolean,
    val customDomain: String,
    val workerDomain: String,
    val faketlsDomain: String,
    val poolSize: Int,
    val port: Int,
    val frontingDomain: String,
    val upstreamMtproto: String,
    val outboundProxy: String,
    val cfIp: String,
    val dohMode: String,
    val watchdogEnabled: Boolean,
    val preconnectEnabled: Boolean,
    val preferIpv6: Boolean,
    val tlsFragEnabled: Boolean,
)

object ProfilesManager {
    private const val PREFS_NAME = "tgws_profiles"
    private const val KEY_PROFILES_JSON = "profiles_json"

    fun loadProfiles(context: Context): List<SavedProfile> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PROFILES_JSON, null)
            ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").ifBlank { UUID.randomUUID().toString() }
                    val name = o.optString("name", "").trim()
                    if (name.isEmpty()) continue
                    add(
                        SavedProfile(
                            id = id,
                            name = name,
                            connectionMode = o.optString("connectionMode", "hybrid"),
                            cfNoTls = o.optBoolean("cfNoTls", true),
                            cfPriority = o.optBoolean("cfPriority", true),
                            cfBalance = o.optBoolean("cfBalance", false),
                            tcpFallback = o.optBoolean("tcpFallback", true),
                            defaultDomains = o.optBoolean("defaultDomains", true),
                            customDomain = o.optString("customDomain", ""),
                            workerDomain = o.optString("workerDomain", ""),
                            faketlsDomain = o.optString("faketlsDomain", "google.com"),
                            poolSize = o.optInt("poolSize", 1).coerceIn(1, 16),
                            port = o.optInt("port", 1443).coerceIn(1, 65535),
                            frontingDomain = o.optString("frontingDomain", ""),
                            upstreamMtproto = o.optString("upstreamMtproto", ""),
                            outboundProxy = o.optString("outboundProxy", ""),
                            cfIp = o.optString("cfIp", ""),
                            dohMode = o.optString("dohMode", "off"),
                            watchdogEnabled = o.optBoolean("watchdogEnabled", true),
                            preconnectEnabled = o.optBoolean("preconnectEnabled", true),
                            preferIpv6 = o.optBoolean("preferIpv6", false),
                            tlsFragEnabled = o.optBoolean("tlsFragEnabled", false),
                        ),
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun persistProfiles(context: Context, list: List<SavedProfile>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("connectionMode", p.connectionMode)
                    put("cfNoTls", p.cfNoTls)
                    put("cfPriority", p.cfPriority)
                    put("cfBalance", p.cfBalance)
                    put("tcpFallback", p.tcpFallback)
                    put("defaultDomains", p.defaultDomains)
                    put("customDomain", p.customDomain)
                    put("workerDomain", p.workerDomain)
                    put("faketlsDomain", p.faketlsDomain)
                    put("poolSize", p.poolSize)
                    put("port", p.port)
                    put("frontingDomain", p.frontingDomain)
                    put("upstreamMtproto", p.upstreamMtproto)
                    put("outboundProxy", p.outboundProxy)
                    put("cfIp", p.cfIp)
                    put("dohMode", p.dohMode)
                    put("watchdogEnabled", p.watchdogEnabled)
                    put("preconnectEnabled", p.preconnectEnabled)
                    put("preferIpv6", p.preferIpv6)
                    put("tlsFragEnabled", p.tlsFragEnabled)
                },
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_PROFILES_JSON, arr.toString())
        }
    }

    fun saveCurrentAsProfile(context: Context, name: String, config: ProxyConfigData): List<SavedProfile> {
        val cleanName = name.trim().take(32)
        if (cleanName.isEmpty()) return loadProfiles(context)
        val current = loadProfiles(context).toMutableList()
        val existingIdx = current.indexOfFirst { it.name.equals(cleanName, ignoreCase = true) }
        val profile = SavedProfile(
            id = if (existingIdx >= 0) current[existingIdx].id else UUID.randomUUID().toString(),
            name = cleanName,
            connectionMode = config.connectionMode,
            cfNoTls = config.cfNoTls,
            cfPriority = config.cfPriority,
            cfBalance = config.cfBalance,
            tcpFallback = config.tcpFallback,
            defaultDomains = config.defaultDomains,
            customDomain = config.customDomain,
            workerDomain = config.workerDomain,
            faketlsDomain = config.faketlsDomain,
            poolSize = config.poolSize,
            port = config.port,
            frontingDomain = config.frontingDomain,
            upstreamMtproto = config.upstreamMtproto,
            outboundProxy = config.outboundProxy,
            cfIp = config.cfIp,
            dohMode = config.dohMode,
            watchdogEnabled = config.watchdogEnabled,
            preconnectEnabled = config.preconnectEnabled,
            preferIpv6 = config.preferIpv6,
            tlsFragEnabled = config.tlsFragEnabled,
        )
        if (existingIdx >= 0) {
            current[existingIdx] = profile
        } else {
            current.add(0, profile)
        }
        persistProfiles(context, current.take(20))
        return loadProfiles(context)
    }

    fun deleteProfile(context: Context, id: String): List<SavedProfile> {
        val next = loadProfiles(context).filterNot { it.id == id }
        persistProfiles(context, next)
        return next
    }

    fun findByName(context: Context, name: String): SavedProfile? =
        loadProfiles(context).firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
}
