//! Native pure-Rust VLESS + XHTTP (`packet-up`, GET header uplink, tokenish padding)
//! over HTTP/2 + TLS 1.3 transport.
//!
//! Configuration is injected strictly in-memory via [`set_config`] (JNI on Android)
//! and is never logged, serialized to CLI arguments, or exported.

use std::collections::VecDeque;
use std::collections::hash_map::DefaultHasher;
use std::fmt;
use std::hash::{Hash, Hasher};
use std::io;
use std::net::{IpAddr, SocketAddr};
use std::sync::{Arc, OnceLock, RwLock};
use std::time::{Duration, Instant};

use base64::Engine as _;
use base64::engine::general_purpose::URL_SAFE_NO_PAD;
use bytes::{Buf, Bytes};
use http::header::{HeaderName, HeaderValue, USER_AGENT};
use http::{Method, Request, StatusCode};
use serde::Deserialize;
use tokio::net::TcpStream;
use tokio::sync::Mutex as AsyncMutex;
use tokio::task::JoinHandle;
use tokio_rustls::TlsConnector;
use tracing::{debug, warn};

use crate::stats::STATS;

const BASE62: &[u8] = b"0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
const CLIENT_USER_AGENT: &str =
    "Mozilla/5.0 (Android 14; Mobile; rv:132.0) Gecko/132.0 Firefox/132.0";

/// Raw payload cap per XHTTP GET header uplink request.
/// 6144 raw bytes → 8192 base64url chars → 3 headers (~3000 chars each), safely
/// within CDN, Nginx, and HTTP/2 header-list limits.
const MAX_UPLINK_RAW_CHUNK: usize = 6144;
/// Characters per `X-Data-<i>` header value (matches Xray's 3000..4000 default).
const HEADER_SLICE_MIN: usize = 3000;
const HEADER_SLICE_MAX: usize = 3600;
/// Maximum concurrent in-flight uplink GET streams per VLESS session.
const MAX_IN_FLIGHT_UPLINKS: usize = 6;

fn default_port() -> u16 {
    443
}
fn default_uplink_key() -> String {
    "X-Data".to_string()
}
fn default_padding_key() -> String {
    "dc".to_string()
}
fn default_padding_header() -> String {
    "X-Cache".to_string()
}
fn default_padding_obfs() -> bool {
    true
}
fn default_sc_min_ms() -> u64 {
    30
}
fn default_sc_max_buf() -> usize {
    30
}

#[derive(Clone, Deserialize)]
struct RawWhitelistConfig {
    host: String,
    #[serde(default = "default_port")]
    port: u16,
    #[serde(default)]
    sni: String,
    path: String,
    uuid: String,
    #[serde(default = "default_uplink_key")]
    uplink_data_key: String,
    #[serde(default = "default_padding_key")]
    padding_key: String,
    #[serde(default = "default_padding_header")]
    padding_header: String,
    #[serde(default = "default_padding_obfs")]
    padding_obfs_mode: bool,
    #[serde(default = "default_sc_min_ms")]
    sc_min_posts_interval_ms: u64,
    #[serde(default = "default_sc_max_buf")]
    sc_max_buffered_posts: usize,
}

/// Validated, immutable runtime configuration for the whitelist bypass tunnel.
#[derive(Clone)]
pub struct WhitelistConfig {
    host: String,
    port: u16,
    sni: String,
    path: String,
    uuid_bytes: [u8; 16],
    uplink_data_key: String,
    padding_key: String,
    padding_header: HeaderName,
    padding_obfs_mode: bool,
    sc_min_posts_interval_ms: u64,
    sc_max_buffered_posts: usize,
    fingerprint: u64,
}

impl fmt::Debug for WhitelistConfig {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("WhitelistConfig { <redacted> }")
    }
}

