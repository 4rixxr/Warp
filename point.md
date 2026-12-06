# Warp — Point Progress
Per 5 Des 2026. Developer: Findxstd. Platform: Windows 10/11 (pertama), iOS, Android. Logo: A "pita terlipat", palet Aurora.

## Status v0.2.0: kirim/terima tersambung di 3 platform (alamat IP + kode)

## Hasil GitHub Actions (repo 4rixxr/Warp)
- [x] 5 Des: v0.1.0 (commit "Tahap 1") sukses di Windows, Android, iOS; pre-release v0.1.0-build.1 berisi 5 file
- [ ] v0.2.0 belum diunggah/di-build (pemilik mengunggah sendiri)

## Sudah diuji di sini (Linux, koneksi lokal satu mesin)
- [x] Mesin Rust: 17 tes (transfer, fitur, enkripsi dengan AES-GCM dari OpenSSL)
- [x] Mesin Kotlin: 6 tes (dengan pengganti JUnit sementara)
- [x] Rust <-> Kotlin lewat saluran terenkripsi, dua arah, file 30 MB identik
- [x] Tampilan Windows v0.2.0 dicek di Chromium dengan API Tauri tiruan

## Ditulis, BELUM di-compile/diuji di sini
- [~] Aplikasi Windows: logika main.rs lolos cek tipe dengan pengganti Tauri; build asli belum
- [~] core-aes/ (crate aes-gcm + tes vektor, diuji di Actions)
- [~] Aplikasi Android (NetModel.kt, UI)
- [~] Seluruh iOS, termasuk Secure.swift, Socket.swift, NetModel.swift, 6 tes XCTest
- [~] release.yml
- [ ] Uji antar perangkat asli: 6 arah (Win<->Android, Win<->iOS, Android<->iOS)

## Belum dibuat
- Pencarian otomatis (mDNS/Bonjour/NSD), QR, daftar perangkat tepercaya, forward secrecy
- Riwayat, notifikasi, tray, startup, pilih folder simpan, jeda di UI, coba ulang otomatis
- Transfer di latar belakang (HP harus tetap membuka Warp)
- Pratinjau file di Windows (hilang sejak pemilihan file memakai dialog asli)
- Tanda tangan release tetap (Android debug, iOS belum ditandatangani)

## Cara lanjut
1. Jalankan "Build dan Release"; kirim log job yang merah
2. Uji 6 arah di perangkat asli
3. Pencarian otomatis + QR, lalu riwayat dan latar belakang

Saat melanjutkan di chat baru: lampirkan zip dan point.md ini.

## Log perubahan
- 5 Des: logo Aurora, mesin transfer Rust, UI Windows, proyek Tauri
- 5 Des: iOS ditambahkan (WarpCore Swift, SwiftUI + Liquid Glass, workflow iOS)

- 5 Des: Android ditambahkan (core Kotlin teruji, UI Compose), workflow gabungan ke Releases

- 5 Des: v0.2.0, jaringan terenkripsi dan kirim/terima tersambung di Windows, Android, iOS

- 6 Des: AES dipindah ke core-aes/, perbaikan penutupan soket ganda di iOS, opt-in Compose, .gitattributes dari repo

Aturan: point.md diperbarui setiap ada perubahan.

- 5 Des: README utama ditulis ulang (header/footer seperti TonePix, panduan pasang), folder assets/
