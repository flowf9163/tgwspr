//! Shared per-process runtime state.
//!
//! Holds what every connection needs but nothing owns: the outbound connector,
//! the domain-fronting fallback's sticky window, and the rotating Clean CF IP pool.

use std::sync::Mutex as StdMutex;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::{Duration, Instant};

use crate::config::{default_dc_ip, websocket_dc};
use crate::outbound::OutboundConnector;

/// Default sticky window for the domain-fronting fallback.
const DEFAULT_FRONTING_COOLDOWN: Duration = Duration::from_secs(1800);

pub struct Runtime {
    outbound: OutboundConnector,
    /// Domain-fronting SNI, when enabled via `--fronting-domain`. `None` means
    /// the fallback is disabled entirely (the default).
    fronting_domain: Option<String>,
    /// How long the fronting fallback stays "sticky" after last succeeding.
    fronting_cooldown: Duration,
    /// Shared with `pool.rs`'s background refill (unlike the per-DC cooldowns
    /// in `proxy.rs`, which only that module's own fallback logic needs),
    /// which is why this lives on `Runtime` instead of a `proxy.rs` static.
    fronting_until: StdMutex<Option<Instant>>,
    /// Clean Cloudflare Anycast IP pool (`--cf-ip ip1,ip2,...`).
    cf_ips: Vec<String>,
    /// Current active index into `cf_ips`, rotated on failure/watchdog.
    cf_ip_cursor: AtomicUsize,
}

impl Runtime {
    pub fn new(outbound: OutboundConnector) -> Self {
        Self {
            outbound,
            fronting_domain: None,
            fronting_cooldown: DEFAULT_FRONTING_COOLDOWN,
            fronting_until: StdMutex::new(None),
            cf_ips: Vec::new(),
            cf_ip_cursor: AtomicUsize::new(0),
        }
    }

    /// Configure a single or comma-separated Clean Cloudflare Anycast IP override.
    pub fn with_cf_ip(mut self, cf_ip: Option<String>) -> Self {
        self.cf_ips = cf_ip
            .map(|raw| {
                raw.split([',', ' ', '\n', '\t'])
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .map(ToOwned::to_owned)
                    .collect()
            })
            .unwrap_or_default();
        self.cf_ip_cursor.store(0, Ordering::Relaxed);
        self
    }

    /// Configure a pool of Clean Cloudflare Anycast IPs for automatic rotation.
    pub fn with_cf_ips(mut self, cf_ips: Vec<String>) -> Self {
        self.cf_ips = cf_ips
            .into_iter()
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .collect();
        self.cf_ip_cursor.store(0, Ordering::Relaxed);
        self
    }

    /// The currently active Clean Cloudflare IP, if any.
    pub fn cf_ip(&self) -> Option<&str> {
        if self.cf_ips.is_empty() {
            return None;
        }
        let idx = self.cf_ip_cursor.load(Ordering::Relaxed) % self.cf_ips.len();
        self.cf_ips.get(idx).map(String::as_str)
    }

    /// All configured Clean Cloudflare IPs.
    pub fn cf_ips(&self) -> &[String] {
        &self.cf_ips
    }

    /// Advance to the next Clean Cloudflare IP in the pool (when >= 2 IPs are configured).
    pub fn rotate_cf_ip(&self) -> Option<&str> {
        if self.cf_ips.len() <= 1 {
            return self.cf_ip();
        }
        let next = self.cf_ip_cursor.fetch_add(1, Ordering::Relaxed).wrapping_add(1);
        self.cf_ips.get(next % self.cf_ips.len()).map(String::as_str)
    }

    /// Configure the domain-fronting fallback. `domain: None` keeps it disabled.
    pub fn with_fronting(mut self, domain: Option<String>, cooldown: Duration) -> Self {
        self.fronting_domain = domain;
        self.fronting_cooldown = cooldown;
        self
    }

    pub fn outbound(&self) -> &OutboundConnector {
        &self.outbound
    }

    pub fn websocket_dc(&self, dc: u32) -> u32 {
        websocket_dc(dc)
    }

    pub fn fallback_ip(&self, dc: u32) -> Option<&'static str> {
        default_dc_ip(dc)
    }

    /// The configured fronting SNI, if the fallback is enabled.
    pub fn fronting_domain(&self) -> Option<&str> {
        self.fronting_domain.as_deref()
    }

    /// Whether the fronting fallback is currently in its sticky window.
    pub fn fronting_active(&self) -> bool {
        matches!(*self.fronting_until.lock().unwrap(), Some(until) if Instant::now() < until)
    }

    /// Mark the fronting fallback as active for another `fronting_cooldown`
    /// from now (called after a successful fronted connection).
    pub fn activate_fronting(&self) {
        *self.fronting_until.lock().unwrap() = Some(Instant::now() + self.fronting_cooldown);
    }

    /// Clear the sticky window (called after a fronted connection fails).
    pub fn deactivate_fronting(&self) {
        *self.fronting_until.lock().unwrap() = None;
    }
}
