//! Cloudflare Anycast IP scanner & tunnel throughput / DPI-shaping probe.

use std::collections::HashSet;
use std::net::IpAddr;
use std::time::{Duration, Instant};

use futures_util::{StreamExt, stream};
use rustls::pki_types::ServerName;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio_rustls::TlsConnector;
use url::Url;

use crate::config::Config;
use crate::outbound::OutboundConnector;
use crate::ws_client::{connect_cf_record_with_outbound_ip, tls_client_config};

/// Curated Cloudflare Anycast IP representatives across distinct CIDR subnets.
const CURATED_CF_IPS: &[&str] = &[
    "104.16.132.229",
    "104.17.147.22",
    "104.18.26.120",
    "104.19.193.29",
    "104.21.48.84",
    "104.22.10.22",
    "104.24.100.55",
    "104.26.10.78",
    "104.27.192.44",
    "172.64.155.209",
    "172.66.40.242",
    "172.67.74.226",
    "162.159.135.42",
    "162.159.138.105",
    "162.159.192.1",
    "188.114.96.3",
    "188.114.97.7",
    "188.114.98.12",
    "198.41.200.63",
    "198.41.214.18",
];

const SPEED_TEST_BYTES: usize = 512 * 1024;
const SPEED_THROTTLE_KBPS_THRESHOLD: u64 = 120;

/// Result of probing a single Cloudflare Anycast IP.
#[derive(Clone, Debug)]
pub struct CfIpScanEntry {
    pub ip: String,
    pub ok: bool,
    pub latency_ms: Option<u64>,
    pub detail: String,
}

/// Result of the tunnel throughput & DPI-throttling test.
#[derive(Clone, Debug)]
pub struct SpeedTestResult {
    pub ok: bool,
    pub rtt_ms: u64,
    pub speed_kbps: u64,
    pub bytes_downloaded: usize,
    pub throttled: bool,
    pub detail: String,
}

/// Fetch a plain-text newline-delimited list of clean Cloudflare IPs from HTTPS `url`.
pub async fn fetch_remote_cf_ips(url_str: &str, outbound: &OutboundConnector) -> Vec<String> {
    let Ok(parsed) = Url::parse(url_str) else {
        return Vec::new();
    };
    if parsed.scheme() != "https" {
        return Vec::new();
    }
    let Some(host) = parsed.host_str().map(str::to_string) else {
        return Vec::new();
    };
    let port = parsed.port().unwrap_or(443);
    let path = match parsed.query() {
        Some(q) => format!("{}?{}", parsed.path(), q),
        None => parsed.path().to_string(),
    };

    let fetch = async {
        let tcp = outbound
            .connect(&host, port, Duration::from_secs(4))
            .await
            .ok()?;
        let _ = tcp.set_nodelay(true);
        let server_name = ServerName::try_from(host.clone()).ok()?;
        let connector = TlsConnector::from(tls_client_config(false));
        let mut tls = connector.connect(server_name, tcp).await.ok()?;
        let req = format!(
            "GET {path} HTTP/1.1\r\nHost: {host}\r\nUser-Agent: tg-ws-proxy/3.10\r\nConnection: close\r\n\r\n"
        );
        tls.write_all(req.as_bytes()).await.ok()?;
        tls.flush().await.ok()?;

        let mut buf = Vec::with_capacity(2048);
        let mut chunk = [0u8; 2048];
        while buf.len() < 32 * 1024 {
            let n = tls.read(&mut chunk).await.ok()?;
            if n == 0 {
                break;
            }
            buf.extend_from_slice(&chunk[..n]);
        }
        let body_pos = buf.windows(4).position(|w| w == b"\r\n\r\n")?;
        let header = std::str::from_utf8(&buf[..body_pos]).ok()?;
        if !header.starts_with("HTTP/1.1 200") && !header.starts_with("HTTP/1.0 200") {
            return None;
        }
        let body = std::str::from_utf8(&buf[body_pos + 4..]).ok()?;
        let mut ips = Vec::new();
        for line in body.lines() {
            let s = line.trim();
            if !s.is_empty() && !s.starts_with('#') && s.parse::<IpAddr>().is_ok() {
                ips.push(s.to_string());
            }
        }
        Some(ips)
    };

    tokio::time::timeout(Duration::from_secs(5), fetch)
        .await
        .ok()
        .flatten()
        .unwrap_or_default()
}

