//! Ukuran potongan data yang menyesuaikan kondisi jaringan. Hanya pengirim yang berubah;
//! penerima menerima potongan berukuran apa pun hingga batas frame, jadi protokol tetap v1.
use std::time::Duration;

pub const MIN_CHUNK: usize = 64 * 1024;
pub const START_CHUNK: usize = 256 * 1024;
pub const MAX_CHUNK: usize = 2 * 1024 * 1024;
const FAST: Duration = Duration::from_millis(8);
const SLOW: Duration = Duration::from_millis(250);

/// Menulis potongan penuh yang cepat berarti jaringan lega: perbesar. Lambat berarti
/// penyangga penuh: perkecil agar jeda, batal, dan progres tetap responsif.
#[derive(Clone, Debug)]
pub struct Chunker { size: usize }
impl Default for Chunker { fn default() -> Self { Chunker { size: START_CHUNK } } }
impl Chunker {
    pub fn size(&self) -> usize { self.size }
    pub fn observe(&mut self, bytes: usize, took: Duration) {
        if bytes < self.size { return; } // potongan terakhir file tidak mewakili kecepatan
        if took < FAST { self.size = (self.size * 2).min(MAX_CHUNK); }
        else if took > SLOW { self.size = (self.size / 2).max(MIN_CHUNK); }
    }
}
