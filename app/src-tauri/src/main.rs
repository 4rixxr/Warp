#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]
mod discovery;

use discovery::{Device, Discovery};
use warp_aes::Aes;
use serde::{Deserialize, Serialize};
use std::net::{Shutdown, SocketAddr, TcpListener, TcpStream, ToSocketAddrs};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::mpsc::{channel, Sender};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use tauri::{AppHandle, Emitter, Manager, State};
use warp_core::{meter::Meter, pair, secure, session, Control, Entry, Error};

const PORT: u16 = 47800;

#[derive(Default)]
struct Shared {
    receiving: Mutex<Option<Arc<AtomicBool>>>,
    answer: Mutex<Option<Sender<bool>>>,
    active: Mutex<Vec<(Arc<Control>, TcpStream)>>,
    busy: AtomicBool,
    sending: AtomicUsize,
    discovery: Discovery,
}
type App<'a> = State<'a, Arc<Shared>>;

#[derive(Serialize, Clone)] struct Info { path: String, name: String, size: u64, count: usize }
#[derive(Serialize, Clone)] struct Incoming { from: String, files: Vec<String>, count: usize, size: u64 }
#[derive(Serialize, Clone)] struct Progress { id: String, done: u64, total: u64, speed: f64, eta: Option<u64> }
#[derive(Serialize, Clone)] struct Finished { id: String, ok: bool, message: String }
#[derive(Serialize, Clone)] struct Bench { mbps: f64, seconds: f64, bytes: u64, chunk: usize }
#[derive(Serialize)] struct Receiving { code: String, port: u16, folder: String, link: String }
#[derive(Serialize, Deserialize, Clone)] struct Target { id: String, address: String, code: String }

fn random<const N: usize>() -> Result<[u8; N], String> {
    let mut b = [0; N];
    getrandom::getrandom(&mut b).map_err(|e| e.to_string())?;
    Ok(b)
}
fn explain(e: Error) -> String {
    match e {
        Error::Rejected => "Ditolak oleh penerima.".into(),
        Error::Cancelled => "Transfer dibatalkan.".into(),
        Error::Integrity(p) => format!("Verifikasi gagal: {p}. Coba kirim lagi."),
        Error::UnsafePath(p) => format!("Nama file tidak aman: {p}"),
        Error::Protocol(m) => format!("Gagal: {m}."),
        Error::Io(e) => format!("Koneksi atau file bermasalah: {e}"),
    }
}
fn reporter(app: AppHandle, id: String) -> impl FnMut(u64, u64) {
    let mut meter = Meter::default();
    let mut last: Option<Instant> = None;
    move |done, total| {
        let now = Instant::now();
        let rate = meter.update(now, done, total);
        if done == total || last.is_none_or(|t| now - t >= Duration::from_millis(200)) {
            last = Some(now);
            let _ = app.emit("progress", Progress { id: id.clone(), done, total, speed: rate.bytes_per_sec, eta: rate.remaining.map(|d| d.as_secs()) });
        }
    }
}

#[tauri::command]
fn device_name() -> String { std::env::var("COMPUTERNAME").unwrap_or_else(|_| "Komputer ini".into()) }

fn interfaces() -> Vec<(String, String)> {
    local_ip_address::list_afinet_netifas().unwrap_or_default().into_iter()
        .filter(|(_, ip)| ip.is_ipv4() && !ip.is_loopback() && !ip.to_string().starts_with("169.254."))
        .map(|(name, ip)| (name, ip.to_string())).collect()
}

#[tauri::command]
fn addresses() -> Vec<String> { interfaces().into_iter().map(|(name, ip)| format!("{ip}  ({name})")).collect() }

#[tauri::command]
fn devices(shared: App) -> Vec<Device> { shared.discovery.list() }

#[tauri::command]
fn parse_pair(link: String) -> Option<Target> { pair::parse_link(&link).map(|(address, code)| Target { id: address.clone(), address, code }) }

#[tauri::command]
async fn describe(paths: Vec<String>) -> Result<Vec<Info>, String> {
    paths.into_iter().map(|p| {
        let files = warp_core::collect(&[PathBuf::from(&p)]).map_err(explain)?;
        let name = PathBuf::from(&p).file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_else(|| p.clone());
        Ok(Info { name, size: files.iter().map(|f| f.entry.size).sum(), count: files.len(), path: p })
    }).collect()
}

