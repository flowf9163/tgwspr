use std::borrow::Cow;
use std::net::IpAddr;
use std::sync::Arc;
use std::time::Duration;

use async_http_proxy::{http_connect_tokio, http_connect_tokio_with_basic_auth};
use tokio::net::{TcpStream, lookup_host};
use tokio_socks::TargetAddr;
use tokio_socks::tcp::Socks5Stream;
use tracing::debug;

use super::config::{OutboundConfig, ProxyConfig, ProxyKind};
use crate::doh::DohResolver;

/// Why an outbound connect failed.
///
/// The distinction is load-bearing: a refusal or reset means the address
/// answered, while a timeout means nothing did — the signature of a
/// DPI-blocked address, which the routing ladder treats very differently from
/// an address that merely said no.  Carried as a flag rather than parsed back
/// out of the message, whose wording varies by platform and proxy kind.
#[derive(Debug, Clone)]
pub struct OutboundError {
    pub reason: String,
    pub timed_out: bool,
}

impl OutboundError {
    fn failed(reason: impl Into<String>) -> Self {
        Self {
            reason: reason.into(),
            timed_out: false,
        }
    }

    fn timed_out(reason: impl Into<String>) -> Self {
        Self {
            reason: reason.into(),
            timed_out: true,
        }
    }
}

impl std::fmt::Display for OutboundError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.reason)
    }
}

impl std::error::Error for OutboundError {}

pub struct OutboundConnector {
    config: OutboundConfig,
    doh: Option<Arc<DohResolver>>,
    prefer_ipv6: bool,
}

impl OutboundConnector {
    pub fn direct() -> Self {
        Self {
            config: OutboundConfig {
                proxy: None,
                no_proxy: None,
            },
            doh: None,
            prefer_ipv6: false,
        }
    }

    pub fn from_config(
        outbound_proxy: Option<&str>,
        no_proxy: Option<&str>,
        use_env: bool,
    ) -> Result<Self, String> {
        Ok(Self {
            config: OutboundConfig::from_sources(outbound_proxy, no_proxy, use_env)?,
            doh: None,
            prefer_ipv6: false,
        })
    }

    /// Attach an optional DNS-over-HTTPS resolver for direct hostname lookups.
    pub fn with_doh(mut self, doh: Option<Arc<DohResolver>>) -> Self {
        self.doh = doh;
        self
    }

    /// Prefer IPv6 (AAAA) addresses with fast IPv4 fallback when dialing hostnames.
    pub fn with_prefer_ipv6(mut self, prefer_ipv6: bool) -> Self {
        self.prefer_ipv6 = prefer_ipv6;
        self
    }

    pub fn prefer_ipv6(&self) -> bool {
        self.prefer_ipv6
    }

    pub fn doh_summary(&self) -> Option<&str> {
        self.doh.as_deref().map(DohResolver::summary)
    }

    pub fn clear_dns_cache(&self) {
        if let Some(ref doh) = self.doh {
            doh.clear_cache();
        }
    }

    pub fn summary(&self) -> Option<String> {
        self.config.proxy.as_ref().map(ProxyConfig::summary)
    }

    pub async fn connect(
        &self,
        target_host: &str,
        target_port: u16,
        timeout: Duration,
    ) -> Result<TcpStream, OutboundError> {
        let Some(proxy) = &self.config.proxy else {
            return connect_direct(
                target_host,
                target_port,
                timeout,
                self.doh.as_deref(),
                self.prefer_ipv6,
            )
            .await;
        };

        if self.should_bypass(target_host, target_port) {
            return connect_direct(
                target_host,
                target_port,
                timeout,
                self.doh.as_deref(),
                self.prefer_ipv6,
            )
            .await;
        }

        match tokio::time::timeout(timeout, connect_via_proxy(proxy, target_host, target_port))
            .await
        {
            Ok(result) => result.map_err(OutboundError::failed),
            Err(_) => Err(OutboundError::timed_out(format!(
                "proxy {} handshake timed out",
                proxy.summary()
            ))),
        }
    }

    fn should_bypass(&self, target_host: &str, target_port: u16) -> bool {
        self.config
            .no_proxy
            .as_ref()
            .is_some_and(|no_proxy| no_proxy.matches(target_host, target_port))
    }
}

async fn connect_direct(
    host: &str,
    port: u16,
    timeout: Duration,
    doh: Option<&DohResolver>,
    prefer_ipv6: bool,
) -> Result<TcpStream, OutboundError> {
    match tokio::time::timeout(
        timeout,
        connect_tcp_with_doh(host, port, doh, prefer_ipv6, timeout),
    )
    .await
    {
        Ok(result) => result.map_err(OutboundError::failed),
        Err(_) => Err(OutboundError::timed_out("TCP connect timed out")),
    }
}

