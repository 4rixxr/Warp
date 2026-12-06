//! AES-256-GCM untuk saluran Warp. Dipisah dari aplikasi agar bisa diuji tanpa Tauri.
use aes_gcm::aead::{Aead as _, Payload};
use aes_gcm::{Aes256Gcm, KeyInit, Nonce};
use warp_core::secure::Aead;

pub struct Aes(Aes256Gcm);
impl Aes { pub fn new(key: &[u8; 32]) -> Self { Aes(Aes256Gcm::new(key.into())) } }
impl Aead for Aes {
    fn seal(&self, nonce: &[u8; 12], aad: &[u8], plain: &[u8]) -> Option<Vec<u8>> {
        self.0.encrypt(Nonce::from_slice(nonce), Payload { msg: plain, aad }).ok()
    }
    fn open(&self, nonce: &[u8; 12], aad: &[u8], sealed: &[u8]) -> Option<Vec<u8>> {
        self.0.decrypt(Nonce::from_slice(nonce), Payload { msg: sealed, aad }).ok()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use warp_core::secure::derive_keys;
    /// Vektor yang sama dipakai tes Kotlin dan Swift.
    #[test]
    fn matches_reference() {
        let (key, _) = derive_keys(&[1, 2, 3, 4, 5, 6, 7, 8, 9, 10], &[0x11; 32], &[0x22; 32]);
        let sealed = Aes::new(&key).seal(&[0; 12], &[0, 0, 0, 22], b"client").unwrap();
        let hex: String = sealed.iter().map(|b| format!("{b:02x}")).collect();
        assert_eq!(hex, "493298d12d6ecf922e6c4ef5691e1ee41ed131f5fa56");
    }
}
