//! Built-in DNS-over-HTTPS (RFC 8484) resolver with TTL caching.
//!
//! Uses direct IP bootstrap connections to well-known DoH providers
//! (`1.1.1.1`, `8.8.8.8`, `9.9.9.9`, `94.140.14.14`) so hostname resolution
//! bypasses ISP DNS tampering and blocking without needing system DNS first.

use std::collections::HashMap;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr};
use std::sync::{Arc, Mutex as StdMutex, OnceLock};
use std::time::{Duration, Instant};

use rustls::pki_types::ServerName;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;
use tokio_rustls::TlsConnector;
use url::Url;

const MAX_DOH_RESPONSE_BYTES: usize = 64 * 1024;
const MIN_CACHE_TTL_SECS: u64 = 30;
const MAX_CACHE_TTL_SECS: u64 = 600;

static DOH_TLS_CONFIG: OnceLock<Arc<rustls::ClientConfig>> = OnceLock::new();

fn doh_tls_config() -> Arc<rustls::ClientConfig> {
    DOH_TLS_CONFIG
        .get_or_init(|| {
            let mut root_store = rustls::RootCertStore::empty();
            root_store.extend(webpki_roots::TLS_SERVER_ROOTS.iter().cloned());
            let mut cfg = rustls::ClientConfig::builder()
                .with_root_certificates(root_store)
                .with_no_client_auth();
            cfg.resumption = rustls::client::Resumption::in_memory_sessions(32);
            Arc::new(cfg)
        })
        .clone()
}

#[derive(Clone, Debug)]
struct DohEndpoint {
    dial_host: String,
    dial_port: u16,
    sni_host: String,
    path: String,
    label: String,
}

struct CacheEntry {
    ips: Vec<IpAddr>,
    expires: Instant,
}

/// Thread-safe, cached RFC 8484 DNS-over-HTTPS resolver.
pub struct DohResolver {
    endpoint: DohEndpoint,
    cache: StdMutex<HashMap<String, CacheEntry>>,
}

impl DohResolver {
    /// Parse a `--doh` provider alias (`cloudflare`, `google`, `quad9`,
    /// `adguard`, `off`) or a custom `https://...` DoH endpoint URL.
    pub fn parse(spec: &str) -> Result<Option<Self>, String> {
        let trimmed = spec.trim();
        if trimmed.is_empty()
            || trimmed.eq_ignore_ascii_case("off")
            || trimmed.eq_ignore_ascii_case("none")
        {
            return Ok(None);
        }

        let endpoint = match trimmed.to_ascii_lowercase().as_str() {
            "cloudflare" | "cf" | "1.1.1.1" => DohEndpoint {
                dial_host: "1.1.1.1".to_string(),
                dial_port: 443,
                sni_host: "cloudflare-dns.com".to_string(),
                path: "/dns-query".to_string(),
                label: "Cloudflare DoH (1.1.1.1)".to_string(),
            },
            "google" | "8.8.8.8" => DohEndpoint {
                dial_host: "8.8.8.8".to_string(),
                dial_port: 443,
                sni_host: "dns.google".to_string(),
                path: "/dns-query".to_string(),
                label: "Google DoH (8.8.8.8)".to_string(),
            },
            "quad9" | "9.9.9.9" => DohEndpoint {
                dial_host: "9.9.9.9".to_string(),
                dial_port: 443,
                sni_host: "dns.quad9.net".to_string(),
                path: "/dns-query".to_string(),
                label: "Quad9 DoH (9.9.9.9)".to_string(),
            },
            "adguard" | "94.140.14.14" => DohEndpoint {
                dial_host: "94.140.14.14".to_string(),
                dial_port: 443,
                sni_host: "dns.adguard-dns.com".to_string(),
                path: "/dns-query".to_string(),
                label: "AdGuard DoH (94.140.14.14)".to_string(),
            },
            _ => {
                let parsed = Url::parse(trimmed)
                    .map_err(|e| format!("invalid --doh value '{trimmed}': {e}"))?;
                if parsed.scheme() != "https" {
                    return Err(format!("--doh URL must use https://, got '{trimmed}'"));
                }
                let host = parsed
                    .host_str()
                    .ok_or_else(|| format!("--doh URL missing host: '{trimmed}'"))?
                    .trim_matches(['[', ']'])
                    .to_string();
                let port = parsed.port().unwrap_or(443);
                let path = if parsed.path().is_empty() || parsed.path() == "/" {
                    "/dns-query".to_string()
                } else {
                    match parsed.query() {
                        Some(q) => format!("{}?{}", parsed.path(), q),
                        None => parsed.path().to_string(),
                    }
                };
                DohEndpoint {
                    dial_host: host.clone(),
                    dial_port: port,
                    sni_host: host.clone(),
                    path,
                    label: format!("Custom DoH ({host})"),
                }
            }
        };

        Ok(Some(Self {
            endpoint,
            cache: StdMutex::new(HashMap::new()),
        }))
    }

