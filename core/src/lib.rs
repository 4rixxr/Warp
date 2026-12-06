//! Mesin transfer Warp, protokol versi 1 (lihat PROTOCOL.md).
//! Generik atas Read + Write supaya lapisan TLS bisa membungkus TCP.
//! JANGAN dibuka ke jaringan tanpa TLS dan autentikasi perangkat.
pub mod meter;
pub mod adapt;
pub mod pair;
pub mod secure;
pub mod session;
pub mod sha256;
use sha256::Sha256;
use std::collections::HashSet;
use std::fs::{self, File, OpenOptions};
use std::io::{self, Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU8, Ordering};
use std::sync::Mutex;
use std::time::{Duration, UNIX_EPOCH};

pub const VERSION: u16 = 1;
const MAGIC: &[u8; 4] = b"WARP";
const CHUNK: usize = 256 * 1024;
const MAX_FRAME: usize = 8 * 1024 * 1024;
const MAX_FILES: usize = 50_000;
const PARTIAL_DIR: &str = ".warp-partial";

const OFFER: u8 = 1; const ACCEPT: u8 = 2; const REJECT: u8 = 3; const BEGIN: u8 = 4;
const RESUME: u8 = 5; const DATA: u8 = 6; const END: u8 = 7; const OK: u8 = 8;
const BAD: u8 = 9; const CANCEL: u8 = 10; const DONE: u8 = 11; const PING: u8 = 12;
const PING_EVERY: Duration = Duration::from_secs(5);

