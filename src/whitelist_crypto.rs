//! Native client authentication (HMAC-SHA256) and transport unsealing (Encrypt-then-MAC
//! SHA-256 CTR + HMAC-SHA256) for the whitelist subscription API.
//!
//! The 32-byte seal key is injected strictly at CI build time via the
//! `TGWS_CLIENT_SEAL_KEY` environment variable (never stored in the public repository)
//! and XOR-masked at compile time so raw hex key strings do not appear in `.rodata`.

use std::time::{SystemTime, UNIX_EPOCH};

use base64::Engine as _;
use base64::engine::general_purpose::STANDARD as B64_STD;
use hmac::{Hmac, Mac};
use sha2::{Digest, Sha256};

type HmacSha256 = Hmac<Sha256>;

const SEAL_MASK: [u8; 32] = [
    0x7a, 0xc3, 0x19, 0xe4, 0x52, 0x8b, 0x0f, 0xd6,
    0x41, 0x9e, 0x2c, 0xb7, 0x63, 0xfa, 0x85, 0x10,
    0x9d, 0x34, 0xee, 0x67, 0x28, 0xb1, 0x5c, 0x03,
    0xc9, 0x76, 0x4b, 0xa2, 0x15, 0xdf, 0x80, 0x3e,
];

const fn hex_nibble(b: u8) -> u8 {
    match b {
        b'0'..=b'9' => b - b'0',
        b'a'..=b'f' => b - b'a' + 10,
        b'A'..=b'F' => b - b'A' + 10,
        _ => 0xff,
    }
}

const fn parse_and_mask(opt: Option<&'static str>) -> Option<[u8; 32]> {
    let Some(s) = opt else {
        return None;
    };
    let bytes = s.as_bytes();
    if bytes.len() != 64 {
        return None;
    }
    let mut out = [0u8; 32];
    let mut i = 0usize;
    while i < 32 {
        let hi = hex_nibble(bytes[i * 2]);
        let lo = hex_nibble(bytes[i * 2 + 1]);
        if hi == 0xff || lo == 0xff {
            return None;
        }
        out[i] = ((hi << 4) | lo) ^ SEAL_MASK[i];
        i += 1;
    }
    Some(out)
}

const MASKED_SEAL_KEY: Option<[u8; 32]> = parse_and_mask(option_env!("TGWS_CLIENT_SEAL_KEY"));

fn runtime_seal_key() -> Option<[u8; 32]> {
    let masked = MASKED_SEAL_KEY?;
    let mut key = [0u8; 32];
    for ((dst, &m), &mask) in key.iter_mut().zip(masked.iter()).zip(SEAL_MASK.iter()) {
        *dst = m ^ mask;
    }
    Some(key)
}

fn hmac_sha256(key: &[u8], parts: &[&[u8]]) -> [u8; 32] {
    let mut mac = HmacSha256::new_from_slice(key).expect("HMAC accepts any key length");
    for p in parts {
        mac.update(p);
    }
    let out = mac.finalize().into_bytes();
    let mut arr = [0u8; 32];
    arr.copy_from_slice(&out);
    arr
}

/// Produce `"<ts>|<nonce>|<sig_hex>"` for signing `/api/sub/activate` or `/api/sub/status`.
pub fn sign_sub_request(
    action: &str,
    subject: &str,
    device_hash: &str,
    widevine_hash: &str,
) -> Result<String, String> {
    let key = runtime_seal_key().ok_or_else(|| "client seal key not configured".to_string())?;
    let ts = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_err(|_| "system clock error".to_string())?
        .as_secs();
    let nonce_bytes: [u8; 16] = rand::random();
    let nonce = hex::encode(nonce_bytes);
    let sig = sign_with_key(
        &key,
        action,
        &ts.to_string(),
        &nonce,
        subject,
        device_hash,
        widevine_hash,
    );
    Ok(format!("{ts}|{nonce}|{sig}"))
}

pub fn sign_with_key(
    key: &[u8; 32],
    action: &str,
    ts: &str,
    nonce: &str,
    subject: &str,
    device_hash: &str,
    widevine_hash: &str,
) -> String {
    let canonical = format!(
        "{}|{}|{}|{}|{}|{}",
        action,
        ts,
        nonce,
        subject,
        device_hash.to_ascii_lowercase(),
        widevine_hash.to_ascii_lowercase()
    );
    hex::encode(hmac_sha256(key, &[canonical.as_bytes()]))
}

