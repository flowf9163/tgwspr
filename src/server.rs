//! Process-level proxy server: bind, banner, accept loop.
//!
//! Extracted from the binary so embedders (the Android app, tests) can start
//! and stop the same accept loop the CLI runs, without spawning a process or
//! duplicating the fallback / pool / FD-budget setup.

use std::future::Future;
use std::net::SocketAddr;
use std::sync::Arc;
use std::time::Duration;

use tokio::net::TcpListener;
use tokio::sync::{Notify, Semaphore};
use tracing::{error, info, warn};

use crate::check;
use crate::config::Config;
use crate::default_domains;
use crate::limits::{auto_max_connections, soft_nofile_limit};
use crate::pool::WsPool;
use crate::proxy;
use crate::runtime::Runtime;
use crate::stats::STATS;

/// Why [`run`] / [`run_with_listen`] stopped before serving, or failed to start.
#[derive(Debug)]
pub enum RunError {
    /// `--outbound-proxy` / `NO_PROXY` could not be parsed.
    InvalidOutbound(String),
    /// `{host}:{port}` is not a valid socket address.
    InvalidListenAddress(String),
    /// The listen socket could not be bound.
    Bind {
        addr: SocketAddr,
        source: std::io::Error,
    },
    /// `--check` ran and at least one probe failed.
    CheckFailed,
}

impl std::fmt::Display for RunError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::InvalidOutbound(e) => write!(f, "invalid outbound proxy config: {e}"),
            Self::InvalidListenAddress(addr) => write!(f, "invalid listen address: {addr}"),
            Self::Bind { addr, source } => write!(f, "cannot bind {addr}: {source}"),
            Self::CheckFailed => write!(f, "connectivity check failed"),
        }
    }
}

impl std::error::Error for RunError {
    fn source(&self) -> Option<&(dyn std::error::Error + 'static)> {
        match self {
            Self::Bind { source, .. } => Some(source),
            _ => None,
        }
    }
}

/// Bound address and `tg://` links, handed to [`run_with_listen`] once the
/// listener is up and the startup banner has been logged.
#[derive(Clone, Debug)]
pub struct ListenInfo {
    pub addr: SocketAddr,
    pub tg_link: String,
    pub socks5_link: String,
}

/// Install the rustls `ring` provider if nothing else has yet.
///
/// Safe to call more than once — later calls are ignored, including when a
/// test harness already installed a provider.
pub fn install_crypto_provider() {
    let _ = rustls::crypto::ring::default_provider().install_default();
}

/// Run the proxy until `shutdown` completes.
///
/// Same path as the binary: fetch `--default-domains`, honour `--check`, bind,
/// print the banner, warm the pool, then accept clients.  Completing `shutdown`
/// breaks the accept loop and returns; in-flight connections are dropped with
/// the Tokio runtime that called this.
pub async fn run(
    config: Config,
    shutdown: impl Future<Output = ()> + Send,
) -> Result<(), RunError> {
    run_with_listen(config, shutdown, |_| {}).await
}

/// [`run`] plus a one-shot callback after the listen socket is bound.
///
/// `on_listen` is how an embedder learns the real port (when `--port 0`) and
/// the `tg://proxy` link without scraping log lines.
pub async fn run_with_listen(
    config: Config,
    shutdown: impl Future<Output = ()> + Send,
    on_listen: impl FnOnce(ListenInfo) + Send,
) -> Result<(), RunError> {
    run_with_listen_and_reset(config, shutdown, None, on_listen).await
}