impl WhitelistConfig {
    pub fn from_json(json: &str) -> Result<Self, String> {
        let raw: RawWhitelistConfig =
            serde_json::from_str(json).map_err(|_| "invalid transport config".to_string())?;
        let host = raw.host.trim().to_string();
        if host.is_empty() || host.contains('/') || host.contains(char::is_whitespace) {
            return Err("invalid host".to_string());
        }
        let sni = if raw.sni.trim().is_empty() {
            host.clone()
        } else {
            raw.sni.trim().to_string()
        };
        let mut path = raw.path.trim().to_string();
        if !path.starts_with('/') {
            path.insert(0, '/');
        }
        while path.len() > 1 && path.ends_with('/') {
            path.pop();
        }
        let uuid_bytes = parse_uuid(&raw.uuid)?;
        let padding_header_name = if raw.padding_obfs_mode {
            raw.padding_header.trim().to_ascii_lowercase()
        } else {
            "referer".to_string()
        };
        let padding_header = HeaderName::from_bytes(padding_header_name.as_bytes())
            .map_err(|_| "invalid padding header".to_string())?;
        let uplink_data_key = raw.uplink_data_key.trim().to_ascii_lowercase();
        if uplink_data_key.is_empty() {
            return Err("invalid uplink key".to_string());
        }
        let padding_key = if raw.padding_obfs_mode {
            raw.padding_key.trim().to_string()
        } else {
            "x_padding".to_string()
        };

        let mut hasher = DefaultHasher::new();
        host.hash(&mut hasher);
        raw.port.hash(&mut hasher);
        sni.hash(&mut hasher);
        path.hash(&mut hasher);
        uuid_bytes.hash(&mut hasher);
        let fingerprint = hasher.finish();

        Ok(Self {
            host,
            port: raw.port,
            sni,
            path,
            uuid_bytes,
            uplink_data_key,
            padding_key,
            padding_header,
            padding_obfs_mode: raw.padding_obfs_mode,
            sc_min_posts_interval_ms: raw.sc_min_posts_interval_ms.min(200),
            sc_max_buffered_posts: raw.sc_max_buffered_posts.clamp(4, 30),
            fingerprint,
        })
    }

    fn authority(&self) -> String {
        if self.port == 443 {
            self.host.clone()
        } else {
            format!("{}:{}", self.host, self.port)
        }
    }

    fn base_url(&self) -> String {
        format!("https://{}{}", self.authority(), self.path)
    }
}

static ACTIVE_CONFIG: OnceLock<RwLock<Option<Arc<WhitelistConfig>>>> = OnceLock::new();

fn config_slot() -> &'static RwLock<Option<Arc<WhitelistConfig>>> {
    ACTIVE_CONFIG.get_or_init(|| RwLock::new(None))
}

struct PooledH2 {
    send_request: h2::client::SendRequest<Bytes>,
    fingerprint: u64,
}

static H2_POOL: OnceLock<AsyncMutex<Option<PooledH2>>> = OnceLock::new();

fn h2_pool() -> &'static AsyncMutex<Option<PooledH2>> {
    H2_POOL.get_or_init(|| AsyncMutex::new(None))
}

static H2_TLS_CONFIG: OnceLock<Arc<rustls::ClientConfig>> = OnceLock::new();

fn h2_tls_config() -> Arc<rustls::ClientConfig> {
    crate::server::install_crypto_provider();
    H2_TLS_CONFIG
        .get_or_init(|| {
            let root_store = rustls::RootCertStore {
                roots: webpki_roots::TLS_SERVER_ROOTS.to_vec(),
            };
            let mut cfg = rustls::ClientConfig::builder()
                .with_root_certificates(root_store)
                .with_no_client_auth();
            cfg.alpn_protocols = vec![b"h2".to_vec()];
            cfg.resumption = rustls::client::Resumption::in_memory_sessions(64);
            Arc::new(cfg)
        })
        .clone()
}

/// Enable or disable the in-memory whitelist bypass tunnel using a server-sealed blob
/// (unsealed strictly inside native Rust memory; never exposed in plaintext to Kotlin).
pub fn set_sealed_config(
    enabled: bool,
    sealed_b64: Option<&str>,
    device_hash: Option<&str>,
) -> Result<(), String> {
    if !enabled {
        return set_config(false, None);
    }
    let sealed = sealed_b64.ok_or_else(|| "missing sealed transport".to_string())?;
    let dev = device_hash.ok_or_else(|| "missing device hash".to_string())?;
    let mut json = crate::whitelist_crypto::unseal_transport(dev, sealed)?;
    let res = set_config(true, Some(&json));
    // Overwrite temporary plaintext bytes in RAM immediately after parsing.
    unsafe {
        for b in json.as_bytes_mut() {
            std::ptr::write_volatile(b, 0);
        }
    }
    res
}

