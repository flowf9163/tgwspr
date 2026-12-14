//! Process-wide runtime statistics for live UI telemetry and diagnostics.
//!
//! All hot-path counters (`bytes_up`, `bytes_down`, `active_connections`,
//! `total_connections`) are lock-free atomics so per-packet accounting adds
//! negligible overhead.

use std::sync::Mutex as StdMutex;
use std::sync::atomic::{AtomicU64, AtomicUsize, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

/// Snapshot of live proxy statistics returned to embedders (Android JNI, UI).
#[derive(Clone, Debug, Default)]
pub struct StatsSnapshot {
    pub bytes_up: u64,
    pub bytes_down: u64,
    pub active_connections: usize,
    pub total_connections: u64,
    pub started_at_ms: u64,
    pub last_route: String,
    pub last_domain: String,
    pub watchdog_recoveries: u64,
    pub last_rtt_ms: u64,
}

/// Shared proxy telemetry counters for the active session.
pub struct ProxyStats {
    bytes_up: AtomicU64,
    bytes_down: AtomicU64,
    active_connections: AtomicUsize,
    total_connections: AtomicU64,
    started_at_ms: AtomicU64,
    consecutive_ws_failures: AtomicU64,
    watchdog_recoveries: AtomicU64,
    last_rtt_ms: AtomicU64,
    last_route: StdMutex<String>,
    last_domain: StdMutex<String>,
}

/// Global telemetry instance read by the Android JNI bridge and updated by
/// [`crate::proxy`] / [`crate::server`].
pub static STATS: ProxyStats = ProxyStats::new();

/// RAII guard that keeps `active_connections` accurate across early returns,
/// task cancellation, or panics.
pub struct ActiveConnGuard {
    stats: &'static ProxyStats,
}

impl Drop for ActiveConnGuard {
    fn drop(&mut self) {
        let _ = self
            .stats
            .active_connections
            .fetch_update(Ordering::Relaxed, Ordering::Relaxed, |v| {
                Some(v.saturating_sub(1))
            });
    }
}

impl Default for ProxyStats {
    fn default() -> Self {
        Self::new()
    }
}

impl ProxyStats {
    pub const fn new() -> Self {
        Self {
            bytes_up: AtomicU64::new(0),
            bytes_down: AtomicU64::new(0),
            active_connections: AtomicUsize::new(0),
            total_connections: AtomicU64::new(0),
            started_at_ms: AtomicU64::new(0),
            consecutive_ws_failures: AtomicU64::new(0),
            watchdog_recoveries: AtomicU64::new(0),
            last_rtt_ms: AtomicU64::new(0),
            last_route: StdMutex::new(String::new()),
            last_domain: StdMutex::new(String::new()),
        }
    }

    /// Reset all counters at the start of a new listening session.
    pub fn reset_session(&self) {
        self.bytes_up.store(0, Ordering::Relaxed);
        self.bytes_down.store(0, Ordering::Relaxed);
        self.active_connections.store(0, Ordering::Relaxed);
        self.total_connections.store(0, Ordering::Relaxed);
        self.started_at_ms.store(now_epoch_ms(), Ordering::Relaxed);
        self.consecutive_ws_failures.store(0, Ordering::Relaxed);
        self.watchdog_recoveries.store(0, Ordering::Relaxed);
        self.last_rtt_ms.store(0, Ordering::Relaxed);
        if let Ok(mut route) = self.last_route.lock() {
            route.clear();
        }
        if let Ok(mut domain) = self.last_domain.lock() {
            domain.clear();
        }
    }

    /// Mark the proxy session as stopped.
    pub fn mark_stopped(&self) {
        self.started_at_ms.store(0, Ordering::Relaxed);
        self.active_connections.store(0, Ordering::Relaxed);
    }

    /// Zero accumulated byte and total-connection counters mid-session without
    /// touching `started_at_ms`, active connections, or route info.
    pub fn reset_counters(&self) {
        self.bytes_up.store(0, Ordering::Relaxed);
        self.bytes_down.store(0, Ordering::Relaxed);
        self.total_connections.store(0, Ordering::Relaxed);
    }

    #[inline]
    pub fn add_up(&self, bytes: u64) {
        if bytes > 0 {
            self.bytes_up.fetch_add(bytes, Ordering::Relaxed);
        }
    }

    #[inline]
    pub fn add_down(&self, bytes: u64) {
        if bytes > 0 {
            self.bytes_down.fetch_add(bytes, Ordering::Relaxed);
        }
    }

    /// Record the most recently established upstream route and endpoint label.
    pub fn record_route(&self, route: &str, domain: &str) {
        if !route.starts_with("TCP") {
            self.consecutive_ws_failures.store(0, Ordering::Relaxed);
        }
        if let Ok(mut guard) = self.last_route.lock()
            && *guard != route
        {
            guard.clear();
            guard.push_str(route);
        }
        if let Ok(mut guard) = self.last_domain.lock()
            && *guard != domain
        {
            guard.clear();
            guard.push_str(domain);
        }
    }

    /// Record the latest measured WebSocket handshake latency in milliseconds.
    #[inline]
    pub fn record_rtt_ms(&self, rtt_ms: u64) {
        if rtt_ms > 0 {
            self.last_rtt_ms.store(rtt_ms, Ordering::Relaxed);
        }
    }

    /// Increment consecutive WebSocket failure counter for watchdog tracking.
    #[inline]
    pub fn record_ws_failure(&self) {
        self.consecutive_ws_failures.fetch_add(1, Ordering::Relaxed);
    }

    /// Read and reset consecutive WS failure count if at or above `threshold`.
    /// Record an automatic transport recovery (e.g. TLS/443 → WS/80 auto-heal).
    pub fn record_watchdog_recovery(&self) {
        self.watchdog_recoveries.fetch_add(1, Ordering::Relaxed);
    }

    pub fn take_watchdog_trigger(&self, threshold: u64) -> Option<u64> {
        let cur = self.consecutive_ws_failures.load(Ordering::Relaxed);
        if cur >= threshold {
            self.consecutive_ws_failures.store(0, Ordering::Relaxed);
            self.watchdog_recoveries.fetch_add(1, Ordering::Relaxed);
            Some(cur)
        } else {
            None
        }
    }

    /// Increment active and total connection counts; decrements active on drop.
    pub fn enter_connection(&'static self) -> ActiveConnGuard {
        self.active_connections.fetch_add(1, Ordering::Relaxed);
        self.total_connections.fetch_add(1, Ordering::Relaxed);
        ActiveConnGuard { stats: self }
    }

    /// Capture a consistent point-in-time view of the counters.
    pub fn snapshot(&self) -> StatsSnapshot {
        let last_route = self
            .last_route
            .lock()
            .map(|s| s.clone())
            .unwrap_or_default();
        let last_domain = self
            .last_domain
            .lock()
            .map(|s| s.clone())
            .unwrap_or_default();

        StatsSnapshot {
            bytes_up: self.bytes_up.load(Ordering::Relaxed),
            bytes_down: self.bytes_down.load(Ordering::Relaxed),
            active_connections: self.active_connections.load(Ordering::Relaxed),
            total_connections: self.total_connections.load(Ordering::Relaxed),
            started_at_ms: self.started_at_ms.load(Ordering::Relaxed),
            last_route,
            last_domain,
            watchdog_recoveries: self.watchdog_recoveries.load(Ordering::Relaxed),
            last_rtt_ms: self.last_rtt_ms.load(Ordering::Relaxed),
        }
    }
}

fn now_epoch_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}