/// Probe Cloudflare Anycast IPs concurrently using a real TLS+WS (or WS/80)
/// handshake against `kws2.<domain>` and return results sorted fastest-first.
pub async fn scan_cf_ips(
    config: &Config,
    outbound: &OutboundConnector,
    extra_ips: &[String],
) -> Vec<CfIpScanEntry> {
    let domain = config
        .cf_domains
        .first()
        .map(String::as_str)
        .unwrap_or("f1ndle.biz");
    let record = format!("kws2.{domain}");
    let skip_tls = config.skip_tls_verify;
    let cf_no_tls = config.cf_no_tls;
    let probe_timeout = Duration::from_millis(2500);

    let mut seen = HashSet::new();
    let mut candidates = Vec::new();
    for raw in extra_ips.iter().map(String::as_str).chain(CURATED_CF_IPS.iter().copied()) {
        let trimmed = raw.trim();
        if trimmed.parse::<IpAddr>().is_ok() && seen.insert(trimmed.to_string()) {
            candidates.push(trimmed.to_string());
        }
    }

    let mut results: Vec<CfIpScanEntry> = stream::iter(candidates)
        .map(|ip| {
            let record = record.clone();
            async move {
                let start = Instant::now();
                let ws = connect_cf_record_with_outbound_ip(
                    &record,
                    skip_tls,
                    probe_timeout,
                    outbound,
                    cf_no_tls,
                    Some(&ip),
                )
                .await;
                if ws.is_some() {
                    let ms = start.elapsed().as_millis() as u64;
                    CfIpScanEntry {
                        ip,
                        ok: true,
                        latency_ms: Some(ms),
                        detail: format!("{ms}ms"),
                    }
                } else {
                    CfIpScanEntry {
                        ip,
                        ok: false,
                        latency_ms: None,
                        detail: "timeout/blocked".to_string(),
                    }
                }
            }
        })
        .buffer_unordered(8)
        .collect()
        .await;

    results.sort_by(|a, b| match (a.ok, b.ok) {
        (true, false) => std::cmp::Ordering::Less,
        (false, true) => std::cmp::Ordering::Greater,
        (true, true) => a.latency_ms.cmp(&b.latency_ms),
        (false, false) => a.ip.cmp(&b.ip),
    });
    results
}

