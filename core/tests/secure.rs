// AES-GCM untuk tes memakai OpenSSL sistem (Linux). Aplikasi memakai crate `aes-gcm`.
#![cfg(target_os = "linux")]
use std::net::{TcpListener, TcpStream};
use std::os::raw::{c_int, c_void};
use std::thread;
use warp_core::secure::*;
use warp_core::*;

#[link(name = "crypto")]
extern "C" {
    fn EVP_CIPHER_CTX_new() -> *mut c_void; fn EVP_CIPHER_CTX_free(c: *mut c_void); fn EVP_aes_256_gcm() -> *const c_void;
    fn EVP_CipherInit_ex(c: *mut c_void, t: *const c_void, e: *mut c_void, k: *const u8, i: *const u8, enc: c_int) -> c_int;
    fn EVP_CipherUpdate(c: *mut c_void, o: *mut u8, ol: *mut c_int, i: *const u8, il: c_int) -> c_int;
    fn EVP_CipherFinal_ex(c: *mut c_void, o: *mut u8, ol: *mut c_int) -> c_int;
    fn EVP_CIPHER_CTX_ctrl(c: *mut c_void, t: c_int, a: c_int, p: *mut u8) -> c_int;
}
struct Ssl([u8; 32]);
impl Ssl {
    fn run(&self, enc: bool, n: &[u8; 12], aad: &[u8], data: &[u8], tag: &mut [u8; 16]) -> Option<Vec<u8>> {
        unsafe {
            let c = EVP_CIPHER_CTX_new(); let mut l = 0; let mut out = vec![0u8; data.len() + 16];
            let mut ok = EVP_CipherInit_ex(c, EVP_aes_256_gcm(), std::ptr::null_mut(), self.0.as_ptr(), n.as_ptr(), enc as c_int);
            ok &= EVP_CipherUpdate(c, std::ptr::null_mut(), &mut l, aad.as_ptr(), aad.len() as c_int);
            let mut total = 0;
            if !data.is_empty() { ok &= EVP_CipherUpdate(c, out.as_mut_ptr(), &mut l, data.as_ptr(), data.len() as c_int); total = l; }
            if !enc { ok &= EVP_CIPHER_CTX_ctrl(c, 0x11, 16, tag.as_mut_ptr()); }
            ok &= EVP_CipherFinal_ex(c, out.as_mut_ptr().add(total as usize), &mut l);
            if enc { ok &= EVP_CIPHER_CTX_ctrl(c, 0x10, 16, tag.as_mut_ptr()); }
            EVP_CIPHER_CTX_free(c); out.truncate((total + l) as usize); (ok == 1).then_some(out)
        }
    }
}
impl Aead for Ssl {
    fn seal(&self, n: &[u8; 12], a: &[u8], p: &[u8]) -> Option<Vec<u8>> { let mut t = [0; 16]; let mut o = self.run(true, n, a, p, &mut t)?; o.extend(t); Some(o) }
    fn open(&self, n: &[u8; 12], a: &[u8], s: &[u8]) -> Option<Vec<u8>> { let (d, t) = s.split_at(s.len().checked_sub(16)?); let mut t: [u8; 16] = t.try_into().ok()?; self.run(false, n, a, d, &mut t) }
}
fn hex(b: &[u8]) -> String { b.iter().map(|b| format!("{b:02x}")).collect() }
const SECRET: [u8; 10] = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10];

#[test] fn hmac_rfc4231() {
    assert_eq!(hex(&hmac(b"Jefe", &[b"what do ya want ", b"for nothing?"])), "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843");
}
#[test] fn code_roundtrip() {
    for s in [SECRET, [255; 10], [0; 10]] { let c = format_code(&s); assert_eq!(c.len(), 19); assert_eq!(parse_code(&c.to_lowercase()), Some(s)); }
    assert_eq!(parse_code("ABC"), None); assert_eq!(parse_code("0000-0000-0000-0000"), None);
}
#[test] fn vectors() {
    let (a, b) = derive_keys(&SECRET, &[0x11; 32], &[0x22; 32]);
    println!("VEC code={} c2s={} s2c={} sealed={}", format_code(&SECRET), hex(&a), hex(&b), hex(&Ssl(a).seal(&[0; 12], &[0, 0, 0, 22], b"client").unwrap()));
}
fn run(secret_sender: [u8; 10]) -> (Result<()>, Result<()>, std::path::PathBuf) {
    let d = std::env::temp_dir().join(format!("warp-sec-{}-{}", std::process::id(), secret_sender[0]));
    let _ = std::fs::remove_dir_all(&d); std::fs::create_dir_all(d.join("out")).unwrap();
    std::fs::write(d.join("f"), vec![5u8; 3_000_000]).unwrap();
    let l = TcpListener::bind("127.0.0.1:0").unwrap(); let addr = l.local_addr().unwrap(); let out = d.join("out");
    let t = thread::spawn(move || -> Result<()> { let (s, _) = l.accept().unwrap(); let mut s = accept(s, &SECRET, [9; 32], |k| Ssl(*k))?; receive(&mut s, &out, "paired", &Control::default(), |_| true, |_, _| {}).map(|_| ()) });
    let a = (|| { let mut s = connect(TcpStream::connect(addr)?, &secret_sender, [8; 32], |k| Ssl(*k))?; send(&mut s, &collect(&[d.join("f")])?, &Control::default(), |_, _| {}) })();
    (a, t.join().unwrap(), d)
}
#[test] fn encrypted_transfer() { let (a, b, d) = run(SECRET); a.unwrap(); b.unwrap(); assert_eq!(std::fs::read(d.join("out/f")).unwrap().len(), 3_000_000); }
#[test] fn wrong_code_writes_nothing() { let (a, b, d) = run([77; 10]); assert!(a.is_err() && b.is_err()); assert_eq!(std::fs::read_dir(d.join("out")).unwrap().count(), 0); }
