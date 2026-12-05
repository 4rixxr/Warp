# Warp — Point Progress
Per 5 Des 2026. Developer: Findxstd. Platform: Windows 10/11 (pertama), iOS, Android. Logo: A "pita terlipat", palet Aurora.

## Sudah selesai
- [x] Logo final (brand/): latar #0E3B43 → #04161C, pita #F2FFFB, lipatan #0E9F8A → #7CF7C4
- [x] core/ : mesin transfer Rust (tanpa dependensi luar), 12 tes lulus (`cargo test`, di Linux, lewat TCP loopback)
  - protokol berversi (core/PROTOCOL.md), streaming per potongan 256 KiB
  - persetujuan penerima sebelum menulis apa pun
  - lanjut setelah koneksi putus, verifikasi SHA-256, file sementara
  - tidak menimpa file, penolakan path traversal dan nama terlarang Windows
  - jeda (dengan PING agar koneksi hidup) dan batal, sudah diuji
  - kecepatan + estimasi waktu (meter.rs), batas waktu koneksi + coba ulang (session.rs)
  - pembersihan file sementara lama; folder bernama sama tidak tertimpa

- [x] app/src : tampilan React 6 halaman, tema Aurora terang/gelap
  - berfungsi: navigasi, pilih/tarik file, daftar + ukuran + pratinjau gambar, hapus item, ganti tema
  - sudah dicek di Chromium (pratinjau dengan bundler bun, API Tauri diganti tiruan khusus pratinjau):
    beranda, pilih 2 file, tema gelap. Tarik-lepas dan pilih folder juga sudah diuji di Chromium.
- [~] app/src-tauri, workflow GitHub Actions, README : sudah ditulis, BELUM PERNAH di-compile/dijalankan
  - cek tipe TypeScript dan build Vite juga belum dijalankan
  - Tailwind belum dipakai (CSS biasa); SQLite belum ada

## Belum selesai (Windows / bersama)
- [ ] Penghubung UI ke core (kirim, terima, progres)
- [ ] Enkripsi TLS dan autentikasi perangkat — WAJIB sebelum core dipakai di jaringan
- [ ] mDNS discovery, QR pairing, status perangkat (WebSocket)
- [ ] Antrean transfer paralel, cek ruang disk
- [ ] Memanggil meter, coba ulang, dan cleanup_partials dari aplikasi
- [ ] Jeda lama di sisi penerima bisa memutus koneksi pengirim (batas 60 dtk)
- [ ] Riwayat SQLite, pengaturan, tray, notifikasi, startup, firewall
- [ ] Installer .exe, versi portable, uji di Windows 10/11, uji file sangat besar

## iOS (ditambahkan 5 Des 2026)
Status: KODE SUDAH DITULIS, BELUM PERNAH DI-COMPILE ATAU DIJALANKAN (tidak ada Swift/Xcode di sini).
- [~] ios/WarpCore : protokol v1 di Swift (CryptoKit): kirim, terima, lanjut, verifikasi, aman jalur
  - 4 tes XCTest ditulis; satu membandingkan byte dengan rekaman asli dari mesin Rust
- [~] ios/Warp : SwiftUI, iOS 17+, 5 tab (Beranda, Kirim, Terima, Riwayat, Pengaturan)
  - pilih file/folder/foto/video, ukuran, pratinjau Quick Look, hapus, tema
  - Liquid Glass iOS 26+: tab bar bawaan, tombol glass/glassProminent, GlassEffectContainer,
    tab bar mengecil saat digulir; iOS 17-25 memakai gaya standar
- [~] ios/project.yml (XcodeGen), ikon aplikasi Aurora, workflow "Build iOS" (sekarang digabung ke release.yml)

### Belum selesai di iOS
- [ ] Build dan tes pertama, perbaiki error
- [ ] Network.framework + TLS + pairing, Bonjour (butuh izin jaringan lokal di Info.plist), QR
- [ ] Penghubung UI ke WarpCore, progres, riwayat, notifikasi
- [ ] Meter kecepatan, coba ulang, pembersihan file sementara (baru ada di Rust)
- [ ] Penerimaan di latar belakang dibatasi iOS: perlu dirancang
- [ ] Penandatanganan (akun Apple) untuk pasang di iPhone / TestFlight

## Android (ditambahkan 5 Des 2026)
- [x] android/core : protokol v1 di Kotlin (kirim, terima, lanjut, verifikasi, aman jalur)
  - 4 tes lulus di sini (dijalankan dengan pengganti JUnit sementara; JUnit asli di Actions)
  - uji silang dengan mesin Rust lewat TCP lokal di Linux: file 5 MB dua arah, hasil identik
- [~] android/app : Jetpack Compose, 5 tab, pilih file/folder/media, pratinjau lewat aplikasi lain, tema
  - BELUM PERNAH di-compile (tidak ada Android SDK di sini)

### Belum selesai di Android
- [ ] Build pertama, perbaiki error
- [ ] NSD (mDNS), TLS + pairing, QR, izin jaringan, layanan latar depan + notifikasi
- [ ] Penghubung UI ke core, penyimpanan hasil ke folder pilihan, riwayat
- [ ] Kunci tanda tangan release tetap (sekarang debug, berubah tiap build)

## Release otomatis
- [~] .github/workflows/release.yml (menggantikan windows.yml dan ios.yml): dijalankan manual,
  membangun Windows, Android, iOS lalu membuat pre-release. Platform yang gagal dilewati.
  Belum pernah dijalankan.

## Kendala lingkungan
Unduhan paket diblokir dan tidak ada alat build Windows, jadi .exe belum bisa dibuat di sini.
Build nanti: di PC Windows (Rust + Node + WebView2) atau lewat GitHub Actions "Build dan Release".

## Cara lanjut
1. Jalankan "Build dan Release", perbaiki error tiap platform
2. TLS + pairing di ketiga platform, baru pencarian perangkat (mDNS/Bonjour/NSD)
3. Hubungkan UI ke mesin transfer, riwayat, pengaturan
4. Uji antarperangkat asli

Saat melanjutkan di chat baru: lampirkan zip dan point.md ini.

## Log perubahan
- 5 Des: logo Aurora, mesin transfer Rust, UI Windows, proyek Tauri
- 5 Des: iOS ditambahkan (WarpCore Swift, SwiftUI + Liquid Glass, workflow iOS)

- 5 Des: Android ditambahkan (core Kotlin teruji, UI Compose), workflow gabungan ke Releases

Aturan: point.md diperbarui setiap ada perubahan.
