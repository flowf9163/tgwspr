package com.f1ndle.tgwsproxy

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class SpeedSample(
    val downBps: Long,
    val upBps: Long,
)

data class ProxyStatsData(
    val bytesUp: Long = 0L,
    val bytesDown: Long = 0L,
    val activeConnections: Int = 0,
    val totalConnections: Long = 0L,
    val startedAtMs: Long = 0L,
    val lastRoute: String = "",
    val lastDomain: String = "",
    val speedUpBps: Long = 0L,
    val speedDownBps: Long = 0L,
    val watchdogRecoveries: Long = 0L,
    val lastRttMs: Long = 0L,
)

/**
 * Process-wide state the service and the UI both read.
 *
 * Native callbacks land here so a configuration change cannot drop the
 * listener that `crates/android-jni/src/android.rs` calls by class name.
 */
object ProxyBridge {
    private val tgLinkRegex = Regex("""tg://proxy\?[^\s]+""")

    private val _logs = MutableSharedFlow<String>(extraBufferCapacity = 256)
    val logs: SharedFlow<String> = _logs.asSharedFlow()

    /**
     * Whether a proxy is up.
     *
     * `false` is a promise as much as a description.  The UI turns it straight
     * into a Start button, and the shim refuses a start while the previous run
     * is still winding down, so this may only drop once that run is startable
     * again — every writer below owes it that.
     */
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _tgLink = MutableStateFlow<String?>(null)
    val tgLink: StateFlow<String?> = _tgLink.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _stats = MutableStateFlow(ProxyStatsData())
    val stats: StateFlow<ProxyStatsData> = _stats.asStateFlow()

    private val _speedHistory = MutableStateFlow<List<SpeedSample>>(emptyList())
    val speedHistory: StateFlow<List<SpeedSample>> = _speedHistory.asStateFlow()

    private val _pausedByVpn = MutableStateFlow(false)
    val pausedByVpn: StateFlow<Boolean> = _pausedByVpn.asStateFlow()

    fun setPausedByVpn(paused: Boolean) {
        _pausedByVpn.value = paused
    }

    fun updateLiveRtt(rttMs: Long) {
        if (rttMs > 0L) {
            _stats.value = _stats.value.copy(lastRttMs = rttMs)
        }
    }

    private val _configVersion = MutableStateFlow(0L)
    val configVersion: StateFlow<Long> = _configVersion.asStateFlow()

    fun notifyConfigChanged() {
        _configVersion.value = _configVersion.value + 1L
    }

    private var lastStatsSampleAtMs: Long = 0L

    fun setRunning(value: Boolean) {
        _running.value = value
        if (!value) {
            _tgLink.value = null
            _stats.value = ProxyStatsData()
            _speedHistory.value = emptyList()
            lastStatsSampleAtMs = 0L
        }
    }

    fun resetCounters() {
        val current = _stats.value
        _stats.value = current.copy(
            bytesUp = 0L,
            bytesDown = 0L,
            totalConnections = 0L,
            speedUpBps = 0L,
            speedDownBps = 0L,
        )
        _speedHistory.value = emptyList()
        lastStatsSampleAtMs = System.currentTimeMillis()
    }

    fun updateStatsFromNative(raw: String, nowMs: Long = System.currentTimeMillis()) {
        val parts = raw.split('|')
        if (parts.size < 7) return
        val bytesUp = parts[0].toLongOrNull() ?: 0L
        val bytesDown = parts[1].toLongOrNull() ?: 0L
        val active = parts[2].toIntOrNull() ?: 0
        val total = parts[3].toLongOrNull() ?: 0L
        val startedAtMs = parts[4].toLongOrNull() ?: 0L
        val route = parts[5].trim()
        val domain = parts[6].trim()
        val watchdogRecoveries = if (parts.size >= 8) parts[7].toLongOrNull() ?: 0L else 0L
        val lastRttMs = if (parts.size >= 9) parts[8].toLongOrNull() ?: 0L else 0L

        val prev = _stats.value
        val dtMs = if (lastStatsSampleAtMs > 0L) (nowMs - lastStatsSampleAtMs).coerceAtLeast(1L) else 0L
        val speedUp = if (dtMs > 0L && bytesUp >= prev.bytesUp) {
            ((bytesUp - prev.bytesUp) * 1000L) / dtMs
        } else {
            0L
        }
        val speedDown = if (dtMs > 0L && bytesDown >= prev.bytesDown) {
            ((bytesDown - prev.bytesDown) * 1000L) / dtMs
        } else {
            0L
        }
        lastStatsSampleAtMs = nowMs

        _stats.value = ProxyStatsData(
            bytesUp = bytesUp,
            bytesDown = bytesDown,
            activeConnections = active,
            totalConnections = total,
            startedAtMs = startedAtMs,
            lastRoute = route,
            lastDomain = domain,
            speedUpBps = speedUp,
            speedDownBps = speedDown,
            watchdogRecoveries = watchdogRecoveries,
            lastRttMs = lastRttMs,
        )
        val updatedHistory = (_speedHistory.value + SpeedSample(downBps = speedDown, upBps = speedUp))
            .takeLast(MAX_SPEED_SAMPLES)
        _speedHistory.value = updatedHistory
    }

    fun reportError(message: String) {
        _error.value = message
        _logs.tryEmit(message)
        setRunning(false)
    }

    fun reportMessage(message: String) {
        _error.value = message
        _logs.tryEmit(message)
    }

    fun clearError() {
        _error.value = null
    }

    fun onLog(line: String) {
        _logs.tryEmit(line)
        if (_tgLink.value == null) {
            tgLinkRegex.find(line)?.let { _tgLink.value = it.value }
        }
    }

    fun onListening(link: String) {
        _tgLink.value = link
        _running.value = true
    }

    /**
     * Adopt a worker the shim still has while [running] says otherwise — the
     * state a fresh activity or a fresh process comes up in.
     *
     * One-way on purpose.  `nativeIsRunning()` answers false from the moment
     * Stop is pressed, whatever the worker is still doing, while the shim goes
     * on refusing starts until that worker is reaped; lowering [running] on a
     * false answer would break the promise above and put a Start button in
     * front of a start the shim answers with "proxy is still stopping".  That
     * window is reachable from the notification shade: tapping Stop there
     * resumes [MainActivity], and `onResume` calls this.  A true answer carries
     * no such ambiguity — the shim refuses starts for exactly as long as it
     * says true.
     *
     * So leaving the running state stays the stop path's job: the worker's
     * report, or [ProxyService] once it can see no report is coming.  A state
     * stuck on true is not a dead end either — the button that stale state
     * shows is Stop, and taking it clears it.
     */
    fun syncFromNative() {
        if (NativeProxy.nativeIsRunning()) {
            _running.value = true
        }
    }

    private const val MAX_SPEED_SAMPLES = 40
}