async fn connect_tcp_with_doh(
    host: &str,
    port: u16,
    doh: Option<&DohResolver>,
    prefer_ipv6: bool,
    timeout: Duration,
) -> Result<TcpStream, String> {
    if host.parse::<IpAddr>().is_err()
        && let Some(resolver) = doh
    {
        match resolver
            .resolve_host(host, timeout.min(Duration::from_secs(4)), prefer_ipv6)
            .await
        {
            Ok(ips) => {
                // Always include both address families (up to 2 of preferred + up to 2 fallback)
                // so unreachable IPv6 (ENETUNREACH) never prevents trying IPv4.
                let (v6, v4): (Vec<IpAddr>, Vec<IpAddr>) =
                    ips.into_iter().partition(|ip| ip.is_ipv6());
                let candidates: Vec<IpAddr> = if prefer_ipv6 {
                    v6.into_iter().take(2).chain(v4.into_iter().take(2)).collect()
                } else {
                    v4.into_iter().take(2).chain(v6.into_iter().take(2)).collect()
                };
                let mut last_err = None;
                let per_attempt = Duration::from_secs(2).min(timeout);
                for ip in candidates {
                    match tokio::time::timeout(per_attempt, TcpStream::connect((ip, port))).await {
                        Ok(Ok(stream)) => return Ok(stream),
                        Ok(Err(e)) => last_err = Some(format!("TCP connect ({ip}): {e}")),
                        Err(_) => last_err = Some(format!("TCP connect ({ip}): timed out")),
                    }
                }
                if let Some(err) = last_err {
                    return Err(err);
                }
            }
            Err(e) => {
                debug!("DoH resolve failed for {host}: {e}; falling back to system DNS");
            }
        }
    }
    if prefer_ipv6 && host.parse::<IpAddr>().is_err() {
        if let Ok(addrs) = lookup_host((host, port)).await {
            let (v6, v4): (Vec<std::net::SocketAddr>, Vec<std::net::SocketAddr>) =
                addrs.partition(|a| a.is_ipv6());
            let candidates: Vec<std::net::SocketAddr> =
                v6.into_iter().take(2).chain(v4.into_iter().take(2)).collect();
            let per_attempt = Duration::from_secs(2).min(timeout);
            let mut last_err = None;
            for addr in candidates {
                match tokio::time::timeout(per_attempt, TcpStream::connect(addr)).await {
                    Ok(Ok(stream)) => return Ok(stream),
                    Ok(Err(e)) => last_err = Some(format!("TCP connect ({addr}): {e}")),
                    Err(_) => last_err = Some(format!("TCP connect ({addr}): timed out")),
                }
            }
            if let Some(err) = last_err {
                return Err(err);
            }
        }
    }
    connect_tcp(host, port).await
}

async fn connect_via_proxy(
    proxy: &ProxyConfig,
    target_host: &str,
    target_port: u16,
) -> Result<TcpStream, String> {
    match proxy.kind {
        ProxyKind::Http => connect_http_proxy(proxy, target_host, target_port)
            .await
            .map_err(|e| format!("HTTP proxy {}: {e}", proxy.summary())),
        ProxyKind::Socks5 { remote_dns } => {
            connect_socks5_proxy(proxy, target_host, target_port, remote_dns)
                .await
                .map_err(|e| format!("SOCKS5 proxy {}: {e}", proxy.summary()))
        }
    }
}

async fn connect_http_proxy(
    proxy: &ProxyConfig,
    target_host: &str,
    target_port: u16,
) -> Result<TcpStream, String> {
    let mut stream = connect_tcp(&proxy.host, proxy.port).await?;
    let target_host = if target_host.contains(':') && !target_host.starts_with('[') {
        Cow::Owned(format!("[{target_host}]"))
    } else {
        Cow::Borrowed(target_host)
    };

    if let Some(username) = proxy.username.as_deref() {
        http_connect_tokio_with_basic_auth(
            &mut stream,
            &target_host,
            target_port,
            username,
            proxy.password.as_deref().unwrap_or(""),
        )
        .await
    } else {
        http_connect_tokio(&mut stream, &target_host, target_port).await
    }
    .map_err(|e| e.to_string())?;

    Ok(stream)
}

async fn connect_socks5_proxy(
    proxy: &ProxyConfig,
    target_host: &str,
    target_port: u16,
    remote_dns: bool,
) -> Result<TcpStream, String> {
    let target = socks5_target(target_host, target_port, remote_dns).await?;
    let proxy_addr = (proxy.host.as_str(), proxy.port);

    let stream = if let Some(username) = proxy.username.as_deref() {
        Socks5Stream::connect_with_password(
            proxy_addr,
            target,
            username,
            proxy.password.as_deref().unwrap_or(""),
        )
        .await
    } else {
        Socks5Stream::connect(proxy_addr, target).await
    }
    .map_err(|e| e.to_string())?;

    Ok(stream.into_inner())
}

async fn connect_tcp(host: &str, port: u16) -> Result<TcpStream, String> {
    TcpStream::connect((host, port))
        .await
        .map_err(|e| format!("TCP connect: {e}"))
}

async fn socks5_target<'a>(
    host: &'a str,
    port: u16,
    remote_dns: bool,
) -> Result<TargetAddr<'a>, String> {
    if remote_dns {
        if let Ok(ip) = host.parse::<IpAddr>() {
            return Ok(TargetAddr::Ip((ip, port).into()));
        }
        return Ok(TargetAddr::Domain(Cow::Borrowed(host), port));
    }

    lookup_host((host, port))
        .await
        .map_err(|e| format!("SOCKS5 local DNS lookup: {e}"))?
        .next()
        .map(TargetAddr::Ip)
        .ok_or_else(|| "SOCKS5 local DNS lookup returned no addresses".to_string())
}