/// Enable or disable the in-memory whitelist bypass tunnel configuration.
pub fn set_config(enabled: bool, json: Option<&str>) -> Result<(), String> {
    let next = if enabled {
        let raw = json.ok_or_else(|| "missing transport config".to_string())?;
        Some(Arc::new(WhitelistConfig::from_json(raw)?))
    } else {
        None
    };

    if let Ok(mut guard) = config_slot().write() {
        *guard = next;
    }
    clear_pool();
    Ok(())
}

pub fn active_config() -> Option<Arc<WhitelistConfig>> {
    config_slot().read().ok().and_then(|g| g.clone())
}

pub fn is_enabled() -> bool {
    config_slot().read().ok().is_some_and(|g| g.is_some())
}

/// Drop any cached HTTP/2 connection so the next stream dials fresh (e.g. after network change).
pub fn clear_pool() {
    if let Some(pool) = H2_POOL.get()
        && let Ok(mut guard) = pool.try_lock()
    {
        *guard = None;
    }
}

async fn drop_pool_if_matching(fingerprint: u64) {
    let mut guard = h2_pool().lock().await;
    if guard.as_ref().is_some_and(|p| p.fingerprint == fingerprint) {
        *guard = None;
    }
}

async fn get_h2_sender(
    cfg: &WhitelistConfig,
    timeout: Duration,
) -> io::Result<h2::client::SendRequest<Bytes>> {
    // Fast path: reuse existing live HTTP/2 connection
    {
        let mut guard = h2_pool().lock().await;
        if let Some(pooled) = guard.as_ref() {
            if pooled.fingerprint == cfg.fingerprint {
                let candidate = pooled.send_request.clone();
                drop(guard);
                if let Ok(Ok(ready)) =
                    tokio::time::timeout(Duration::from_secs(3), candidate.ready()).await
                {
                    return Ok(ready);
                }
                drop_pool_if_matching(cfg.fingerprint).await;
            } else {
                *guard = None;
            }
        }
    }

    // Slow path: establish a fresh TCP + TLS(h2) + HTTP/2 connection under lock
    let mut guard = h2_pool().lock().await;
    if let Some(pooled) = guard.as_ref()
        && pooled.fingerprint == cfg.fingerprint
    {
        if let Ok(Ok(ready)) = tokio::time::timeout(
            Duration::from_secs(3),
            pooled.send_request.clone().ready(),
        )
        .await
        {
            return Ok(ready);
        }
        *guard = None;
    }

    let send_req = dial_h2(cfg, timeout).await?;
    let cloned = send_req.clone();
    *guard = Some(PooledH2 {
        send_request: send_req,
        fingerprint: cfg.fingerprint,
    });
    drop(guard);

    cloned
        .ready()
        .await
        .map_err(|e| io::Error::other(format!("h2 ready failed: {e}")))
}

async fn dial_h2(
    cfg: &WhitelistConfig,
    timeout: Duration,
) -> io::Result<h2::client::SendRequest<Bytes>> {
    let addrs_iter = tokio::time::timeout(
        timeout,
        tokio::net::lookup_host((cfg.host.as_str(), cfg.port)),
    )
    .await
    .map_err(|_| io::Error::new(io::ErrorKind::TimedOut, "whitelist DNS timeout"))??;

    // Prefer IPv4 first on mobile networks, falling back to IPv6.
    let mut v4: Vec<SocketAddr> = Vec::new();
    let mut v6: Vec<SocketAddr> = Vec::new();
    for addr in addrs_iter {
        if addr.is_ipv4() {
            v4.push(addr);
        } else {
            v6.push(addr);
        }
    }
    v4.extend(v6);
    if v4.is_empty() {
        return Err(io::Error::new(
            io::ErrorKind::AddrNotAvailable,
            "whitelist DNS returned no addresses",
        ));
    }

    let mut last_err = io::Error::new(io::ErrorKind::ConnectionRefused, "tcp connect failed");
    let mut connected_tcp: Option<TcpStream> = None;
    for addr in v4.into_iter().take(4) {
        match tokio::time::timeout(timeout, TcpStream::connect(addr)).await {
            Ok(Ok(stream)) => {
                let _ = stream.set_nodelay(true);
                connected_tcp = Some(stream);
                break;
            }
            Ok(Err(e)) => last_err = e,
            Err(_) => {
                last_err = io::Error::new(io::ErrorKind::TimedOut, "whitelist TCP timeout");
            }
        }
    }
    let tcp = connected_tcp.ok_or(last_err)?;

    let server_name = rustls_pki_types::ServerName::try_from(cfg.sni.clone())
        .map_err(|_| io::Error::new(io::ErrorKind::InvalidInput, "invalid SNI"))?;
    let connector = TlsConnector::from(h2_tls_config());
    let tls = tokio::time::timeout(timeout, connector.connect(server_name, tcp))
        .await
        .map_err(|_| io::Error::new(io::ErrorKind::TimedOut, "whitelist TLS timeout"))??;

    let (send_req, h2_conn) = tokio::time::timeout(
        timeout,
        h2::client::Builder::new()
            .initial_window_size(2 * 1024 * 1024)
            .initial_connection_window_size(4 * 1024 * 1024)
            .max_frame_size(16384)
            .enable_push(false)
            .handshake(tls),
    )
    .await
    .map_err(|_| io::Error::new(io::ErrorKind::TimedOut, "whitelist H2 handshake timeout"))?
    .map_err(|e| io::Error::other(format!("h2 handshake error: {e}")))?;

    let fp = cfg.fingerprint;
    tokio::spawn(async move {
        if let Err(e) = h2_conn.await {
            debug!("whitelist h2 transport closed: {}", e);
        }
        drop_pool_if_matching(fp).await;
    });

    Ok(send_req)
}