/// [`run_with_listen`] plus an optional `reset_notify` signal that clears
/// cooldowns, drains stale pooled sockets, and triggers a fresh pool warmup
/// (e.g. when Android switches between Wi-Fi and cellular networks).
pub async fn run_with_listen_and_reset(
    mut config: Config,
    shutdown: impl Future<Output = ()> + Send,
    reset_notify: Option<Arc<Notify>>,
    on_listen: impl FnOnce(ListenInfo) + Send,
) -> Result<(), RunError> {
    install_crypto_provider();
    crate::ws_client::set_tls_fragmentation(config.tls_frag);

    let outbound = config
        .outbound_connector()
        .map_err(RunError::InvalidOutbound)?;
    let runtime = Arc::new(
        Runtime::new(outbound)
            .with_fronting(
                config.fronting_domain.clone(),
                Duration::from_secs(config.fronting_cooldown),
            )
            .with_cf_ips(config.cf_ips()),
    );

    tokio::pin!(shutdown);

    // ── Remote managed domain list (--domains-url) ────────────────────────
    // Skip remote CF domain fetches while Whitelist Bypass Mode is active:
    // under mobile white-lists both ota.f1ndle.biz and GitHub are blocked,
    // which would stall TCP listener bind for 20-40s.
    if !crate::vless_xhttp::is_enabled() {
        if let Some(ref domains_url) = config.domains_url {
            info!("Fetching managed CF domain list from {}…", domains_url);
            let remote_domains = tokio::select! {
                _ = &mut shutdown => {
                    info!("proxy stopped");
                    return Ok(());
                }
                fetched = default_domains::fetch_remote_domains_with_outbound(domains_url, runtime.outbound()) => fetched,
            };
            if !remote_domains.is_empty() {
                info!("  Got {} managed CF domain(s)", remote_domains.len());
                for d in remote_domains {
                    if !config.cf_domains.contains(&d) {
                        config.cf_domains.push(d);
                    }
                }
            }
        }

        // ── Default CF domain list (--default-domains) ────────────────────────
        if config.default_domains {
            info!("Fetching default CF proxy domain list from GitHub…");
            let fetched = tokio::select! {
                _ = &mut shutdown => {
                    info!("proxy stopped");
                    return Ok(());
                }
                fetched = default_domains::fetch_default_domains_with_outbound(runtime.outbound()) => fetched,
            };
            info!("  Got {} default CF domain(s)", fetched.len());
            for d in fetched {
                if !config.cf_domains.contains(&d) {
                    config.cf_domains.push(d);
                }
            }
        }
    }

    // ── Connectivity check mode (--check) ────────────────────────────────
    // Run probes for every configured CF domain and MTProto proxy, print the
    // results, then return.  This lets the user verify their configuration
    // before starting the proxy server.
    if config.check {
        let all_ok = tokio::select! {
            _ = &mut shutdown => return Ok(()),
            all_ok = check::run_check_with_outbound(&config, runtime.outbound()) => all_ok,
        };
        return if all_ok {
            Ok(())
        } else {
            Err(RunError::CheckFailed)
        };
    }

    // ── Bind the server socket ────────────────────────────────────────────
    // Security guard: while Whitelist Bypass Mode is active, force loopback binding so
    // the paid tunnel can never be exposed as an open LAN/hotspot SOCKS5 proxy.
    let bind_host: String = if crate::vless_xhttp::is_enabled() {
        if config.bind_host() != "127.0.0.1" && config.bind_host() != "::1" {
            warn!("Whitelist mode active: forcing bind address to 127.0.0.1 (LAN sharing disabled)");
        }
        "127.0.0.1".to_string()
    } else {
        config.bind_host().to_string()
    };
    let addr: SocketAddr = format!("{}:{}", bind_host, config.port)
        .parse()
        .map_err(|_| RunError::InvalidListenAddress(format!("{bind_host}:{}", config.port)))?;

    // On rapid restart, the OS socket may take a brief moment to be completely released.
    // Retry binding up to 10 times with 100ms interval (1.0s total) before failing.
    let mut listener = None;
    let mut last_err = None;
    for _ in 0..10 {
        match TcpListener::bind(addr).await {
            Ok(l) => {
                listener = Some(l);
                break;
            }
            Err(e) => {
                last_err = Some(e);
                tokio::time::sleep(tokio::time::Duration::from_millis(100)).await;
            }
        }
    }
    let listener = listener.ok_or_else(|| RunError::Bind {
        addr,
        source: last_err.unwrap(),
    })?;
    let bound_addr = listener.local_addr().unwrap_or(addr);
    let listen_port = bound_addr.port();

    // ── FD budget & effective max_connections ────────────────────────────
    // Each active connection uses 2 FDs: the accepted client socket and the
    // outbound connection to Telegram (WS or TCP fallback).  The pool adds
    // pool_size × dc_buckets × 2 FDs (idle + one in-flight refill per bucket).
    // Auto-compute a safe default when the user has not set --max-connections,
    // so the proxy stays within the process's soft file-descriptor limit.
    let fd_limit = soft_nofile_limit();
    let dc_redirects = config.dc_redirects();
    let dc_buckets = dc_redirects.len() * 2; // non-media + media per DC
    let max_connections = match config.max_connections {
        Some(n) => {
            let safe = auto_max_connections(fd_limit, config.pool_size, dc_buckets);
            if n > safe {
                warn!(
                    "max-connections={} may exceed the safe limit for this system's \
                     FD budget (fd-limit={}, recommended ≤{}). \
                     Consider raising `ulimit -n` or reducing --max-connections.",
                    n, fd_limit, safe
                );
            }
            n
        }
        None => auto_max_connections(fd_limit, config.pool_size, dc_buckets),
    };

    // ── Print startup banner ──────────────────────────────────────────────
    let secret = config.primary_secret();

    let link_host = config.link_host();
    let tg_link = format!(
        "tg://proxy?server={}&port={}&secret={}",
        link_host,
        listen_port,
        config.link_secret()
    );
    let socks5_link = format!(
        "tg://socks?server={}&port={}",
        link_host,
        listen_port
    );

    info!("{}", "=".repeat(60));
    info!(
        "  Telegram MTProto WS Bridge Proxy  (tg-ws-proxy-rs v{})",
        env!("CARGO_PKG_VERSION")
    );
    info!("  Listening on   {}:{}", bind_host, listen_port);
    info!("  Protocol mode: {}", config.mode.as_str());
    if config.no_tcp_fallback {
        info!("  TCP fallback:  disabled");
    }
    info!("  Secret:        {}", secret);
    if let Some(domain) = config.listen_faketls_domain() {
        info!("  Inbound mode:   FakeTLS ee (SNI: {})", domain);
    } else {
        info!("  Inbound mode:   padded MTProto dd");
    }
    info!("  Target DC IPs:");
    let mut dcs: Vec<_> = dc_redirects.iter().collect();
    dcs.sort_by_key(|(k, _)| *k);
    for (dc, ip) in &dcs {
        info!("    DC{}: {}", dc, ip);
    }

    if config.skip_tls_verify {
        info!("  ⚠  TLS certificate verification DISABLED");
    }

    if !config.cf_domains.is_empty() {
        info!("  Cloudflare proxy domain(s):");
        for d in &config.cf_domains {
            info!("    {} (kws{{N}}.{} subdomains)", d, d);
        }
        if config.cf_priority {
            info!("    ⚡ CF priority mode: CF proxy is tried BEFORE direct WS");
        }
        if config.cf_balance && config.cf_domains.len() > 1 {
            info!("    ⚖  CF balance mode: connections are round-robin'd across domains");
        }
    }

    let cf_worker_domains = config.cf_worker_domains();
    if !cf_worker_domains.is_empty() {
        info!("  Cloudflare Worker domain(s):");
        for domain in cf_worker_domains {
            info!("    {}", domain);
        }
    }

    if !config.mtproto_proxies.is_empty() {
        info!("  Upstream MTProto proxies (WS fallback):");
        for p in &config.mtproto_proxies {
            info!("    {}:{}", p.host, p.port);
        }
    }

    if let Some(summary) = runtime.outbound().summary() {
        info!("  Outbound proxy: {}", summary);
    }

    if let Some(doh_summary) = runtime.outbound().doh_summary() {
        info!("  DoH resolver:   {}", doh_summary);
    }

    if runtime.cf_ips().len() > 1 {
        info!(
            "  Clean CF IP:    pool of {} IPs (active: {})",
            runtime.cf_ips().len(),
            runtime.cf_ip().unwrap_or("?")
        );
    } else if let Some(cf_ip) = runtime.cf_ip() {
        info!("  Clean CF IP:    {}", cf_ip);
    }

    if config.cf_race {
        info!("  CF domain race: enabled (top 3 concurrent)");
    }

    if config.watchdog {
        info!("  Watchdog:       enabled (auto-heal on stalled WS)");
    }

    if config.preconnect {
        info!("  Preconnect:     enabled (warm CF DC2/DC4 pool)");
    }

    if config.prefer_ipv6 {
        info!("  IPv6 priority:  enabled (AAAA first, IPv4 fallback)");
    }

    if crate::vless_xhttp::is_enabled() {
        info!("  Whitelist mode: enabled (protected XHTTP tunnel)");
    }

    if config.tls_frag {
        info!("  TLS fragment:   enabled (48-76B randomized ClientHello records)");
    }

    if let Some(domain) = runtime.fronting_domain() {
        if dc_redirects.is_empty() {
            warn!(
                "  ⚠  --fronting-domain {} has no effect: no --dc-ip is configured. \
                 Fronting only applies to a direct connection to a DC's real IP \
                 (matching upstream tg-ws-proxy) — it is never used for CF proxy, \
                 CF Worker, or upstream MTProto proxy connections.",
                domain
            );
        } else {
            info!(
                "  Domain fronting: enabled (SNI {}, sticky for {}s after success)",
                domain, config.fronting_cooldown
            );
        }
    }

    info!(
        "  Max connections: {} (fd-limit: {})",
        max_connections, fd_limit
    );
    info!("{}", "=".repeat(60));
    info!("  Telegram proxy links (use either in Telegram):");
    info!("    MTProto: {}", tg_link);
    info!("    SOCKS5:  {}", socks5_link);
    if config.secrets.len() > 1 {
        info!("  Additional per-user proxy links:");
        for secret in &config.secrets[1..] {
            let link_secret = config.link_secret_for(secret);
            info!(
                "    tg://proxy?server={}&port={}&secret={}",
                link_host, listen_port, link_secret
            );
        }
    }

    if link_host != bind_host {
        info!(
            "  ℹ  Link uses auto-detected IP {}. \
             Use --link-ip <IP> to override.",
            link_host
        );
    } else if matches!(bind_host.as_str(), "127.0.0.1" | "::1") {
        warn!(
            "  ⚠  Link shows {} — only the local machine can use this link. \
             Run with --host 0.0.0.0 (or --link-ip <router-LAN-IP>) \
             so other devices on the network can connect.",
            bind_host
        );
    }
    info!("{}", "=".repeat(60));

    STATS.reset_session();

    on_listen(ListenInfo {
        addr: bound_addr,
        tg_link,
        socks5_link,
    });

    // ── Connection pool warm-up ───────────────────────────────────────────
    let pool = Arc::new(WsPool::with_runtime(
        config.pool_size,
        Duration::from_secs(config.pool_max_age),
        Arc::clone(&runtime),
    ));
    // Shared for the rest of the process: every connection reads the same
    // settings, so they are behind one `Arc` instead of a per-connection clone.
    let config = Arc::new(config);
    {
        let pool_clone = pool.clone();
        let config_clone = Arc::clone(&config);
        tokio::spawn(async move {
            if !crate::vless_xhttp::is_enabled() {
                pool_clone.warmup(&config_clone).await;
                if config_clone.preconnect {
                    pool_clone.warmup_cf(&config_clone).await;
                }
            }
        });
    }
    let (bg_stop_tx, bg_stop_rx) = tokio::sync::watch::channel(false);
    {
        let pool_clone = pool.clone();
        let mut stop_rx = bg_stop_rx.clone();
        tokio::spawn(async move {
            let mut interval = tokio::time::interval(Duration::from_secs(45));
            loop {
                tokio::select! {
                    _ = interval.tick() => pool_clone.reap_stale().await,
                    _ = stop_rx.changed() => break,
                }
            }
        });
    }
    if config.watchdog {
        let pool_clone = pool.clone();
        let config_clone = Arc::clone(&config);
        let runtime_clone = Arc::clone(&runtime);
        let mut stop_rx = bg_stop_rx.clone();
        tokio::spawn(async move {
            let mut interval = tokio::time::interval(Duration::from_secs(15));
            // Skip immediate first tick at t=0.
            interval.tick().await;
            loop {
                tokio::select! {
                    _ = interval.tick() => {
                        if let Some(fails) = STATS.take_watchdog_trigger(4) {
                            proxy::reset_all_cooldowns();
                            runtime_clone.deactivate_fronting();
                            runtime_clone.outbound().clear_dns_cache();
                            pool_clone.clear_all().await;
                            if crate::vless_xhttp::is_enabled() {
                                warn!(
                                    "[watchdog] {} consecutive tunnel failures — refreshed XHTTP transport pool",
                                    fails
                                );
                            } else {
                                if runtime_clone.cf_ips().len() > 1
                                    && let Some(next_ip) = runtime_clone.rotate_cf_ip()
                                {
                                    warn!("[watchdog] rotated Clean CF IP → {}", next_ip);
                                }
                                warn!(
                                    "[watchdog] {} consecutive WS failures — auto-healed pool, cooldowns & DNS cache",
                                    fails
                                );
                                if config_clone.preconnect {
                                    pool_clone.warmup_cf(&config_clone).await;
                                }
                            }
                        }
                    }
                    _ = stop_rx.changed() => break,
                }
            }
        });
    }
    if let Some(notify) = reset_notify {
        let pool_clone = pool.clone();
        let config_clone = Arc::clone(&config);
        let runtime_clone = Arc::clone(&runtime);
        let mut stop_rx = bg_stop_rx;
        tokio::spawn(async move {
            loop {
                tokio::select! {
                    _ = notify.notified() => {
                        proxy::reset_all_cooldowns();
                        runtime_clone.deactivate_fronting();
                        runtime_clone.outbound().clear_dns_cache();
                        pool_clone.clear_all().await;
                        info!("network reset: cleared cooldowns, DoH cache, and connection pool");
                        if !crate::vless_xhttp::is_enabled() {
                            pool_clone.warmup(&config_clone).await;
                            if config_clone.preconnect {
                                pool_clone.warmup_cf(&config_clone).await;
                            }
                        }
                    }
                    _ = stop_rx.changed() => break,
                }
            }
        });
    }

    // ── Accept loop ───────────────────────────────────────────────────────
    // Acquire a permit before each accept() to cap concurrent connections.
    // This prevents EMFILE (too many open files) by keeping file-descriptor
    // usage bounded: at most `max_connections` client sockets plus the pool
    // connections can be open simultaneously.
    const EMFILE: i32 = 24; // too many open files (per-process fd limit)
    const ENFILE: i32 = 23; // file table overflow (system-wide fd limit)
    let semaphore = Arc::new(Semaphore::new(max_connections));
    loop {
        // Block here when we are already at the connection limit.  Pending
        // TCP connections queue in the kernel backlog until capacity frees up.
        let permit = tokio::select! {
            _ = &mut shutdown => break,
            permit = Arc::clone(&semaphore).acquire_owned() => {
                permit.expect("semaphore closed unexpectedly")
            }
        };

        tokio::select! {
            _ = &mut shutdown => break,
            accepted = listener.accept() => {
                match accepted {
                    Ok((stream, peer_addr)) => {
                        let cfg = Arc::clone(&config);
                        let pool = pool.clone();
                        let runtime = Arc::clone(&runtime);
                        tokio::spawn(async move {
                            // Hold the permit for the lifetime of this connection so
                            // it is released (and the slot freed) when the task ends.
                            let _permit = permit;
                            proxy::handle_client_with_runtime(
                                stream, peer_addr, cfg, pool, runtime,
                            )
                            .await;
                        });
                    }
                    Err(e) => {
                        // EMFILE / ENFILE: the process has run out of file descriptors
                        // (e.g. from pool connections).  Back off longer to let
                        // existing connections close, and log at warn-level to avoid
                        // flooding the log with repeated identical messages.
                        if matches!(e.raw_os_error(), Some(EMFILE) | Some(ENFILE)) {
                            warn!("accept error: {} — backing off to allow FDs to free", e);
                            tokio::time::sleep(Duration::from_millis(500)).await;
                        } else {
                            error!("accept error: {}", e);
                            tokio::time::sleep(Duration::from_millis(50)).await;
                        }
                    }
                }
            }
        }
    }

    let _ = bg_stop_tx.send(true);
    STATS.mark_stopped();
    info!("proxy stopped");
    Ok(())
}
