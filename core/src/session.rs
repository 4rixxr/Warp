//! Koneksi TCP dengan batas waktu dan coba ulang otomatis.
use crate::{Control, Error, Result};
use std::net::{SocketAddr, TcpStream};
use std::time::{Duration, Instant};

/// Harus jauh lebih besar dari selang PING saat dijeda (5 detik).
pub const IO_TIMEOUT: Duration = Duration::from_secs(60);

pub fn connect(addr: SocketAddr) -> Result<TcpStream> {
    let s = TcpStream::connect_timeout(&addr, Duration::from_secs(10))?;
    configure(&s)?;
    Ok(s)
}
pub fn configure(s: &TcpStream) -> Result<()> {
    s.set_read_timeout(Some(IO_TIMEOUT))?;
    s.set_write_timeout(Some(IO_TIMEOUT))?;
    s.set_nodelay(true)?;
    Ok(())
}

/// Hanya gangguan koneksi dan gagal verifikasi yang layak dicoba lagi.
pub fn retryable(e: &Error) -> bool { matches!(e, Error::Io(_) | Error::Integrity(_)) }

/// Jalankan `attempt` sampai berhasil, maksimal `max` kali, jeda berlipat (maks 30 detik).
/// Kesalahan file lokal juga berupa `Io`, jadi jumlah percobaan sengaja dibatasi.
pub fn with_retry<T>(max: u32, first_delay: Duration, ctl: &Control, mut attempt: impl FnMut() -> Result<T>) -> Result<T> {
    let mut delay = first_delay;
    let mut tries = 0;
    loop {
        if ctl.is_cancelled() { return Err(Error::Cancelled); }
        tries += 1;
        match attempt() {
            Err(e) if tries < max && retryable(&e) => {
                let start = Instant::now();
                while start.elapsed() < delay {
                    if ctl.is_cancelled() { return Err(Error::Cancelled); }
                    std::thread::sleep(Duration::from_millis(20).min(delay));
                }
                delay = (delay * 2).min(Duration::from_secs(30));
            }
            other => return other,
        }
    }
}
