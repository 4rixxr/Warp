# Warp — Point Progress
Per 6 Des 2026. Developer: Findxstd. Platform: Windows 10/11 (pertama), iOS, Android. Logo: A "pita terlipat", palet Aurora.

## Status v0.5.0: mesin adaptif, multi perangkat, benchmark, bahasa di Windows, Android, iOS (Android/iOS belum dicompile)

## Hasil GitHub Actions (repo 4rixxr/Warp)
- [x] 5 Des: v0.1.0 (commit "Tahap 1") sukses di Windows, Android, iOS; pre-release v0.1.0-build.1 berisi 5 file
- [ ] v0.2.0 dan v0.3.0: hasil build belum diketahui (pemilik mengunggah sendiri)

## Sudah diuji di sini (Linux, koneksi lokal satu mesin)
- [x] Mesin Rust: 20 tes (termasuk mesin adaptif; resume dan transfer terenkripsi lulus dengan potongan adaptif) (transfer, fitur, enkripsi dengan AES-GCM dari OpenSSL, tautan QR)
- [x] Mesin Kotlin: 9 tes (ChunkerTest ditambah) termasuk tautan QR (dengan pengganti JUnit sementara)
- [x] Rust <-> Kotlin lewat saluran terenkripsi, dua arah, file 30 MB identik
- [x] Tampilan Windows v0.3.0 (QR, daftar perangkat) dicek di Chromium dengan Tauri, qrcode, dan jsQR tiruan

- [x] Tampilan Windows: pilih bahasa pertama kali, simpan pilihan, tujuan banyak, tombol uji kecepatan (data Tauri tiruan)

## Ditulis, BELUM di-compile/diuji di sini
- [~] Aplikasi Windows: main.rs + discovery.rs lolos cek tipe dengan pengganti Tauri dan mdns-sd; build asli belum
- [~] Qr.tsx: tampil QR dan scan webcam (belum dicoba dengan pustaka dan kamera asli)
- [~] Android: Discovery.kt (NSD), Qr.kt, scanner ZXing
- [~] iOS: Discovery.swift (Bonjour), QRViews.swift (VisionKit), tes PairTests
- [~] core-aes/ (crate aes-gcm + tes vektor, diuji di Actions)
- [~] Aplikasi Android (NetModel.kt, UI)
- [ ] Pencarian dan QR di perangkat asli
- [~] Seluruh iOS, termasuk Secure.swift, Socket.swift, NetModel.swift, 6 tes XCTest
- [~] release.yml
- [ ] Uji antar perangkat asli: 6 arah (Win<->Android, Win<->iOS, Android<->iOS)

- [~] Windows + Android + iOS v0.5.0 (Android: Strings.kt, NetModel multi-tujuan/benchmark, dialog bahasa; iOS: Localizable.strings en, NetModel multi-tujuan, LanguagePicker, locale env) BELUM dicompile; main.rs (send_files banyak tujuan, benchmark) lolos cek tipe dengan pengganti; Chunker di Swift (Adapt.swift + ChunkerTests) belum dicompile
## Belum dibuat
- Terjemahan Inggris di Android/iOS hanya untuk teks tetap; pesan berisi angka/nama tertentu dan pesan galat mesin tetap Indonesia
- Pesan dari mesin Windows (Rust) masih berbahasa Indonesia walau bahasa Inggris dipilih
- Benchmark mengukur kecepatan ke satu penerima dengan file uji nyata; belum ada riwayat hasil
- Daftar perangkat tepercaya, forward secrecy
- Membuka Warp langsung dari aplikasi kamera bawaan (skema warp:// belum didaftarkan)
- Riwayat, notifikasi, tray, startup, pilih folder simpan, jeda di UI, coba ulang otomatis
- Transfer di latar belakang (HP harus tetap membuka Warp)
- Pratinjau file di Windows (hilang sejak pemilihan file memakai dialog asli)
- Tanda tangan release tetap (Android debug, iOS belum ditandatangani)

## Cara lanjut
1. Jalankan "Build dan Release"; kirim log job yang merah
2. Uji 6 arah di perangkat asli, termasuk daftar perangkat dan scan QR
3. Riwayat, notifikasi, transfer di latar belakang, perangkat tepercaya

Saat melanjutkan di chat baru: lampirkan zip dan point.md ini.

## Log perubahan
- 5 Des: logo Aurora, mesin transfer Rust, UI Windows, proyek Tauri
- 5 Des: iOS ditambahkan (WarpCore Swift, SwiftUI + Liquid Glass, workflow iOS)

- 5 Des: Android ditambahkan (core Kotlin teruji, UI Compose), workflow gabungan ke Releases

- 5 Des: v0.2.0, jaringan terenkripsi dan kirim/terima tersambung di Windows, Android, iOS

- 6 Des: AES dipindah ke core-aes/, perbaikan penutupan soket ganda di iOS, opt-in Compose, .gitattributes dari repo

- 5 Des: README utama ditulis ulang (header/footer seperti TonePix, panduan pasang), folder assets/
- 6 Des: v0.3.0, pencarian otomatis (mDNS/NSD/Bonjour), QR pairing + scan di 3 platform, pengirim mencoba beberapa alamat, README dan SECURITY.md diperbarui
- 6 Des: v0.4.0, mesin transfer adaptif (Rust/Kotlin/Swift), multi perangkat + benchmark + bahasa di Windows
- 6 Des: v0.5.0, multi perangkat + benchmark + bahasa di Android dan iOS; README ditulis ulang dalam bahasa Inggris

Aturan: point.md diperbarui setiap ada perubahan.
