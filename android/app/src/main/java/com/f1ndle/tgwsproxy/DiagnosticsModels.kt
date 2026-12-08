package com.f1ndle.tgwsproxy

data class ProbeResult(
    val kind: String,
    val target: String,
    val ok: Boolean,
    val latencyMs: Long?,
    val detail: String,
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
}