/// Generate a random UUIDv4 string (`xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx`) for XHTTP session ID.
fn random_session_id() -> String {
    let mut b: [u8; 16] = rand::random();
    b[6] = (b[6] & 0x0f) | 0x40;
    b[8] = (b[8] & 0x3f) | 0x80;
    format!(
        "{:02x}{:02x}{:02x}{:02x}-{:02x}{:02x}-{:02x}{:02x}-{:02x}{:02x}-{:02x}{:02x}{:02x}{:02x}{:02x}{:02x}",
        b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7], b[8], b[9], b[10], b[11], b[12], b[13], b[14], b[15]
    )
}

/// Generate tokenish Base62 padding whose HPACK Huffman length sits comfortably inside [100, 1000].
fn random_tokenish_padding() -> String {
    let extra = (rand::random::<u16>() as usize) % 340;
    let len = 240 + extra; // 240..580 base62 chars → ~190..470 Huffman bytes (well inside 100..1000)
    let mut out = String::with_capacity(len);
    for _ in 0..len {
        let idx = (rand::random::<u8>() as usize) % BASE62.len();
        out.push(BASE62[idx] as char);
    }
    out
}

fn build_padding_header_value(cfg: &WhitelistConfig) -> io::Result<HeaderValue> {
    let token = if cfg.padding_obfs_mode {
        random_tokenish_padding()
    } else {
        "X".repeat(200 + ((rand::random::<u16>() as usize) % 300))
    };
    let val = format!("{}?{}={}", cfg.base_url(), cfg.padding_key, token);
    HeaderValue::from_str(&val)
        .map_err(|_| io::Error::new(io::ErrorKind::InvalidInput, "invalid padding header"))
}

/// Parse a standard dashed or undashed 32-hex-char UUID into 16 bytes.
pub fn parse_uuid(s: &str) -> Result<[u8; 16], String> {
    let cleaned: String = s.chars().filter(|c| *c != '-' && !c.is_whitespace()).collect();
    if cleaned.len() != 32 {
        return Err("invalid uuid length".to_string());
    }
    let bytes = hex::decode(&cleaned).map_err(|_| "invalid uuid hex".to_string())?;
    let mut out = [0u8; 16];
    out.copy_from_slice(&bytes);
    Ok(out)
}

/// Encode VLESS v0 TCP request header + initial payload.
pub fn encode_vless_tcp_request(
    uuid: &[u8; 16],
    dst: &str,
    port: u16,
    initial_payload: &[u8],
) -> io::Result<Vec<u8>> {
    let mut buf = Vec::with_capacity(32 + dst.len() + initial_payload.len());
    buf.push(0x00); // VLESS version 0
    buf.extend_from_slice(uuid);
    buf.push(0x00); // addons length = 0
    buf.push(0x01); // command = TCP
    buf.extend_from_slice(&port.to_be_bytes());
    if let Ok(ip) = dst.parse::<IpAddr>() {
        match ip {
            IpAddr::V4(v4) => {
                buf.push(0x01);
                buf.extend_from_slice(&v4.octets());
            }
            IpAddr::V6(v6) => {
                buf.push(0x03);
                buf.extend_from_slice(&v6.octets());
            }
        }
    } else {
        let dom = dst.as_bytes();
        if dom.is_empty() || dom.len() > 255 {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "invalid target host",
            ));
        }
        buf.push(0x02);
        buf.push(dom.len() as u8);
        buf.extend_from_slice(dom);
    }
    buf.extend_from_slice(initial_payload);
    Ok(buf)
}

