package com.f1ndle.tgwsproxy

data class ProbeResult(
    val kind: String,
    val target: String,
    val ok: Boolean,
    val latencyMs: Long?,
    val detail: String,
)

data class CfIpScanResult(
    val ip: String,
    val ok: Boolean,
    val latencyMs: Long?,
    val detail: String,
)

data class SpeedTestReport(
    val ok: Boolean,
    val rttMs: Long,
    val speedKbps: Long,
    val bytesDownloaded: Long,
    val throttled: Boolean,
    val detail: String,
)

data class SniProbeResult(
    val host: String,
    val ok: Boolean,
    val latencyMs: Long?,
    val detail: String,
)

data class AutoTuneReport(
    val ok: Boolean,
    val bestDomain: String,
    val cfIpsCsv: String,
    val cfNoTls: Boolean,
    val bestRttMs: Long,
    val speedKbps: Long,
    val throttled: Boolean,
    val summary: String,
)

object DiagnosticsParser {
    fun parseTsv(raw: String): List<ProbeResult> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size < 5) return@mapNotNull null
                val ok = parts[2] == "1"
                val latency = parts[3].toLongOrNull()?.takeIf { ok }
                ProbeResult(
                    kind = parts[0],
                    target = parts[1],
                    ok = ok,
                    latencyMs = latency,
                    detail = parts[4],
                )
            }
            .toList()
    }

    fun parseCfScanTsv(raw: String): List<CfIpScanResult> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size < 4) return@mapNotNull null
                val ok = parts[1] == "1"
                val latency = parts[2].toLongOrNull()?.takeIf { ok }
                CfIpScanResult(
                    ip = parts[0],
                    ok = ok,
                    latencyMs = latency,
                    detail = parts[3],
                )
            }
            .toList()
    }

    fun parseSpeedTestTsv(raw: String): SpeedTestReport? {
        val line = raw.trim().lineSequence().firstOrNull()?.trim().orEmpty()
        if (line.isEmpty()) return null
        val parts = line.split('\t')
        if (parts.size < 6) return null
        return SpeedTestReport(
            ok = parts[0] == "1",
            rttMs = parts[1].toLongOrNull() ?: 0L,
            speedKbps = parts[2].toLongOrNull() ?: 0L,
            bytesDownloaded = parts[3].toLongOrNull() ?: 0L,
            throttled = parts[4] == "1",
            detail = parts[5],
        )
    }

    fun parseSniProbeTsv(raw: String): List<SniProbeResult> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size < 4) return@mapNotNull null
                val ok = parts[1] == "1"
                val latency = parts[2].toLongOrNull()?.takeIf { ok }
                SniProbeResult(
                    host = parts[0],
                    ok = ok,
                    latencyMs = latency,
                    detail = parts[3],
                )
            }
            .toList()
    }

    fun parseAutoTuneTsv(raw: String): AutoTuneReport? {
        val line = raw.trim().lineSequence().firstOrNull()?.trim().orEmpty()
        if (line.isEmpty()) return null
        val parts = line.split('\t')
        if (parts.size < 8) return null
        return AutoTuneReport(
            ok = parts[0] == "1",
            bestDomain = parts[1].trim(),
            cfIpsCsv = parts[2].trim(),
            cfNoTls = parts[3] == "1",
            bestRttMs = parts[4].toLongOrNull() ?: 0L,
            speedKbps = parts[5].toLongOrNull() ?: 0L,
            throttled = parts[6] == "1",
            summary = parts[7],
        )
    }
}