#[derive(Debug)]
pub enum Error { Io(io::Error), Protocol(&'static str), UnsafePath(String), Rejected, Cancelled, Integrity(String) }
impl From<io::Error> for Error { fn from(e: io::Error) -> Self { Error::Io(e) } }
pub type Result<T> = std::result::Result<T, Error>;

/// Kendali jeda / batal, aman dibagi antar thread.
#[derive(Default)]
pub struct Control(AtomicU8);
impl Control {
    pub fn pause(&self) { let _ = self.0.compare_exchange(0, 1, Ordering::SeqCst, Ordering::SeqCst); }
    pub fn resume(&self) { let _ = self.0.compare_exchange(1, 0, Ordering::SeqCst, Ordering::SeqCst); }
    pub fn cancel(&self) { self.0.store(2, Ordering::SeqCst); }
    pub fn is_cancelled(&self) -> bool { self.0.load(Ordering::SeqCst) == 2 }
    /// Menahan selama dijeda; `idle` dipanggil berkala agar koneksi tetap hidup.
    fn gate(&self, mut idle: impl FnMut() -> Result<()>) -> Result<bool> {
        let mut last = std::time::Instant::now();
        loop {
            match self.0.load(Ordering::SeqCst) { 0 => return Ok(true), 2 => return Ok(false), _ => std::thread::sleep(Duration::from_millis(50)) }
            if last.elapsed() >= PING_EVERY { idle()?; last = std::time::Instant::now(); }
        }
    }
}

#[derive(Debug, Clone)]
pub struct Entry { pub path: String, pub size: u64, pub mtime: u64 }
#[derive(Debug, Clone)]
pub struct Source { pub entry: Entry, pub local: PathBuf }

fn write_frame(w: &mut impl Write, t: u8, p: &[u8]) -> Result<()> {
    let mut h = [0u8; 5]; h[0] = t; h[1..].copy_from_slice(&(p.len() as u32).to_be_bytes());
    w.write_all(&h)?; w.write_all(p)?; w.flush()?; Ok(())
}
fn read_frame(r: &mut impl Read) -> Result<(u8, Vec<u8>)> {
    let mut h = [0u8; 5]; r.read_exact(&mut h)?;
    let n = u32::from_be_bytes(h[1..].try_into().unwrap()) as usize;
    if n > MAX_FRAME { return Err(Error::Protocol("frame terlalu besar")); }
    let mut p = vec![0; n]; r.read_exact(&mut p)?; Ok((h[0], p))
}
fn num(p: &[u8]) -> Result<u64> { p.try_into().map(u64::from_be_bytes).map_err(|_| Error::Protocol("angka tidak valid")) }

/// Tolak semua jalur yang bisa keluar dari folder tujuan atau tidak sah di Windows.
pub fn safe_relative(p: &str) -> Result<PathBuf> {
    let bad = || Error::UnsafePath(p.to_string());
    if p.is_empty() || p.len() > 1024 { return Err(bad()); }
    let mut out = PathBuf::new();
    for (i, s) in p.split('/').enumerate() {
        if s.is_empty() || s == "." || s == ".." || s.len() > 240 || s.ends_with('.') || s.ends_with(' ')
            || s.chars().any(|c| c.is_control() || "\\:<>\"|?*".contains(c)) { return Err(bad()); }
        let stem = s.split('.').next().unwrap_or("").trim_end().to_ascii_uppercase();
        let numbered = (stem.starts_with("COM") || stem.starts_with("LPT"))
            && stem.chars().count() == 4 && stem.chars().nth(3).is_some_and(|c| "123456789¹²³".contains(c));
        if numbered || ["CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$"].contains(&stem.as_str()) { return Err(bad()); }
        if i == 0 && s.eq_ignore_ascii_case(PARTIAL_DIR) { return Err(bad()); }
        out.push(s);
    }
    Ok(out)
}

/// Kumpulkan file dan folder yang dipilih. Symlink dilewati.
pub fn collect(paths: &[PathBuf]) -> Result<Vec<Source>> {
    fn walk(p: &Path, rel: String, out: &mut Vec<Source>) -> Result<()> {
        let m = fs::symlink_metadata(p)?;
        if m.is_dir() {
            let mut kids: Vec<_> = fs::read_dir(p)?.collect::<io::Result<_>>()?;
            kids.sort_by_key(|e| e.file_name());
            for k in kids {
                let n = k.file_name().into_string().map_err(|_| Error::Protocol("nama file bukan UTF-8"))?;
                walk(&k.path(), format!("{rel}/{n}"), out)?;
            }
        } else if m.is_file() {
            safe_relative(&rel)?;
            if out.len() >= MAX_FILES { return Err(Error::Protocol("terlalu banyak file")); }
            let mtime = m.modified().ok().and_then(|t| t.duration_since(UNIX_EPOCH).ok()).map_or(0, |d| d.as_nanos() as u64);
            out.push(Source { entry: Entry { path: rel, size: m.len(), mtime }, local: p.to_path_buf() });
        }
        Ok(())
    }
    let mut out = Vec::new();
    for p in paths {
        let n = p.file_name().and_then(|n| n.to_str()).ok_or(Error::Protocol("nama file tidak valid"))?;
        walk(p, n.to_string(), &mut out)?;
    }
    Ok(out)
}

fn encode_offer(s: &[Source]) -> Vec<u8> {
    let mut b = VERSION.to_be_bytes().to_vec();
    b.splice(0..0, MAGIC.iter().copied());
    b.extend((s.len() as u32).to_be_bytes());
    for x in s {
        b.extend((x.entry.path.len() as u16).to_be_bytes()); b.extend(x.entry.path.as_bytes());
        b.extend(x.entry.size.to_be_bytes()); b.extend(x.entry.mtime.to_be_bytes());
    }
    b
}
fn decode_offer(mut b: &[u8]) -> Result<Vec<Entry>> {
    fn take<'a>(b: &mut &'a [u8], n: usize) -> Result<&'a [u8]> {
        if b.len() < n { return Err(Error::Protocol("offer terpotong")); }
        let (a, r) = b.split_at(n); *b = r; Ok(a)
    }
    if take(&mut b, 4)? != MAGIC { return Err(Error::Protocol("bukan protokol Warp")); }
    if take(&mut b, 2)? != VERSION.to_be_bytes() { return Err(Error::Protocol("versi protokol berbeda")); }
    let n = u32::from_be_bytes(take(&mut b, 4)?.try_into().unwrap()) as usize;
    if n > MAX_FILES { return Err(Error::Protocol("terlalu banyak file")); }
    let (mut v, mut total) = (Vec::new(), 0u64);
    for _ in 0..n {
        let l = u16::from_be_bytes(take(&mut b, 2)?.try_into().unwrap()) as usize;
        let path = std::str::from_utf8(take(&mut b, l)?).map_err(|_| Error::Protocol("jalur bukan UTF-8"))?.to_string();
        safe_relative(&path)?;
        let size = num(take(&mut b, 8)?)?; let mtime = num(take(&mut b, 8)?)?;
        total = total.checked_add(size).ok_or(Error::Protocol("ukuran tidak valid"))?;
        v.push(Entry { path, size, mtime });
    }
    if !b.is_empty() { return Err(Error::Protocol("offer berlebih")); }
    Ok(v)
}

/// `progress(byte_selesai, byte_total)`
pub fn send<S: Read + Write>(s: &mut S, files: &[Source], ctl: &Control, progress: impl FnMut(u64, u64)) -> Result<()> {
    send_adaptive(s, files, ctl, progress).map(|_| ())
}