    pub fn summary(&self) -> &str {
        &self.endpoint.label
    }

    pub fn clear_cache(&self) {
        if let Ok(mut guard) = self.cache.lock() {
            guard.clear();
        }
    }

    /// Resolve IPv4 `A` records for `host` using DoH, returning cached results
    /// when still fresh.
    pub async fn resolve_a(&self, host: &str, timeout: Duration) -> Result<Vec<IpAddr>, String> {
        self.resolve_qtype(host, 1, "a", timeout).await
    }

    /// Resolve IPv6 `AAAA` records for `host` using DoH.
    pub async fn resolve_aaaa(&self, host: &str, timeout: Duration) -> Result<Vec<IpAddr>, String> {
        self.resolve_qtype(host, 28, "aaaa", timeout).await
    }

    /// Resolve `host` returning IPv6 first when `prefer_ipv6` is set, with
    /// IPv4 records appended as immediate fallback.
    pub async fn resolve_host(
        &self,
        host: &str,
        timeout: Duration,
        prefer_ipv6: bool,
    ) -> Result<Vec<IpAddr>, String> {
        let host_clean = host.trim().trim_end_matches('.');
        if let Ok(ip) = host_clean.parse::<IpAddr>() {
            return Ok(vec![ip]);
        }
        if !prefer_ipv6 {
            return self.resolve_a(host_clean, timeout).await;
        }
        let (v6_res, v4_res) = tokio::join!(
            self.resolve_aaaa(host_clean, timeout),
            self.resolve_a(host_clean, timeout),
        );
        let mut combined = Vec::new();
        if let Ok(v6) = v6_res {
            combined.extend(v6);
        }
        if let Ok(v4) = v4_res {
            combined.extend(v4);
        }
        if combined.is_empty() {
            Err(format!("DoH returned no AAAA/A records for {host_clean}"))
        } else {
            Ok(combined)
        }
    }

    async fn resolve_qtype(
        &self,
        host: &str,
        qtype: u16,
        prefix: &str,
        timeout: Duration,
    ) -> Result<Vec<IpAddr>, String> {
        let host_clean = host.trim().trim_end_matches('.');
        if let Ok(ip) = host_clean.parse::<IpAddr>() {
            return Ok(vec![ip]);
        }

        let cache_key = format!("{prefix}:{}", host_clean.to_ascii_lowercase());
        let now = Instant::now();
        if let Ok(guard) = self.cache.lock()
            && let Some(entry) = guard.get(&cache_key)
            && now < entry.expires
            && !entry.ips.is_empty()
        {
            return Ok(entry.ips.clone());
        }

        let query = build_dns_query(host_clean, qtype)?;
        let raw_dns = tokio::time::timeout(timeout, self.exchange_wire(&query))
            .await
            .map_err(|_| "DoH request timed out".to_string())??;

        let (ips, ttl_secs) = parse_dns_response(&raw_dns, qtype)?;
        if ips.is_empty() {
            return Err(format!("DoH returned no {prefix} records for {host_clean}"));
        }

        let ttl = Duration::from_secs(ttl_secs.clamp(MIN_CACHE_TTL_SECS, MAX_CACHE_TTL_SECS));
        if let Ok(mut guard) = self.cache.lock() {
            if guard.len() > 256 {
                let now_evict = Instant::now();
                guard.retain(|_, v| v.expires > now_evict);
            }
            guard.insert(
                cache_key,
                CacheEntry {
                    ips: ips.clone(),
                    expires: Instant::now() + ttl,
                },
            );
        }

        Ok(ips)
    }