/// Build an XHTTP `packet-up` uplink GET request carrying `payload` in `X-Data-0..N` headers.
fn build_uplink_request(
    cfg: &WhitelistConfig,
    session_id: &str,
    seq: u64,
    payload: &[u8],
) -> io::Result<Request<()>> {
    let uri = format!("{}/{}/{}", cfg.base_url(), session_id, seq);
    let mut builder = Request::builder()
        .method(Method::GET)
        .uri(&uri)
        .header(USER_AGENT, HeaderValue::from_static(CLIENT_USER_AGENT))
        .header(cfg.padding_header.clone(), build_padding_header_value(cfg)?);

    let encoded = URL_SAFE_NO_PAD.encode(payload);
    let mut offset = 0usize;
    let mut idx = 0usize;
    while offset < encoded.len() {
        let span = HEADER_SLICE_MIN
            + ((rand::random::<u16>() as usize) % (HEADER_SLICE_MAX - HEADER_SLICE_MIN + 1));
        let end = (offset + span).min(encoded.len());
        let h_name_str = format!("{}-{}", cfg.uplink_data_key, idx);
        let h_name = HeaderName::from_bytes(h_name_str.as_bytes())
            .map_err(|_| io::Error::new(io::ErrorKind::InvalidInput, "invalid data header"))?;
        let h_val = HeaderValue::from_str(&encoded[offset..end])
            .map_err(|_| io::Error::new(io::ErrorKind::InvalidInput, "invalid data header value"))?;
        builder = builder.header(h_name, h_val);
        offset = end;
        idx += 1;
    }

    builder
        .body(())
        .map_err(|e| io::Error::other(format!("build uplink request failed: {e}")))
}

fn build_downlink_request(cfg: &WhitelistConfig, session_id: &str) -> io::Result<Request<()>> {
    let uri = format!("{}/{}", cfg.base_url(), session_id);
    Request::builder()
        .method(Method::GET)
        .uri(&uri)
        .header(USER_AGENT, HeaderValue::from_static(CLIENT_USER_AGENT))
        .header(cfg.padding_header.clone(), build_padding_header_value(cfg)?)
        .body(())
        .map_err(|e| io::Error::other(format!("build downlink request failed: {e}")))
}

async fn send_single_uplink(
    cfg: &WhitelistConfig,
    session_id: &str,
    seq: u64,
    payload: &[u8],
    timeout: Duration,
) -> io::Result<()> {
    for attempt in 0..2 {
        let mut sender = get_h2_sender(cfg, timeout).await?;
        let req = build_uplink_request(cfg, session_id, seq, payload)?;
        let send_res = sender.send_request(req, true);
        let resp_fut = match send_res {
            Ok((fut, _)) => fut,
            Err(e) => {
                drop_pool_if_matching(cfg.fingerprint).await;
                if attempt == 0 {
                    continue;
                }
                return Err(io::Error::other(format!("xhttp uplink send failed: {e}")));
            }
        };

        let resp = match tokio::time::timeout(timeout, resp_fut).await {
            Ok(Ok(r)) => r,
            Ok(Err(e)) => {
                drop_pool_if_matching(cfg.fingerprint).await;
                if attempt == 0 {
                    continue;
                }
                return Err(io::Error::other(format!("xhttp uplink resp failed: {e}")));
            }
            Err(_) => {
                return Err(io::Error::new(
                    io::ErrorKind::TimedOut,
                    "xhttp uplink response timeout",
                ));
            }
        };

        if resp.status() != StatusCode::OK {
            if resp.status() == StatusCode::FORBIDDEN || resp.status() == StatusCode::UNAUTHORIZED {
                warn!("whitelist tunnel rejected (HTTP {}) — проверьте статус подписки", resp.status().as_u16());
            }
            return Err(io::Error::new(
                io::ErrorKind::PermissionDenied,
                format!("xhttp uplink rejected (HTTP {})", resp.status().as_u16()),
            ));
        }

        // Drain empty/small response body cleanly so H2 stream finishes without RST_STREAM.
        let mut body = resp.into_body();
        while let Some(chunk) = body.data().await {
            if let Ok(b) = chunk {
                let _ = body.flow_control().release_capacity(b.len());
            } else {
                break;
            }
        }
        return Ok(());
    }
    Err(io::Error::other("xhttp uplink retries exhausted"))
}

