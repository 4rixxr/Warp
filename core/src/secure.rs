//! Saluran terenkripsi "WSE1" (lihat SECURITY.md). AES-256-GCM disediakan pemanggil lewat `Aead`
//! (pustaka teruji); modul ini hanya menurunkan kunci (HKDF-SHA256) dan membingkai rekaman.
use crate::sha256::Sha256;
use crate::{Error, Result};
use std::io::{self, Read, Write};

pub const MAGIC: &[u8; 4] = b"WSE1";
const MAX_PLAIN: usize = 1024 * 1024;
const TAG: usize = 16;

pub trait Aead {
    fn seal(&self, nonce: &[u8; 12], aad: &[u8], plain: &[u8]) -> Option<Vec<u8>>;
    fn open(&self, nonce: &[u8; 12], aad: &[u8], sealed: &[u8]) -> Option<Vec<u8>>;
}

pub fn hmac(key: &[u8], parts: &[&[u8]]) -> [u8; 32] {
    let mut block = [0u8; 64];
    if key.len() > 64 { let mut h = Sha256::default(); h.update(key); block[..32].copy_from_slice(&h.finish()); }
    else { block[..key.len()].copy_from_slice(key); }
    let mut inner = Sha256::default(); inner.update(&block.map(|b| b ^ 0x36));
    for p in parts { inner.update(p); }
    let mut outer = Sha256::default(); outer.update(&block.map(|b| b ^ 0x5c)); outer.update(&inner.finish());
    outer.finish()
}

/// (kunci pengirim->penerima, kunci penerima->pengirim)
pub fn derive_keys(secret: &[u8; 10], client: &[u8; 32], server: &[u8; 32]) -> ([u8; 32], [u8; 32]) {
    let mut salt = client.to_vec(); salt.extend_from_slice(server);
    let prk = hmac(&salt, &[secret]);
    (hmac(&prk, &[b"warp c2s", &[1]]), hmac(&prk, &[b"warp s2c", &[1]]))
}

const ALPHABET: &[u8; 32] = b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
/// 10 byte acak (80 bit) menjadi XXXX-XXXX-XXXX-XXXX.
pub fn format_code(secret: &[u8; 10]) -> String {
    let n = secret.iter().fold(0u128, |a, &b| (a << 8) | b as u128);
    let mut s = String::new();
    for i in (0..16).rev() { s.push(ALPHABET[((n >> (i * 5)) & 31) as usize] as char); if i % 4 == 0 && i != 0 { s.push('-'); } }
    s
}
pub fn parse_code(text: &str) -> Option<[u8; 10]> {
    let (mut n, mut count) = (0u128, 0);
    for c in text.chars().filter(|c| !c.is_whitespace() && *c != '-') {
        let v = ALPHABET.iter().position(|&a| a as char == c.to_ascii_uppercase())?;
        count += 1; if count > 16 { return None; }
        n = (n << 5) | v as u128;
    }
    if count != 16 { return None; }
    n.to_be_bytes()[6..].try_into().ok()
}