#[tauri::command]
fn start_receiving(app: AppHandle, shared: App) -> Result<Receiving, String> {
    let mut slot = shared.receiving.lock().map_err(|e| e.to_string())?;
    if slot.is_some() { return Err("Sudah dalam mode terima.".into()); }
    let folder = app.path().download_dir().map_err(|e| e.to_string())?.join("Warp");
    std::fs::create_dir_all(&folder).map_err(|e| e.to_string())?;
    let _ = warp_core::cleanup_partials(&folder, Duration::from_secs(7 * 24 * 3600));
    let listener = TcpListener::bind(("0.0.0.0", PORT)).map_err(|e| format!("Port {PORT} tidak bisa dibuka: {e}"))?;
    listener.set_nonblocking(true).map_err(|e| e.to_string())?;
    let secret: [u8; 10] = random()?;
    let stop = Arc::new(AtomicBool::new(false));
    *slot = Some(stop.clone());
    let tag: [u8; 2] = random()?;
    // Kegagalan mDNS tidak menghalangi penerimaan lewat QR atau alamat IP.
    let _ = shared.discovery.advertise(&device_name(), &format!("{:02x}{:02x}", tag[0], tag[1]), PORT);
    let hosts: Vec<String> = interfaces().into_iter().map(|(_, ip)| ip).collect();
    let link = pair::make_link(&hosts, PORT, &secret);
    let shared = shared.inner().clone();
    let shown = folder.display().to_string();
    std::thread::spawn(move || {
        while !stop.load(Ordering::SeqCst) {
            match listener.accept() {
                Ok((stream, from)) => serve(&app, &shared, stream, from, &secret, &folder, &stop),
                Err(_) => std::thread::sleep(Duration::from_millis(200)),
            }
        }
    });
    Ok(Receiving { code: secure::format_code(&secret), port: PORT, folder: shown, link })
}

fn serve(app: &AppHandle, shared: &Arc<Shared>, stream: TcpStream, from: SocketAddr, secret: &[u8; 10], folder: &PathBuf, stop: &AtomicBool) {
    // Di Windows soket hasil accept mewarisi mode nonblocking.
    if stream.set_nonblocking(false).is_err() || stream.set_read_timeout(Some(Duration::from_secs(10))).is_err() { return; }
    let (Ok(handle), Ok(timers), Ok(nonce)) = (stream.try_clone(), stream.try_clone(), random::<32>()) else { return };
    let Ok(mut channel_) = secure::accept(stream, secret, nonce, Aes::new) else { return };
    if session::configure(&timers).is_err() || shared.busy.swap(true, Ordering::SeqCst) { return; }
    let control = Arc::new(Control::default());
    if let Ok(mut a) = shared.active.lock() { a.push((control.clone(), handle)); }
    let approve = |entries: &[Entry]| {
        let (tx, rx) = channel();
        if let Ok(mut a) = shared.answer.lock() { *a = Some(tx); }
        let _ = app.emit("incoming", Incoming {
            from: from.ip().to_string(), count: entries.len(), size: entries.iter().map(|e| e.size).sum(),
            files: entries.iter().take(8).map(|e| e.path.clone()).collect(),
        });
        // Harus lebih pendek dari batas waktu baca pengirim (60 detik).
        rx.recv_timeout(Duration::from_secs(45)).unwrap_or(false) && !stop.load(Ordering::SeqCst)
    };
    let result = warp_core::receive(&mut channel_, folder, "paired", &control, approve, reporter(app.clone(), "terima".into()));
    let _ = app.emit("finished", match result {
        Ok(f) => Finished { id: "terima".into(), ok: true, message: format!("{} file diterima dan terverifikasi SHA-256 di {}", f.len(), folder.display()) },
        Err(e) => Finished { id: "terima".into(), ok: false, message: explain(e) },
    });
    if let Ok(mut a) = shared.active.lock() { a.retain(|(c, _)| !Arc::ptr_eq(c, &control)); }
    if let Ok(mut a) = shared.answer.lock() { *a = None; }
    shared.busy.store(false, Ordering::SeqCst);
}