enum ReaderState {
    AwaitingHeaders {
        fut: h2::client::ResponseFuture,
        timeout: Duration,
        started: Instant,
        fingerprint: u64,
    },
    Streaming(h2::RecvStream),
    Closed,
}

/// Downlink reader half of a VLESS + XHTTP session.
pub struct VlessXhttpReader {
    state: ReaderState,
    vless_parsed: bool,
    header_buf: Vec<u8>,
    pending: Bytes,
}

impl VlessXhttpReader {
    pub async fn read(&mut self, out: &mut [u8]) -> io::Result<usize> {
        if out.is_empty() {
            return Ok(0);
        }

        loop {
            if !self.pending.is_empty() {
                let n = self.pending.len().min(out.len());
                out[..n].copy_from_slice(&self.pending[..n]);
                self.pending.advance(n);
                return Ok(n);
            }

            // Lazily resolve downlink HTTP/2 response headers so uplink packets (seq >= 1)
            // are never blocked waiting for the CDN to flush downlink headers.
            if matches!(self.state, ReaderState::AwaitingHeaders { .. }) {
                let prev = std::mem::replace(&mut self.state, ReaderState::Closed);
                if let ReaderState::AwaitingHeaders {
                    fut,
                    timeout,
                    started,
                    fingerprint,
                } = prev
                {
                    let dl_resp = match tokio::time::timeout(timeout, fut).await {
                        Ok(Ok(r)) => r,
                        Ok(Err(e)) => {
                            drop_pool_if_matching(fingerprint).await;
                            STATS.record_ws_failure();
                            return Err(io::Error::other(format!("xhttp downlink resp failed: {e}")));
                        }
                        Err(_) => {
                            STATS.record_ws_failure();
                            return Err(io::Error::new(
                                io::ErrorKind::TimedOut,
                                "xhttp downlink handshake timeout",
                            ));
                        }
                    };

                    if dl_resp.status() != StatusCode::OK {
                        STATS.record_ws_failure();
                        warn!(
                            "whitelist xhttp downlink rejected (HTTP {})",
                            dl_resp.status().as_u16()
                        );
                        return Err(io::Error::new(
                            io::ErrorKind::PermissionDenied,
                            format!("xhttp downlink rejected (HTTP {})", dl_resp.status().as_u16()),
                        ));
                    }

                    let rtt_ms = started.elapsed().as_millis().max(1) as u64;
                    STATS.record_rtt_ms(rtt_ms);
                    self.state = ReaderState::Streaming(dl_resp.into_body());
                }
            }

            let recv = match &mut self.state {
                ReaderState::Streaming(r) => r,
                _ => return Ok(0),
            };

            let next_chunk = match recv.data().await {
                Some(Ok(chunk)) => {
                    if !chunk.is_empty() {
                        let _ = recv.flow_control().release_capacity(chunk.len());
                    }
                    chunk
                }
                Some(Err(e)) => {
                    self.state = ReaderState::Closed;
                    return Err(io::Error::new(
                        io::ErrorKind::ConnectionReset,
                        format!("xhttp downlink error: {e}"),
                    ));
                }
                None => {
                    self.state = ReaderState::Closed;
                    return Ok(0);
                }
            };

            if next_chunk.is_empty() {
                continue;
            }

            if !self.vless_parsed {
                self.header_buf.extend_from_slice(&next_chunk);
                if self.header_buf.len() < 2 {
                    continue;
                }
                let version = self.header_buf[0];
                if version != 0x00 {
                    self.state = ReaderState::Closed;
                    return Err(io::Error::new(
                        io::ErrorKind::InvalidData,
                        format!("unexpected VLESS response version {version}"),
                    ));
                }
                let addons_len = self.header_buf[1] as usize;
                let total_hdr = 2 + addons_len;
                if self.header_buf.len() < total_hdr {
                    continue;
                }
                self.vless_parsed = true;
                if self.header_buf.len() > total_hdr {
                    self.pending = Bytes::copy_from_slice(&self.header_buf[total_hdr..]);
                }
                self.header_buf.clear();
                self.header_buf.shrink_to_fit();
            } else {
                self.pending = next_chunk;
            }
        }
    }
}

