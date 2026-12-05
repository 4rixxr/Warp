use std::fs;
use std::io::{self, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::thread;
use warp_core::*;

fn tmp(n: &str) -> PathBuf {
    let p = std::env::temp_dir().join(format!("warp-test-{}-{n}", std::process::id()));
    let _ = fs::remove_dir_all(&p); fs::create_dir_all(p.join("src")).unwrap(); fs::create_dir_all(p.join("dst")).unwrap(); p
}
fn data(n: usize) -> Vec<u8> { (0..n).map(|i| (i * 31 % 251) as u8).collect() }

/// Merusak koneksi pengirim: putus setelah `cut` byte, atau balik satu bit di posisi `flip`.
struct Faulty { s: TcpStream, sent: usize, cut: usize, flip: usize }
impl Read for Faulty { fn read(&mut self, b: &mut [u8]) -> io::Result<usize> { self.s.read(b) } }
impl Write for Faulty {
    fn write(&mut self, b: &[u8]) -> io::Result<usize> {
        if self.sent >= self.cut { return Err(io::ErrorKind::ConnectionReset.into()); }
        let mut v = b.to_vec();
        if self.flip >= self.sent && self.flip < self.sent + v.len() { v[self.flip - self.sent] ^= 1; }
        self.s.write_all(&v)?; self.sent += v.len(); Ok(v.len())
    }
    fn flush(&mut self) -> io::Result<()> { Ok(()) }
}

fn run(src: &[PathBuf], dst: &Path, accept: bool, cut: usize, flip: usize, ctl: Control) -> (Result<()>, Result<Vec<PathBuf>>) {
    let l = TcpListener::bind("127.0.0.1:0").unwrap(); let addr = l.local_addr().unwrap();
    let d = dst.to_path_buf();
    let r = thread::spawn(move || { let (mut s, _) = l.accept().unwrap(); receive(&mut s, &d, "peer", &Control::default(), |_| accept, |_, _| {}) });
    let files = collect(src).unwrap();
    let mut f = Faulty { s: TcpStream::connect(addr).unwrap(), sent: 0, cut, flip };
    let a = send(&mut f, &files, &ctl, |_, _| {});
    drop(f);
    (a, r.join().unwrap())
}
const NONE: usize = usize::MAX;

#[test] fn sha256_vectors() {
    let h = |d: &[u8]| { let mut s = sha256::Sha256::default(); for c in d.chunks(7) { s.update(c) } s.finish().iter().map(|b| format!("{b:02x}")).collect::<String>() };
    assert_eq!(h(b""), "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
    assert_eq!(h(b"abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    assert_eq!(h(&vec![b'a'; 1_000_000]), "cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0");
}
#[test] fn folder_roundtrip_without_overwrite() {
    let t = tmp("round"); let f = t.join("src/album"); fs::create_dir_all(f.join("sub")).unwrap();
    fs::write(f.join("a.bin"), data(1_000_003)).unwrap(); fs::write(f.join("sub/kosong.txt"), b"").unwrap();
    for _ in 0..2 { let (a, b) = run(&[f.clone()], &t.join("dst"), true, NONE, NONE, Control::default()); a.unwrap(); b.unwrap(); }
    assert_eq!(fs::read(t.join("dst/album/a.bin")).unwrap(), data(1_000_003));
    assert_eq!(fs::read(t.join("dst/album/a (1).bin")).unwrap(), data(1_000_003));
    assert!(t.join("dst/album/sub/kosong.txt").exists());
}
#[test] fn reject_writes_nothing() {
    let t = tmp("reject"); fs::write(t.join("src/x"), b"x").unwrap();
    let (a, b) = run(&[t.join("src/x")], &t.join("dst"), false, NONE, NONE, Control::default());
    assert!(matches!(a, Err(Error::Rejected))); assert!(matches!(b, Err(Error::Rejected)));
    assert_eq!(fs::read_dir(t.join("dst")).unwrap().count(), 0);
}
#[test] fn resume_after_disconnect() {
    let t = tmp("resume"); fs::write(t.join("src/big"), data(4_000_000)).unwrap(); let s = [t.join("src/big")];
    let (a, b) = run(&s, &t.join("dst"), true, 2_000_000, NONE, Control::default());
    assert!(a.is_err() && b.is_err()); assert!(!t.join("dst/big").exists());
    let part = fs::read_dir(t.join("dst/.warp-partial")).unwrap().next().unwrap().unwrap();
    assert!(part.metadata().unwrap().len() > 1_000_000);
    let (a, b) = run(&s, &t.join("dst"), true, 2_700_000, NONE, Control::default()); // sisa saja yang dikirim
    a.unwrap(); b.unwrap(); assert_eq!(fs::read(t.join("dst/big")).unwrap(), data(4_000_000));
}
#[test] fn corruption_is_detected() {
    let t = tmp("corrupt"); fs::write(t.join("src/c"), data(600_000)).unwrap();
    let (a, b) = run(&[t.join("src/c")], &t.join("dst"), true, NONE, 300_000, Control::default());
    assert!(matches!(a, Err(Error::Integrity(_)))); assert!(matches!(b, Err(Error::Integrity(_))));
    assert!(!t.join("dst/c").exists());
}
#[test] fn cancel() {
    let t = tmp("cancel"); fs::write(t.join("src/c"), data(600_000)).unwrap();
    let c = Control::default(); c.cancel();
    let (a, b) = run(&[t.join("src/c")], &t.join("dst"), true, NONE, NONE, c);
    assert!(matches!(a, Err(Error::Cancelled))); assert!(matches!(b, Err(Error::Cancelled))); assert!(!t.join("dst/c").exists());
}
#[test] fn unsafe_paths() {
    for p in ["../x", "a/../../x", "/etc/passwd", "C:/x", "a\\b", "CON", "nul.txt", "COM1", "a.", "x:stream", "", "a//b", ".warp-partial/x"] {
        assert!(safe_relative(p).is_err(), "{p}");
    }
    for p in ["foto.jpg", "album/sub/lagu (1).mp3", "común.txt", "console.log"] { assert!(safe_relative(p).is_ok(), "{p}"); }
}