#[tauri::command]
fn stop_receiving(shared: App) {
    shared.discovery.withdraw();
    if let Ok(mut s) = shared.receiving.lock() { if let Some(stop) = s.take() { stop.store(true, Ordering::SeqCst); } }
    if let Ok(mut a) = shared.answer.lock() { if let Some(tx) = a.take() { let _ = tx.send(false); } }
}

#[tauri::command]
fn respond(accept: bool, shared: App) {
    if let Ok(mut a) = shared.answer.lock() { if let Some(tx) = a.take() { let _ = tx.send(accept); } }
}

#[tauri::command]
fn cancel_transfer(shared: App) {
    if let Ok(a) = shared.active.lock() { for (c, s) in a.iter() { c.cancel(); let _ = s.shutdown(Shutdown::Both); } }
}

fn connect_any(targets: &[String]) -> Result<TcpStream, Error> {
    let mut last = Error::Protocol("alamat tidak dikenal");
    for target in targets {
        match target.to_socket_addrs().ok().and_then(|mut a| a.next()) {
            Some(addr) => match session::connect(addr) { Ok(s) => return Ok(s), Err(e) => last = e },
            None => {}
        }
    }
    Err(last)
}

/// Satu pengiriman penuh ke satu penerima (terenkripsi, ber-resume, terverifikasi). Mengembalikan ukuran potongan akhir.
fn deliver(app: &AppHandle, shared: &Arc<Shared>, control: &Arc<Control>, target: &Target, files: &[warp_core::Source], first: Option<&Arc<Mutex<Option<(Instant, u64)>>>>) -> Result<usize, Error> {
    let secret = secure::parse_code(&target.code).ok_or(Error::Protocol("kode pairing tidak valid"))?;
    let addresses: Vec<String> = target.address.split(',').map(str::trim).filter(|a| !a.is_empty()).take(8)
        .map(|a| if a.contains(':') { a.to_string() } else { format!("{a}:{PORT}") }).collect();
    if addresses.is_empty() { return Err(Error::Protocol("alamat penerima kosong")); }
    let stream = connect_any(&addresses)?;
    if let Ok(mut a) = shared.active.lock() { a.push((control.clone(), stream.try_clone()?)); }
    let nonce = random::<32>().map_err(|_| Error::Protocol("gagal membuat angka acak"))?;
    let mut channel_ = secure::connect(stream, &secret, nonce, Aes::new)?;
    let mut report = reporter(app.clone(), target.id.clone());
    warp_core::send_adaptive(&mut channel_, files, control, |done, total| {
        // Waktu dihitung sejak data pertama mengalir, bukan sejak menunggu persetujuan penerima.
        if let Some(f) = first { if let Ok(mut f) = f.lock() { f.get_or_insert((Instant::now(), done)); } }
        report(done, total)
    })
}

/// Selesai satu pengiriman: bersihkan, laporkan, dan lepas kunci sibuk setelah pengiriman terakhir.
fn settle(app: &AppHandle, shared: &Arc<Shared>, control: &Arc<Control>, id: &str, result: Result<usize, Error>, ok_text: String) {
    if let Ok(mut a) = shared.active.lock() { a.retain(|(c, _)| !Arc::ptr_eq(c, control)); }
    let message = match result {
        Ok(chunk) => Finished { id: id.into(), ok: true, message: format!("{ok_text} (potongan akhir {} KB)", chunk / 1024) },
        Err(_) if control.is_cancelled() => Finished { id: id.into(), ok: false, message: "Transfer dibatalkan.".into() },
        Err(e) => Finished { id: id.into(), ok: false, message: explain(e) },
    };
    let _ = app.emit("finished", message);
}