/// Uplink writer half of a VLESS + XHTTP session.
pub struct VlessXhttpWriter {
    cfg: Arc<WhitelistConfig>,
    session_id: String,
    next_seq: u64,
    timeout: Duration,
    last_burst_send: Instant,
    in_flight: VecDeque<JoinHandle<io::Result<()>>>,
}

impl VlessXhttpWriter {
    pub async fn write_all(&mut self, data: &[u8]) -> io::Result<()> {
        let max_in_flight = MAX_IN_FLIGHT_UPLINKS.min(self.cfg.sc_max_buffered_posts / 2).max(2);
        let min_interval = Duration::from_millis(self.cfg.sc_min_posts_interval_ms);

        for chunk in data.chunks(MAX_UPLINK_RAW_CHUNK) {
            // Reap finished tasks and propagate errors early
            while let Some(front) = self.in_flight.front() {
                if !front.is_finished() {
                    break;
                }
                let h = self.in_flight.pop_front().unwrap();
                match h.await {
                    Ok(Ok(())) => {}
                    Ok(Err(e)) => return Err(e),
                    Err(e) => return Err(io::Error::other(format!("uplink task join error: {e}"))),
                }
            }

            // Backpressure if too many packets are already in flight
            while self.in_flight.len() >= max_in_flight {
                let h = self.in_flight.pop_front().unwrap();
                match h.await {
                    Ok(Ok(())) => {}
                    Ok(Err(e)) => return Err(e),
                    Err(e) => return Err(io::Error::other(format!("uplink task join error: {e}"))),
                }
            }

            // Light pacing only during back-to-back upload bursts
            if !self.in_flight.is_empty() && !min_interval.is_zero() {
                let elapsed = self.last_burst_send.elapsed();
                if elapsed < min_interval {
                    tokio::time::sleep(min_interval - elapsed).await;
                }
            }

            let seq = self.next_seq;
            self.next_seq += 1;
            self.last_burst_send = Instant::now();

            let cfg = Arc::clone(&self.cfg);
            let sid = self.session_id.clone();
            let owned = chunk.to_vec();
            let timeout = self.timeout;
            let handle = tokio::spawn(async move {
                send_single_uplink(&cfg, &sid, seq, &owned, timeout).await
            });
            self.in_flight.push_back(handle);
        }
        Ok(())
    }

    pub async fn finish(&mut self) {
        while let Some(h) = self.in_flight.pop_front() {
            let _ = h.await;
        }
    }
}

impl Drop for VlessXhttpWriter {
    fn drop(&mut self) {
        for h in self.in_flight.drain(..) {
            h.abort();
        }
    }
}

