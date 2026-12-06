#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

use warp_aes::Aes;
use serde::Serialize;
use std::net::{Shutdown, SocketAddr, TcpListener, TcpStream, ToSocketAddrs};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{channel, Sender};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use tauri::{AppHandle, Emitter, Manager, State};
use warp_core::{meter::Meter, secure, session, Control, Entry, Error};

const PORT: u16 = 47800;

#[derive(Default)]
struct Shared {
    receiving: Mutex<Option<Arc<AtomicBool>>>,
    answer: Mutex<Option<Sender<bool>>>,
    active: Mutex<Option<(Arc<Control>, TcpStream)>>,
    busy: AtomicBool,
}
type App<'a> = State<'a, Arc<Shared>>;

#[derive(Serialize, Clone)] struct Info { path: String, name: String, size: u64, count: usize }
#[derive(Serialize, Clone)] struct Incoming { from: String, files: Vec<String>, count: usize, size: u64 }
#[derive(Serialize, Clone)] struct Progress { done: u64, total: u64, speed: f64, eta: Option<u64> }
#[derive(Serialize, Clone)] struct Finished { ok: bool, message: String }
#[derive(Serialize)] struct Receiving { code: String, port: u16, folder: String }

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
fn reporter(app: AppHandle) -> impl FnMut(u64, u64) {
    let mut meter = Meter::default();
    let mut last: Option<Instant> = None;
    move |done, total| {
        let now = Instant::now();
        let rate = meter.update(now, done, total);
        if done == total || last.is_none_or(|t| now - t >= Duration::from_millis(200)) {
            last = Some(now);
            let _ = app.emit("progress", Progress { done, total, speed: rate.bytes_per_sec, eta: rate.remaining.map(|d| d.as_secs()) });
        }
    }
}

#[tauri::command]
fn device_name() -> String { std::env::var("COMPUTERNAME").unwrap_or_else(|_| "Komputer ini".into()) }

#[tauri::command]
fn addresses() -> Vec<String> {
    local_ip_address::list_afinet_netifas().unwrap_or_default().into_iter()
        .filter(|(_, ip)| ip.is_ipv4() && !ip.is_loopback() && !ip.to_string().starts_with("169.254."))
        .map(|(name, ip)| format!("{ip}  ({name})")).collect()
}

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
    Ok(Receiving { code: secure::format_code(&secret), port: PORT, folder: shown })
}

fn serve(app: &AppHandle, shared: &Arc<Shared>, stream: TcpStream, from: SocketAddr, secret: &[u8; 10], folder: &PathBuf, stop: &AtomicBool) {
    // Di Windows soket hasil accept mewarisi mode nonblocking.
    if stream.set_nonblocking(false).is_err() || stream.set_read_timeout(Some(Duration::from_secs(10))).is_err() { return; }
    let (Ok(handle), Ok(timers), Ok(nonce)) = (stream.try_clone(), stream.try_clone(), random::<32>()) else { return };
    let Ok(mut channel_) = secure::accept(stream, secret, nonce, Aes::new) else { return };
    if session::configure(&timers).is_err() || shared.busy.swap(true, Ordering::SeqCst) { return; }
    let control = Arc::new(Control::default());
    if let Ok(mut a) = shared.active.lock() { *a = Some((control.clone(), handle)); }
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
    let result = warp_core::receive(&mut channel_, folder, "paired", &control, approve, reporter(app.clone()));
    let _ = app.emit("finished", match result {
        Ok(f) => Finished { ok: true, message: format!("{} file diterima di {}", f.len(), folder.display()) },
        Err(e) => Finished { ok: false, message: explain(e) },
    });
    if let Ok(mut a) = shared.active.lock() { *a = None; }
    if let Ok(mut a) = shared.answer.lock() { *a = None; }
    shared.busy.store(false, Ordering::SeqCst);
}

#[tauri::command]
fn stop_receiving(shared: App) {
    if let Ok(mut s) = shared.receiving.lock() { if let Some(stop) = s.take() { stop.store(true, Ordering::SeqCst); } }
    if let Ok(mut a) = shared.answer.lock() { if let Some(tx) = a.take() { let _ = tx.send(false); } }
}

#[tauri::command]
fn respond(accept: bool, shared: App) {
    if let Ok(mut a) = shared.answer.lock() { if let Some(tx) = a.take() { let _ = tx.send(accept); } }
}

#[tauri::command]
fn cancel_transfer(shared: App) {
    if let Ok(a) = shared.active.lock() { if let Some((c, s)) = a.as_ref() { c.cancel(); let _ = s.shutdown(Shutdown::Both); } }
}

#[tauri::command]
fn send_files(app: AppHandle, shared: App, address: String, code: String, paths: Vec<String>) -> Result<(), String> {
    let secret = secure::parse_code(&code).ok_or("Kode harus 16 karakter seperti di layar penerima.")?;
    let address = address.trim().to_string();
    let target = if address.contains(':') { address } else { format!("{address}:{PORT}") };
    if shared.busy.swap(true, Ordering::SeqCst) { return Err("Masih ada transfer berjalan.".into()); }
    let shared = shared.inner().clone();
    std::thread::spawn(move || {
        let control = Arc::new(Control::default());
        let result = (|| -> Result<(), Error> {
            let files = warp_core::collect(&paths.iter().map(PathBuf::from).collect::<Vec<_>>())?;
            let addr = target.to_socket_addrs()?.next().ok_or(Error::Protocol("alamat tidak dikenal"))?;
            let stream = session::connect(addr)?;
            if let Ok(mut a) = shared.active.lock() { *a = Some((control.clone(), stream.try_clone()?)); }
            let nonce = random::<32>().map_err(|_| Error::Protocol("gagal membuat angka acak"))?;
            let mut channel_ = secure::connect(stream, &secret, nonce, Aes::new)?;
            warp_core::send(&mut channel_, &files, &control, reporter(app.clone()))
        })();
        if let Ok(mut a) = shared.active.lock() { *a = None; }
        shared.busy.store(false, Ordering::SeqCst);
        let _ = app.emit("finished", match result {
            Ok(()) => Finished { ok: true, message: "Terkirim dan terverifikasi.".into() },
            Err(e) if control.is_cancelled() => { let _ = e; Finished { ok: false, message: "Transfer dibatalkan.".into() } }
            Err(e) => Finished { ok: false, message: explain(e) },
        });
    });
    Ok(())
}

fn main() {
    tauri::Builder::default()
        .plugin(tauri_plugin_dialog::init())
        .manage(Arc::new(Shared::default()))
        .invoke_handler(tauri::generate_handler![device_name, addresses, describe, start_receiving, stop_receiving, respond, cancel_transfer, send_files])
        .run(tauri::generate_context!())
        .expect("gagal menjalankan Warp");
}
