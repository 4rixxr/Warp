//! Kecepatan dan perkiraan sisa waktu dari jendela 5 detik terakhir.
use std::collections::VecDeque;
use std::time::{Duration, Instant};

const WINDOW: Duration = Duration::from_secs(5);

#[derive(Default)]
pub struct Meter { samples: VecDeque<(Instant, u64)> }

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Rate { pub bytes_per_sec: f64, pub remaining: Option<Duration> }

impl Meter {
    /// Panggil `reset` setelah jeda atau resume supaya lonjakan tidak ikut dihitung.
    pub fn reset(&mut self) { self.samples.clear(); }
    pub fn update(&mut self, now: Instant, done: u64, total: u64) -> Rate {
        if self.samples.back().is_some_and(|&(_, d)| done < d) { self.reset(); }
        // Sampel dibatasi per 100 ms agar memori tetap kecil.
        if self.samples.back().is_none_or(|&(t, _)| now.saturating_duration_since(t) >= Duration::from_millis(100)) {
            self.samples.push_back((now, done));
        }
        while self.samples.len() > 1 && now.saturating_duration_since(self.samples[1].0) >= WINDOW { self.samples.pop_front(); }
        let (t0, d0) = self.samples[0];
        let secs = now.saturating_duration_since(t0).as_secs_f64();
        let speed = if secs > 0.0 { done.saturating_sub(d0) as f64 / secs } else { 0.0 };
        let remaining = (speed > 0.0).then(|| Duration::from_secs_f64((total.saturating_sub(done) as f64 / speed).min(1e9)));
        Rate { bytes_per_sec: speed, remaining }
    }
}