/// Seperti `send`, mengembalikan ukuran potongan terakhir yang dipakai mesin adaptif.
pub fn send_adaptive<S: Read + Write>(s: &mut S, files: &[Source], ctl: &Control, mut progress: impl FnMut(u64, u64)) -> Result<usize> {
    let offer = encode_offer(files);
    if offer.len() > MAX_FRAME || files.len() > MAX_FILES { return Err(Error::Protocol("daftar file terlalu besar")); }
    write_frame(s, OFFER, &offer)?;
    match read_frame(s)?.0 { ACCEPT => {} REJECT => return Err(Error::Rejected), _ => return Err(Error::Protocol("balasan tak terduga")) }
    let total: u64 = files.iter().map(|f| f.entry.size).sum();
    let (mut done, mut buf, mut chunker) = (0u64, vec![0u8; adapt::MAX_CHUNK], adapt::Chunker::default());
    for (i, f) in files.iter().enumerate() {
        write_frame(s, BEGIN, &(i as u64).to_be_bytes())?;
        let (t, p) = read_frame(s)?;
        if t == CANCEL { return Err(Error::Cancelled); }
        if t != RESUME { return Err(Error::Protocol("balasan tak terduga")); }
        let offset = num(&p)?;
        if offset > f.entry.size { return Err(Error::Protocol("offset tidak valid")); }
        let mut file = File::open(&f.local)?;
        let (mut hash, mut pos) = (Sha256::default(), 0u64);
        while pos < f.entry.size {
            if !ctl.gate(|| write_frame(s, PING, &[]))? { let _ = write_frame(s, CANCEL, &[]); return Err(Error::Cancelled); }
            let limit = if pos < offset { offset } else { f.entry.size };
            let want = (limit - pos).min(chunker.size() as u64) as usize;
            file.read_exact(&mut buf[..want])?;
            hash.update(&buf[..want]);
            if pos >= offset {
                let started = std::time::Instant::now();
                write_frame(s, DATA, &buf[..want])?;
                chunker.observe(want, started.elapsed());
            }
            pos += want as u64; done += want as u64; progress(done, total);
        }
        write_frame(s, END, &hash.finish())?;
        match read_frame(s)?.0 { OK => {} BAD => return Err(Error::Integrity(f.entry.path.clone())), CANCEL => return Err(Error::Cancelled), _ => return Err(Error::Protocol("balasan tak terduga")) }
    }
    write_frame(s, DONE, &[])?;
    Ok(chunker.size())
}

static ACTIVE: Mutex<Option<HashSet<PathBuf>>> = Mutex::new(None);
struct Lock(PathBuf);
impl Lock {
    fn new(p: &Path) -> Result<Lock> {
        let mut g = ACTIVE.lock().unwrap_or_else(|e| e.into_inner());
        if !g.get_or_insert_with(HashSet::new).insert(p.to_path_buf()) { return Err(Error::Protocol("file ini sedang diterima")); }
        Ok(Lock(p.to_path_buf()))
    }
}
impl Drop for Lock { fn drop(&mut self) { if let Some(s) = ACTIVE.lock().unwrap_or_else(|e| e.into_inner()).as_mut() { s.remove(&self.0); } } }

/// Buat folder satu per satu, tolak symlink agar tidak keluar dari `root`.
fn make_dirs(root: &Path, rel: &Path) -> Result<PathBuf> {
    let mut cur = root.to_path_buf();
    for c in rel.components() {
        cur.push(c);
        match fs::symlink_metadata(&cur) {
            Ok(m) if m.is_dir() => {}
            Ok(_) => return Err(Error::UnsafePath(cur.display().to_string())),
            Err(e) if e.kind() == io::ErrorKind::NotFound => fs::create_dir(&cur)?,
            Err(e) => return Err(e.into()),
        }
    }
    Ok(cur)
}

/// Pindahkan file selesai tanpa menimpa: nama dipesan dulu dengan create_new.
fn publish(part: &Path, dir: &Path, name: &str) -> Result<PathBuf> {
    let (stem, ext) = match name.rfind('.') { Some(i) if i > 0 => name.split_at(i), _ => (name, "") };
    for i in 0..10_000 {
        let target = dir.join(if i == 0 { name.to_string() } else { format!("{stem} ({i}){ext}") });
        // Di Windows, folder bernama sama menghasilkan "akses ditolak", bukan AlreadyExists.
        if fs::symlink_metadata(&target).is_ok() { continue; }
        match OpenOptions::new().write(true).create_new(true).open(&target) {
            Ok(_) => {
                if let Err(e) = fs::rename(part, &target) { let _ = fs::remove_file(&target); return Err(e.into()); }
                return Ok(target);
            }
            Err(e) if e.kind() == io::ErrorKind::AlreadyExists => {}
            Err(e) => return Err(e.into()),
        }
    }
    Err(Error::Protocol("tidak bisa mencari nama bebas"))
}