/// Open a VLESS + XHTTP (`packet-up`) TCP stream to `dst:port` carrying `initial_payload`
/// inside packet `seq = 0`.
///
/// The downlink GET stream is sent immediately alongside `seq = 0`, and its response
/// headers are awaited lazily inside [`VlessXhttpReader::read`] so the caller can begin
/// sending `seq >= 1` packets immediately without deadlocking behind CDN response buffering.
pub async fn connect(
    cfg: &Arc<WhitelistConfig>,
    dst: &str,
    port: u16,
    initial_payload: &[u8],
    timeout: Duration,
) -> io::Result<(VlessXhttpReader, VlessXhttpWriter)> {
    let started = Instant::now();
    let session_id = random_session_id();
    let seq0_bytes = encode_vless_tcp_request(&cfg.uuid_bytes, dst, port, initial_payload)?;

    // Open downlink GET stream (retry once if cached H2 connection closed across runtime restarts)
    let mut dl_resp_fut_opt = None;
    let mut last_dl_err = None;
    for attempt in 0..2 {
        let mut sender = get_h2_sender(cfg, timeout).await?;
        let dl_req = build_downlink_request(cfg, &session_id)?;
        match sender.send_request(dl_req, true) {
            Ok((fut, _)) => {
                dl_resp_fut_opt = Some(fut);
                break;
            }
            Err(e) => {
                drop_pool_if_matching(cfg.fingerprint).await;
                last_dl_err = Some(io::Error::other(format!("xhttp downlink send failed: {e}")));
                if attempt == 0 {
                    continue;
                }
            }
        }
    }
    let dl_resp_fut = dl_resp_fut_opt
        .ok_or_else(|| last_dl_err.unwrap_or_else(|| io::Error::other("xhttp downlink failed")))?;

    // Send VLESS request header + initial payload as uplink packet seq=0.
    // Xray responds 200 OK immediately on uplink GET without waiting for remote server bytes.
    if let Err(e) = send_single_uplink(cfg, &session_id, 0, &seq0_bytes, timeout).await {
        STATS.record_ws_failure();
        return Err(e);
    }

    let rtt_ms = started.elapsed().as_millis().max(1) as u64;
    STATS.record_rtt_ms(rtt_ms);
    STATS.record_route("Белые списки (XHTTP)", "Protected CDN");

    let reader = VlessXhttpReader {
        state: ReaderState::AwaitingHeaders {
            fut: dl_resp_fut,
            timeout: timeout.max(Duration::from_secs(20)),
            started,
            fingerprint: cfg.fingerprint,
        },
        vless_parsed: false,
        header_buf: Vec::with_capacity(16),
        pending: Bytes::new(),
    };
    let writer = VlessXhttpWriter {
        cfg: Arc::clone(cfg),
        session_id,
        next_seq: 1,
        timeout,
        last_burst_send: Instant::now(),
        in_flight: VecDeque::new(),
    };

    Ok((reader, writer))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn uuid_parsing_accepts_dashed_and_raw() {
        let u1 = parse_uuid("11223344-5566-4777-8888-99aabbccddee").unwrap();
        let u2 = parse_uuid("1122334455664777888899aabbccddee").unwrap();
        assert_eq!(u1, u2);
        assert_eq!(u1[0], 0x11);
        assert_eq!(u1[15], 0xee);
        assert!(parse_uuid("not-a-uuid").is_err());
    }

    #[test]
    fn vless_tcp_header_ipv4_encoding() {
        let uuid = [0x11u8; 16];
        let out = encode_vless_tcp_request(&uuid, "149.154.167.51", 443, b"PING").unwrap();
        assert_eq!(out[0], 0x00);
        assert_eq!(&out[1..17], &uuid);
        assert_eq!(out[17], 0x00); // addons len
        assert_eq!(out[18], 0x01); // TCP
        assert_eq!(&out[19..21], &[0x01, 0xBB]); // 443
        assert_eq!(out[21], 0x01); // IPv4
        assert_eq!(&out[22..26], &[149, 154, 167, 51]);
        assert_eq!(&out[26..], b"PING");
    }

    #[test]
    fn debug_redacts_sensitive_fields() {
        let json = r#"{
            "host": "secret.example.test",
            "port": 443,
            "path": "/secretpath123",
            "uuid": "11223344-5566-4777-8888-99aabbccddee"
        }"#;
        let cfg = WhitelistConfig::from_json(json).unwrap();
        let dbg = format!("{:?}", cfg);
        assert!(!dbg.contains("secret.example.test"));
        assert!(!dbg.contains("secretpath123"));
        assert!(!dbg.contains("11223344"));
    }

    #[test]
    fn uplink_headers_split_large_payload() {
        let json = r#"{
            "host": "cdn.example.test",
            "port": 443,
            "path": "/p",
            "uuid": "11223344-5566-4777-8888-99aabbccddee",
            "uplink_data_key": "X-Data",
            "padding_header": "X-Cache",
            "padding_key": "dc"
        }"#;
        let cfg = WhitelistConfig::from_json(json).unwrap();
        let payload = vec![0xABu8; 6000];
        let req = build_uplink_request(&cfg, "sid-1", 0, &payload).unwrap();
        assert!(req.headers().contains_key("x-cache"));
        assert!(req.headers().contains_key("x-data-0"));
        assert!(req.headers().contains_key("x-data-1"));
        let mut joined = String::new();
        for i in 0..10 {
            if let Some(v) = req.headers().get(format!("x-data-{i}")) {
                joined.push_str(v.to_str().unwrap());
            } else {
                break;
            }
        }
        let decoded = URL_SAFE_NO_PAD.decode(joined.as_bytes()).unwrap();
        assert_eq!(decoded, payload);
    }
}