/// Kirim ke satu atau beberapa perangkat sekaligus; tiap perangkat punya kode dan koneksi sendiri.
#[tauri::command]
fn send_files(app: AppHandle, shared: App, targets: Vec<Target>, paths: Vec<String>) -> Result<(), String> {
    if targets.is_empty() || targets.len() > 8 { return Err("Pilih 1 sampai 8 perangkat tujuan.".into()); }
    if targets.iter().any(|t| secure::parse_code(&t.code).is_none()) { return Err("Kode harus 16 karakter seperti di layar penerima.".into()); }
    if shared.busy.swap(true, Ordering::SeqCst) { return Err("Masih ada transfer berjalan.".into()); }
    let shared = shared.inner().clone();
    shared.sending.store(targets.len(), Ordering::SeqCst);
    let control = Arc::new(Control::default());
    for target in targets {
        let (app, shared, control, paths) = (app.clone(), shared.clone(), control.clone(), paths.clone());
        std::thread::spawn(move || {
            let result = warp_core::collect(&paths.iter().map(PathBuf::from).collect::<Vec<_>>())
                .and_then(|files| deliver(&app, &shared, &control, &target, &files, None));
            settle(&app, &shared, &control, &target.id, result, "Terkirim dan terverifikasi SHA-256".into());
            if shared.sending.fetch_sub(1, Ordering::SeqCst) == 1 { shared.busy.store(false, Ordering::SeqCst); }
        });
    }
    Ok(())
}

/// Uji kecepatan: mengirim berkas uji 32 MiB. Penerima tetap harus menyetujuinya dan berkas ikut tersimpan di sana.
#[tauri::command]
fn benchmark(app: AppHandle, shared: App, target: Target) -> Result<(), String> {
    if secure::parse_code(&target.code).is_none() { return Err("Kode harus 16 karakter seperti di layar penerima.".into()); }
    if shared.busy.swap(true, Ordering::SeqCst) { return Err("Masih ada transfer berjalan.".into()); }
    let shared = shared.inner().clone();
    shared.sending.store(1, Ordering::SeqCst);
    std::thread::spawn(move || {
        const BYTES: u64 = 32 * 1024 * 1024;
        let control = Arc::new(Control::default());
        let path = std::env::temp_dir().join("warp-benchmark.bin");
        let run = || -> Result<(usize, f64, u64), Error> {
            let mut block = vec![0u8; 1024 * 1024];
            let seed = random::<8>().map_err(|_| Error::Protocol("gagal membuat angka acak"))?;
            let mut x = u64::from_le_bytes(seed) | 1;
            let mut f = std::fs::File::create(&path)?;
            for _ in 0..BYTES / block.len() as u64 {
                for b in block.iter_mut() { x ^= x << 13; x ^= x >> 7; x ^= x << 17; *b = x as u8; } // sulit dikompres, tanpa kriptografi
                std::io::Write::write_all(&mut f, &block)?;
            }
            drop(f);
            let files = vec![warp_core::Source { entry: Entry { path: "warp-benchmark.bin".into(), size: BYTES, mtime: 0 }, local: path.clone() }];
            let first = Arc::new(Mutex::new(None));
            let chunk = deliver(&app, &shared, &control, &target, &files, Some(&first))?;
            let (t0, done0) = first.lock().ok().and_then(|f| *f).ok_or(Error::Protocol("tidak ada data terkirim"))?;
            Ok((chunk, t0.elapsed().as_secs_f64().max(0.001), BYTES - done0))
        };
        let result = run();
        let _ = std::fs::remove_file(&path);
        if let Ok((chunk, seconds, bytes)) = &result {
            let _ = app.emit("benchmark", Bench { mbps: *bytes as f64 * 8.0 / seconds / 1e6, seconds: *seconds, bytes: *bytes, chunk: *chunk });
        }
        settle(&app, &shared, &control, &target.id, result.map(|(c, _, _)| c), "Uji kecepatan selesai".into());
        shared.sending.store(0, Ordering::SeqCst);
        shared.busy.store(false, Ordering::SeqCst);
    });
    Ok(())
}

fn main() {
    tauri::Builder::default()
        .plugin(tauri_plugin_dialog::init())
        .manage(Arc::new(Shared::default()))
        .setup(|app| {
            // Tanpa mDNS aplikasi tetap bisa dipakai lewat QR atau alamat IP.
            let _ = app.state::<Arc<Shared>>().discovery.start(app.handle().clone());
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![device_name, addresses, devices, parse_pair, describe, start_receiving, stop_receiving, respond, cancel_transfer, send_files, benchmark])
        .run(tauri::generate_context!())
        .expect("gagal menjalankan Warp");
}