/// Hapus file sementara yang lebih tua dari `older`. Yang sedang diterima dilewati.
pub fn cleanup_partials(dest: &Path, older: Duration) -> Result<usize> {
    let dir = dest.join(PARTIAL_DIR);
    match fs::symlink_metadata(&dir) {
        Ok(m) if m.is_dir() => {}
        Ok(_) => return Err(Error::UnsafePath(dir.display().to_string())),
        Err(e) if e.kind() == io::ErrorKind::NotFound => return Ok(0),
        Err(e) => return Err(e.into()),
    }
    let mut removed = 0;
    for entry in fs::read_dir(dir)? {
        let entry = entry?;
        let path = entry.path();
        let m = entry.metadata()?;
        if !m.is_file() || path.extension().is_none_or(|e| e != "part") { continue; }
        if m.modified()?.elapsed().unwrap_or_default() < older { continue; }
        let Ok(_lock) = Lock::new(&path) else { continue };
        fs::remove_file(&path)?; removed += 1;
    }
    Ok(removed)
}

/// `approve` WAJIB mengembalikan true sebelum apa pun ditulis ke disk.
/// `peer` harus identitas pengirim yang sudah diautentikasi.
pub fn receive<S: Read + Write>(s: &mut S, dest: &Path, peer: &str, ctl: &Control,
    approve: impl FnOnce(&[Entry]) -> bool, mut progress: impl FnMut(u64, u64)) -> Result<Vec<PathBuf>> {
    let (t, p) = read_frame(s)?;
    if t != OFFER { return Err(Error::Protocol("offer diharapkan")); }
    let entries = decode_offer(&p)?;
    if !approve(&entries) { write_frame(s, REJECT, &[])?; return Err(Error::Rejected); }
    let partial = make_dirs(dest, Path::new(PARTIAL_DIR))?;
    write_frame(s, ACCEPT, &[])?;
    let total: u64 = entries.iter().map(|e| e.size).sum();
    let (mut done, mut saved) = (0u64, Vec::new());
    for (i, e) in entries.iter().enumerate() {
        let (t, p) = read_frame(s)?;
        if t == CANCEL { return Err(Error::Cancelled); }
        if t != BEGIN || num(&p)? != i as u64 { return Err(Error::Protocol("urutan file salah")); }
        let rel = safe_relative(&e.path)?;
        let mut key = Sha256::default();
        for part in [peer.as_bytes(), e.path.as_bytes(), &e.size.to_be_bytes(), &e.mtime.to_be_bytes()] {
            key.update(&(part.len() as u64).to_be_bytes()); key.update(part);
        }
        let hex: String = key.finish()[..16].iter().map(|b| format!("{b:02x}")).collect();
        let part = partial.join(format!("{hex}.part"));
        let _lock = Lock::new(&part)?;
        if let Ok(m) = fs::symlink_metadata(&part) { if !m.is_file() { return Err(Error::UnsafePath(part.display().to_string())); } }
        let mut file = OpenOptions::new().read(true).write(true).create(true).truncate(false).open(&part)?;
        let mut have = file.metadata()?.len();
        if have > e.size { file.set_len(0)?; have = 0; }
        let (mut hash, mut buf, mut left) = (Sha256::default(), vec![0u8; CHUNK], have);
        while left > 0 {
            let n = left.min(CHUNK as u64) as usize; file.read_exact(&mut buf[..n])?;
            hash.update(&buf[..n]); left -= n as u64;
        }
        file.seek(SeekFrom::Start(have))?;
        write_frame(s, RESUME, &have.to_be_bytes())?;
        done += have; progress(done, total);
        loop {
            if !ctl.gate(|| Ok(()))? { let _ = write_frame(s, CANCEL, &[]); return Err(Error::Cancelled); }
            let (t, p) = read_frame(s)?;
            match t {
                DATA => {
                    if p.len() as u64 > e.size - have { return Err(Error::Protocol("data melebihi ukuran")); }
                    file.write_all(&p)?; hash.update(&p);
                    have += p.len() as u64; done += p.len() as u64; progress(done, total);
                }
                END => {
                    if have != e.size || p[..] != hash.finish()[..] {
                        drop(file); fs::remove_file(&part)?; write_frame(s, BAD, &[])?;
                        return Err(Error::Integrity(e.path.clone()));
                    }
                    break;
                }
                CANCEL => return Err(Error::Cancelled),
                PING if p.is_empty() => {}
                _ => return Err(Error::Protocol("frame tak terduga")),
            }
        }
        file.sync_all()?; drop(file);
        let dir = make_dirs(dest, rel.parent().unwrap_or(Path::new("")))?;
        saved.push(publish(&part, &dir, rel.file_name().and_then(|n| n.to_str()).ok_or(Error::Protocol("nama kosong"))?)?);
        write_frame(s, OK, &[])?;
    }
    if read_frame(s)?.0 != DONE { return Err(Error::Protocol("penutup diharapkan")); }
    Ok(saved)
}
