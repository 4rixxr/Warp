use std::fs;
use std::net::TcpListener;
use std::path::PathBuf;
use std::sync::Arc;
use std::thread;
use std::time::{Duration, Instant};
use warp_core::{meter::Meter, session::*, *};

fn tmp(n: &str) -> PathBuf {
    let p = std::env::temp_dir().join(format!("warp-feat-{}-{n}", std::process::id()));
    let _ = fs::remove_dir_all(&p); fs::create_dir_all(p.join("src")).unwrap(); fs::create_dir_all(p.join("dst")).unwrap(); p
}

#[test] fn pause_longer_than_ping_interval_then_resume() {
    let t = tmp("pause"); fs::write(t.join("src/f"), vec![7u8; 900_000]).unwrap();
    let l = TcpListener::bind("127.0.0.1:0").unwrap(); let addr = l.local_addr().unwrap(); let d = t.join("dst");
    let r = thread::spawn(move || {
        let (mut s, _) = l.accept().unwrap();
        s.set_read_timeout(Some(Duration::from_secs(8))).unwrap(); // tanpa PING, jeda 11 dtk akan gagal
        receive(&mut s, &d, "p", &Control::default(), |_| true, |_, _| {})
    });
    let ctl = Arc::new(Control::default()); ctl.pause();
    let c = ctl.clone(); thread::spawn(move || { thread::sleep(Duration::from_secs(11)); c.resume(); });
    let start = Instant::now();
    let mut s = connect(addr).unwrap();
    send(&mut s, &collect(&[t.join("src/f")]).unwrap(), &ctl, |_, _| {}).unwrap();
    r.join().unwrap().unwrap();
    assert!(start.elapsed() >= Duration::from_secs(11));
    assert_eq!(fs::read(t.join("dst/f")).unwrap().len(), 900_000);
}
#[test] fn folder_with_same_name_is_not_replaced() {
    let t = tmp("dir"); fs::write(t.join("src/laporan"), b"isi").unwrap(); fs::create_dir(t.join("dst/laporan")).unwrap();
    let l = TcpListener::bind("127.0.0.1:0").unwrap(); let addr = l.local_addr().unwrap(); let d = t.join("dst");
    let r = thread::spawn(move || { let (mut s, _) = l.accept().unwrap(); receive(&mut s, &d, "p", &Control::default(), |_| true, |_, _| {}) });
    send(&mut connect(addr).unwrap(), &collect(&[t.join("src/laporan")]).unwrap(), &Control::default(), |_, _| {}).unwrap();
    r.join().unwrap().unwrap();
    assert!(t.join("dst/laporan").is_dir()); assert_eq!(fs::read(t.join("dst/laporan (1)")).unwrap(), b"isi");
}
#[test] fn retry_rules() {
    let ms = Duration::from_millis(1); let io = || Error::Io(std::io::ErrorKind::ConnectionReset.into());
    let mut n = 0; let v = with_retry(5, ms, &Control::default(), || { n += 1; if n < 3 { Err(io()) } else { Ok(n) } }).unwrap(); assert_eq!(v, 3);
    let mut n = 0; assert!(with_retry::<()>(3, ms, &Control::default(), || { n += 1; Err(io()) }).is_err()); assert_eq!(n, 3);
    let mut n = 0; assert!(with_retry::<()>(5, ms, &Control::default(), || { n += 1; Err(Error::Rejected) }).is_err()); assert_eq!(n, 1);
    let c = Control::default(); c.cancel();
    assert!(matches!(with_retry(5, ms, &c, || Ok(())), Err(Error::Cancelled)));
}
#[test] fn speed_and_eta() {
    let mut m = Meter::default(); let t = Instant::now(); let s = Duration::from_secs;
    assert_eq!(m.update(t, 0, 1000).remaining, None);
    let r = m.update(t + s(2), 200, 1000); assert_eq!(r.bytes_per_sec, 100.0); assert_eq!(r.remaining, Some(s(8)));
    for i in 3..20 { m.update(t + s(i), 200 + (i - 2) * 10, 1000); }
    assert!((m.update(t + s(20), 380, 1000).bytes_per_sec - 10.0).abs() < 0.01); // hanya jendela terakhir
    assert_eq!(m.update(t + s(21), 0, 1000).bytes_per_sec, 0.0); // mundur = mulai ulang
}
#[test] fn cleanup_only_old_part_files() {
    let t = tmp("clean"); let d = t.join("dst/.warp-partial"); fs::create_dir(&d).unwrap();
    fs::write(d.join("a.part"), b"1").unwrap(); fs::write(d.join("catatan.txt"), b"2").unwrap();
    assert_eq!(cleanup_partials(&t.join("dst"), Duration::from_secs(3600)).unwrap(), 0);
    assert_eq!(cleanup_partials(&t.join("dst"), Duration::ZERO).unwrap(), 1);
    assert!(d.join("catatan.txt").exists()); assert_eq!(cleanup_partials(&t.join("src"), Duration::ZERO).unwrap(), 0);
}

#[test] fn adaptive_chunk_grows_shrinks_and_stays_in_bounds() {
    use warp_core::adapt::*;
    let ms = Duration::from_millis;
    let mut c = Chunker::default();
    for _ in 0..20 { let n = c.size(); c.observe(n, ms(1)); }
    assert_eq!(c.size(), MAX_CHUNK);
    for _ in 0..20 { let n = c.size(); c.observe(n, ms(600)); }
    assert_eq!(c.size(), MIN_CHUNK);
    let n = c.size(); c.observe(n, ms(50)); assert_eq!(c.size(), MIN_CHUNK); // kondisi sedang: tetap
    c.observe(10, ms(1)); assert_eq!(c.size(), MIN_CHUNK);                   // potongan sisa diabaikan
}