    async fn exchange_wire(&self, query: &[u8]) -> Result<Vec<u8>, String> {
        let tcp = TcpStream::connect((self.endpoint.dial_host.as_str(), self.endpoint.dial_port))
            .await
            .map_err(|e| format!("DoH TCP connect failed: {e}"))?;
        let _ = tcp.set_nodelay(true);

        let server_name = ServerName::try_from(self.endpoint.sni_host.clone())
            .map_err(|e| format!("invalid DoH SNI: {e}"))?;
        let connector = TlsConnector::from(doh_tls_config());
        let mut tls = connector
            .connect(server_name, tcp)
            .await
            .map_err(|e| format!("DoH TLS handshake failed: {e}"))?;

        let header = format!(
            "POST {} HTTP/1.1\r\nHost: {}\r\nContent-Type: application/dns-message\r\nAccept: application/dns-message\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
            self.endpoint.path,
            self.endpoint.sni_host,
            query.len(),
        );
        tls.write_all(header.as_bytes())
            .await
            .map_err(|e| format!("DoH write header failed: {e}"))?;
        tls.write_all(query)
            .await
            .map_err(|e| format!("DoH write query failed: {e}"))?;
        tls.flush()
            .await
            .map_err(|e| format!("DoH flush failed: {e}"))?;

        let mut resp_buf = Vec::with_capacity(1024);
        let mut chunk = [0u8; 4096];
        loop {
            let n = tls
                .read(&mut chunk)
                .await
                .map_err(|e| format!("DoH read failed: {e}"))?;
            if n == 0 {
                break;
            }
            if resp_buf.len() + n > MAX_DOH_RESPONSE_BYTES {
                return Err("DoH response too large".to_string());
            }
            resp_buf.extend_from_slice(&chunk[..n]);
        }

        extract_http_body(&resp_buf)
    }
}

fn extract_http_body(raw: &[u8]) -> Result<Vec<u8>, String> {
    let header_end = raw
        .windows(4)
        .position(|w| w == b"\r\n\r\n")
        .ok_or_else(|| "incomplete DoH HTTP response".to_string())?;
    let header_bytes = &raw[..header_end + 4];
    let body_bytes = &raw[header_end + 4..];

    let mut headers = [httparse::EMPTY_HEADER; 32];
    let mut parsed = httparse::Response::new(&mut headers);
    match parsed
        .parse(header_bytes)
        .map_err(|e| format!("DoH HTTP parse error: {e}"))?
    {
        httparse::Status::Complete(_) => {}
        httparse::Status::Partial => return Err("partial DoH HTTP headers".to_string()),
    }

    let code = parsed.code.unwrap_or(0);
    if code != 200 {
        return Err(format!("DoH HTTP status {code}"));
    }

    let chunked = parsed.headers.iter().any(|h| {
        h.name.eq_ignore_ascii_case("transfer-encoding")
            && std::str::from_utf8(h.value)
                .map(|v| v.to_ascii_lowercase().contains("chunked"))
                .unwrap_or(false)
    });

    if chunked {
        decode_chunked(body_bytes)
    } else {
        Ok(body_bytes.to_vec())
    }
}

fn decode_chunked(mut data: &[u8]) -> Result<Vec<u8>, String> {
    let mut out = Vec::new();
    loop {
        let crlf = data
            .windows(2)
            .position(|w| w == b"\r\n")
            .ok_or_else(|| "malformed chunked DoH body".to_string())?;
        let size_str = std::str::from_utf8(&data[..crlf])
            .map_err(|_| "invalid chunk size UTF-8".to_string())?
            .split(';')
            .next()
            .unwrap_or("")
            .trim();
        let size = usize::from_str_radix(size_str, 16)
            .map_err(|_| format!("invalid chunk size '{size_str}'"))?;
        data = &data[crlf + 2..];
        if size == 0 {
            break;
        }
        if data.len() < size + 2 {
            return Err("truncated chunked DoH body".to_string());
        }
        out.extend_from_slice(&data[..size]);
        data = &data[size + 2..];
    }
    Ok(out)
}