fn nonce(counter: u64) -> [u8; 12] { let mut n = [0; 12]; n[4..].copy_from_slice(&counter.to_be_bytes()); n }
fn fail(m: &'static str) -> io::Error { io::Error::new(io::ErrorKind::InvalidData, m) }

pub struct SecureStream<S, A> { inner: S, tx: A, rx: A, sent: u64, received: u64, out: Vec<u8>, input: Vec<u8>, pos: usize }

impl<S: Read + Write, A: Aead> SecureStream<S, A> {
    fn send_record(&mut self, plain: &[u8]) -> io::Result<()> {
        let length = ((plain.len() + TAG) as u32).to_be_bytes();
        let sealed = self.tx.seal(&nonce(self.sent), &length, plain).ok_or_else(|| fail("gagal mengenkripsi"))?;
        self.sent += 1;
        self.inner.write_all(&length)?; self.inner.write_all(&sealed)?; self.inner.flush()
    }
    fn read_record(&mut self) -> io::Result<Vec<u8>> {
        let mut length = [0; 4]; self.inner.read_exact(&mut length)?;
        let n = u32::from_be_bytes(length) as usize;
        if !(TAG..=MAX_PLAIN + TAG).contains(&n) { return Err(fail("ukuran rekaman tidak valid")); }
        let mut sealed = vec![0; n]; self.inner.read_exact(&mut sealed)?;
        let plain = self.rx.open(&nonce(self.received), &length, &sealed).ok_or_else(|| fail("kode salah atau data diubah"))?;
        self.received += 1; Ok(plain)
    }
}

fn handshake<S: Read + Write, A: Aead>(mut s: S, secret: &[u8; 10], random: [u8; 32], client: bool, make: impl Fn(&[u8; 32]) -> A) -> Result<SecureStream<S, A>> {
    let (mine, other) = if client {
        s.write_all(MAGIC)?; s.write_all(&random)?; s.flush()?;
        let mut n = [0; 32]; s.read_exact(&mut n)?; (random, n)
    } else {
        let mut m = [0; 4]; s.read_exact(&mut m)?;
        if &m != MAGIC { return Err(Error::Protocol("bukan koneksi Warp")); }
        let mut n = [0; 32]; s.read_exact(&mut n)?; s.write_all(&random)?; s.flush()?; (random, n)
    };
    let (c, v) = if client { (mine, other) } else { (other, mine) };
    let (c2s, s2c) = derive_keys(secret, &c, &v);
    let (tx, rx) = if client { (make(&c2s), make(&s2c)) } else { (make(&s2c), make(&c2s)) };
    let mut st = SecureStream { inner: s, tx, rx, sent: 0, received: 0, out: Vec::new(), input: Vec::new(), pos: 0 };
    let bad = |_| Error::Protocol("kode pairing salah");
    if client {
        st.send_record(b"client")?;
        if st.read_record().map_err(bad)? != b"server" { return Err(Error::Protocol("kode pairing salah")); }
    } else {
        if st.read_record().map_err(bad)? != b"client" { return Err(Error::Protocol("kode pairing salah")); }
        st.send_record(b"server")?;
    }
    Ok(st)
}
/// Pengirim. `random` WAJIB 32 byte acak kriptografis yang baru.
pub fn connect<S: Read + Write, A: Aead>(s: S, secret: &[u8; 10], random: [u8; 32], make: impl Fn(&[u8; 32]) -> A) -> Result<SecureStream<S, A>> { handshake(s, secret, random, true, make) }
/// Penerima.
pub fn accept<S: Read + Write, A: Aead>(s: S, secret: &[u8; 10], random: [u8; 32], make: impl Fn(&[u8; 32]) -> A) -> Result<SecureStream<S, A>> { handshake(s, secret, random, false, make) }

impl<S: Read + Write, A: Aead> Read for SecureStream<S, A> {
    fn read(&mut self, b: &mut [u8]) -> io::Result<usize> {
        if b.is_empty() { return Ok(0); }
        while self.pos == self.input.len() { self.input = self.read_record()?; self.pos = 0; }
        let n = b.len().min(self.input.len() - self.pos);
        b[..n].copy_from_slice(&self.input[self.pos..self.pos + n]); self.pos += n; Ok(n)
    }
}
impl<S: Read + Write, A: Aead> Write for SecureStream<S, A> {
    fn write(&mut self, b: &[u8]) -> io::Result<usize> {
        let n = b.len().min(MAX_PLAIN - self.out.len());
        self.out.extend_from_slice(&b[..n]);
        if self.out.len() == MAX_PLAIN { self.flush()?; }
        Ok(n)
    }
    fn flush(&mut self) -> io::Result<()> {
        if self.out.is_empty() { return Ok(()); }
        let mut data = std::mem::take(&mut self.out);
        self.send_record(&data)?; data.clear(); self.out = data; Ok(())
    }
}