/// Verify and decrypt a server-sealed transport blob (`version=0x01 || iv[16] || ct || tag[32]`).
pub fn unseal_transport(device_hash: &str, sealed_b64: &str) -> Result<String, String> {
    let key = runtime_seal_key().ok_or_else(|| "client seal key not configured".to_string())?;
    unseal_with_key(&key, device_hash, sealed_b64)
}

pub fn unseal_with_key(
    key: &[u8; 32],
    device_hash: &str,
    sealed_b64: &str,
) -> Result<String, String> {
    let raw = B64_STD
        .decode(sealed_b64.trim())
        .map_err(|_| "invalid sealed base64".to_string())?;
    if raw.len() <= 1 + 16 + 32 || raw[0] != 0x01 {
        return Err("invalid sealed payload framing".to_string());
    }
    let iv = &raw[1..17];
    let ct_end = raw.len() - 32;
    let ciphertext = &raw[17..ct_end];
    let tag = &raw[ct_end..];

    let dev_lower = device_hash.trim().to_ascii_lowercase();
    let enc_key = hmac_sha256(key, &[b"tgws-enc-v1|", dev_lower.as_bytes(), b"|", iv]);
    let mac_key = hmac_sha256(key, &[b"tgws-mac-v1|", dev_lower.as_bytes(), b"|", iv]);

    // Encrypt-then-MAC: verify authentication tag in constant time BEFORE decrypting.
    let mut verifier = HmacSha256::new_from_slice(&mac_key).expect("HMAC accepts any key length");
    verifier.update(b"tgws-v1|");
    verifier.update(iv);
    verifier.update(ciphertext);
    verifier
        .verify_slice(tag)
        .map_err(|_| "sealed transport authentication failed".to_string())?;

    let mut plaintext = Vec::with_capacity(ciphertext.len());
    let mut counter: u32 = 0;
    for chunk in ciphertext.chunks(32) {
        let mut hasher = Sha256::new();
        hasher.update(enc_key);
        hasher.update(counter.to_be_bytes());
        let block = hasher.finalize();
        for (c, k) in chunk.iter().zip(block.iter()) {
            plaintext.push(c ^ k);
        }
        counter = counter.wrapping_add(1);
    }

    String::from_utf8(plaintext).map_err(|_| "sealed transport invalid utf8".to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn seal_for_test(key: &[u8; 32], device_hash: &str, plaintext: &str) -> String {
        let iv = [0x42u8; 16];
        let dev_lower = device_hash.to_ascii_lowercase();
        let enc_key = hmac_sha256(key, &[b"tgws-enc-v1|", dev_lower.as_bytes(), b"|", &iv]);
        let mac_key = hmac_sha256(key, &[b"tgws-mac-v1|", dev_lower.as_bytes(), b"|", &iv]);
        let pt = plaintext.as_bytes();
        let mut ct = Vec::with_capacity(pt.len());
        let mut counter: u32 = 0;
        for chunk in pt.chunks(32) {
            let mut h = Sha256::new();
            h.update(enc_key);
            h.update(counter.to_be_bytes());
            let blk = h.finalize();
            for (p, k) in chunk.iter().zip(blk.iter()) {
                ct.push(p ^ k);
            }
            counter += 1;
        }
        let tag = hmac_sha256(&mac_key, &[b"tgws-v1|", &iv, &ct]);
        let mut out = Vec::with_capacity(1 + 16 + ct.len() + 32);
        out.push(0x01);
        out.extend_from_slice(&iv);
        out.extend_from_slice(&ct);
        out.extend_from_slice(&tag);
        B64_STD.encode(out)
    }

    #[test]
    fn seal_unseal_roundtrip_and_tamper_detection() {
        let key = [0x5au8; 32];
        let dev = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        let payload = r#"{"host":"cdn.test","port":443,"path":"/p","uuid":"11223344-5566-4777-8888-99aabbccddee"}"#;
        let sealed = seal_for_test(&key, dev, payload);
        assert_eq!(unseal_with_key(&key, dev, &sealed).unwrap(), payload);

        // Wrong device hash must fail MAC verification
        let other_dev = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
        assert!(unseal_with_key(&key, other_dev, &sealed).is_err());

        // Single bit flip in ciphertext must fail MAC verification
        let mut raw = B64_STD.decode(&sealed).unwrap();
        raw[20] ^= 0x01;
        let tampered = B64_STD.encode(raw);
        assert!(unseal_with_key(&key, dev, &tampered).is_err());
    }
}