fn build_dns_query(host: &str, qtype: u16) -> Result<Vec<u8>, String> {
    if host.is_empty() || host.len() > 253 {
        return Err(format!("invalid hostname length for DNS query: '{host}'"));
    }
    let mut msg = Vec::with_capacity(host.len() + 20);
    // Header: ID=0x1234, RD=1, QDCOUNT=1
    msg.extend_from_slice(&[
        0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
    ]);
    for label in host.split('.') {
        if label.is_empty() || label.len() > 63 {
            return Err(format!("invalid DNS label in '{host}'"));
        }
        msg.push(label.len() as u8);
        msg.extend_from_slice(label.as_bytes());
    }
    msg.push(0x00); // root label
    msg.extend_from_slice(&qtype.to_be_bytes());
    msg.extend_from_slice(&[0x00, 0x01]); // QCLASS = IN
    Ok(msg)
}

fn skip_dns_name(msg: &[u8], mut offset: usize) -> Result<usize, String> {
    let mut jumps = 0;
    loop {
        if offset >= msg.len() {
            return Err("DNS name truncated".to_string());
        }
        let len = msg[offset];
        if len == 0 {
            return Ok(offset + 1);
        }
        if (len & 0xC0) == 0xC0 {
            if offset + 1 >= msg.len() {
                return Err("DNS pointer truncated".to_string());
            }
            return Ok(offset + 2);
        }
        jumps += 1;
        if jumps > 64 {
            return Err("DNS name too deep".to_string());
        }
        offset += 1 + (len as usize);
    }
}

fn parse_dns_response(msg: &[u8], expected_qtype: u16) -> Result<(Vec<IpAddr>, u64), String> {
    if msg.len() < 12 {
        return Err("DNS response shorter than header".to_string());
    }
    let rcode = msg[3] & 0x0F;
    if rcode != 0 {
        return Err(format!("DNS RCODE {rcode}"));
    }
    let qdcount = u16::from_be_bytes([msg[4], msg[5]]) as usize;
    let ancount = u16::from_be_bytes([msg[6], msg[7]]) as usize;

    let mut offset = 12;
    for _ in 0..qdcount {
        offset = skip_dns_name(msg, offset)?;
        if offset + 4 > msg.len() {
            return Err("DNS question truncated".to_string());
        }
        offset += 4;
    }

    let mut ips = Vec::new();
    let mut min_ttl: Option<u64> = None;

    for _ in 0..ancount {
        offset = skip_dns_name(msg, offset)?;
        if offset + 10 > msg.len() {
            return Err("DNS answer header truncated".to_string());
        }
        let rtype = u16::from_be_bytes([msg[offset], msg[offset + 1]]);
        let rclass = u16::from_be_bytes([msg[offset + 2], msg[offset + 3]]);
        let ttl = u32::from_be_bytes([
            msg[offset + 4],
            msg[offset + 5],
            msg[offset + 6],
            msg[offset + 7],
        ]) as u64;
        let rdlen = u16::from_be_bytes([msg[offset + 8], msg[offset + 9]]) as usize;
        offset += 10;

        if offset + rdlen > msg.len() {
            return Err("DNS rdata truncated".to_string());
        }
        if rclass == 1 && rtype == expected_qtype {
            if rtype == 1 && rdlen == 4 {
                let ip = IpAddr::V4(Ipv4Addr::new(
                    msg[offset],
                    msg[offset + 1],
                    msg[offset + 2],
                    msg[offset + 3],
                ));
                ips.push(ip);
                min_ttl = Some(match min_ttl {
                    Some(prev) => prev.min(ttl),
                    None => ttl,
                });
            } else if rtype == 28 && rdlen == 16 {
                let mut octets = [0u8; 16];
                octets.copy_from_slice(&msg[offset..offset + 16]);
                ips.push(IpAddr::V6(Ipv6Addr::from(octets)));
                min_ttl = Some(match min_ttl {
                    Some(prev) => prev.min(ttl),
                    None => ttl,
                });
            }
        }
        offset += rdlen;
    }

    Ok((ips, min_ttl.unwrap_or(120)))
}