/// Measure WS handshake latency and sustained Cloudflare download throughput
/// (512 KiB payload) to detect ISP/DPI bandwidth throttling.
pub async fn run_speed_test(
    config: &Config,
    outbound: &OutboundConnector,
) -> SpeedTestResult {
    let domain = config
        .cf_domains
        .first()
        .map(String::as_str)
        .unwrap_or("f1ndle.biz");
    let record = format!("kws2.{domain}");
    let cf_ip = config.cf_ip();

    // 1. Measure WS handshake RTT to the active CF domain.
    let rtt_start = Instant::now();
    let ws = connect_cf_record_with_outbound_ip(
        &record,
        config.skip_tls_verify,
        Duration::from_secs(5),
        outbound,
        config.cf_no_tls,
        cf_ip,
    )
    .await;
    let rtt_ms = if ws.is_some() {
        rtt_start.elapsed().as_millis() as u64
    } else {
        0
    };
    drop(ws);

    // 2. Measure sustained download throughput over Cloudflare edge (respecting --cf-ip).
    let dial_host = cf_ip.unwrap_or("speed.cloudflare.com");
    let tcp = match outbound.connect(dial_host, 443, Duration::from_secs(5)).await {
        Ok(s) => s,
        Err(e) => {
            return SpeedTestResult {
                ok: false,
                rtt_ms,
                speed_kbps: 0,
                bytes_downloaded: 0,
                throttled: false,
                detail: format!("TCP connect failed: {e}"),
            };
        }
    };
    let _ = tcp.set_nodelay(true);

    let server_name = match ServerName::try_from("speed.cloudflare.com".to_string()) {
        Ok(sn) => sn,
        Err(_) => {
            return SpeedTestResult {
                ok: false,
                rtt_ms,
                speed_kbps: 0,
                bytes_downloaded: 0,
                throttled: false,
                detail: "invalid SNI".to_string(),
            };
        }
    };
    let connector = TlsConnector::from(tls_client_config(config.skip_tls_verify));
    let mut tls = match tokio::time::timeout(
        Duration::from_secs(6),
        connector.connect(server_name, tcp),
    )
    .await
    {
        Ok(Ok(s)) => s,
        Ok(Err(e)) => {
            return SpeedTestResult {
                ok: false,
                rtt_ms,
                speed_kbps: 0,
                bytes_downloaded: 0,
                throttled: false,
                detail: format!("TLS failed: {e}"),
            };
        }
        Err(_) => {
            return SpeedTestResult {
                ok: false,
                rtt_ms,
                speed_kbps: 0,
                bytes_downloaded: 0,
                throttled: true,
                detail: "TLS handshake timed out (SNI blocked)".to_string(),
            };
        }
    };

    let req = format!(
        "GET /__down?bytes={SPEED_TEST_BYTES} HTTP/1.1\r\nHost: speed.cloudflare.com\r\nUser-Agent: Mozilla/5.0\r\nConnection: close\r\n\r\n"
    );
    if let Err(e) = tls.write_all(req.as_bytes()).await {
        return SpeedTestResult {
            ok: false,
            rtt_ms,
            speed_kbps: 0,
            bytes_downloaded: 0,
            throttled: false,
            detail: format!("HTTP write failed: {e}"),
        };
    }
    let _ = tls.flush().await;

    let mut header_buf = Vec::with_capacity(2048);
    let mut chunk = [0u8; 16 * 1024];
    let mut headers_done = false;
    let mut body_bytes: usize = 0;
    let mut transfer_start = Instant::now();
    let deadline = Instant::now() + Duration::from_secs(10);
    let mut timed_out_mid_stream = false;

    while Instant::now() < deadline && body_bytes < SPEED_TEST_BYTES {
        let remaining = deadline.saturating_duration_since(Instant::now());
        if remaining.is_zero() {
            timed_out_mid_stream = true;
            break;
        }
        match tokio::time::timeout(remaining.min(Duration::from_secs(4)), tls.read(&mut chunk)).await
        {
            Ok(Ok(0)) => break,
            Ok(Ok(n)) => {
                if !headers_done {
                    header_buf.extend_from_slice(&chunk[..n]);
                    if let Some(pos) = header_buf.windows(4).position(|w| w == b"\r\n\r\n") {
                        headers_done = true;
                        transfer_start = Instant::now();
                        body_bytes += header_buf.len().saturating_sub(pos + 4);
                        header_buf.clear();
                    } else if header_buf.len() > 16 * 1024 {
                        return SpeedTestResult {
                            ok: false,
                            rtt_ms,
                            speed_kbps: 0,
                            bytes_downloaded: 0,
                            throttled: false,
                            detail: "malformed HTTP headers".to_string(),
                        };
                    }
                } else {
                    body_bytes += n;
                }
            }
            Ok(Err(e)) => {
                if body_bytes == 0 {
                    return SpeedTestResult {
                        ok: false,
                        rtt_ms,
                        speed_kbps: 0,
                        bytes_downloaded: 0,
                        throttled: true,
                        detail: format!("stream reset: {e}"),
                    };
                }
                timed_out_mid_stream = true;
                break;
            }
            Err(_) => {
                timed_out_mid_stream = true;
                break;
            }
        }
    }

    if body_bytes == 0 {
        return SpeedTestResult {
            ok: false,
            rtt_ms,
            speed_kbps: 0,
            bytes_downloaded: 0,
            throttled: true,
            detail: "no payload received (possible DPI stall)".to_string(),
        };
    }

    let elapsed_ms = transfer_start.elapsed().as_millis().max(1) as u64;
    let speed_kbps = (body_bytes as u64).saturating_mul(1000) / elapsed_ms / 1024;
    let throttled = timed_out_mid_stream || speed_kbps < SPEED_THROTTLE_KBPS_THRESHOLD;
    let detail = if throttled {
        format!(
            "~{} KB/s ({} KB) — возможен шейпинг ТСПУ",
            speed_kbps,
            body_bytes / 1024
        )
    } else {
        format!(
            "~{} KB/s ({} KB за {} мс)",
            speed_kbps,
            body_bytes / 1024,
            elapsed_ms
        )
    };

    SpeedTestResult {
        ok: true,
        rtt_ms,
        speed_kbps,
        bytes_downloaded: body_bytes,
        throttled,
        detail,
    }
}
