<p align="center">
  <img src="assets/warp-logo.png" alt="Logo Warp" width="180">
</p>

<h1 align="center">Warp</h1>

<p align="center"><i>Share Without Limits. Berbagi file langsung antarperangkat.</i></p>

<p align="center">
  <a href="../../releases"><img src="https://img.shields.io/badge/version-v0.1.0-3fb950?style=for-the-badge" alt="Versi 0.1.0"></a>
  <img src="https://img.shields.io/badge/windows-10%20%7C%2011%20(64--bit)-0078d4?style=for-the-badge" alt="Windows 10/11 64-bit">
  <img src="https://img.shields.io/badge/android-8.0%2B-3ddc84?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0 ke atas">
  <img src="https://img.shields.io/badge/iOS-17%2B-000000?style=for-the-badge&logo=apple&logoColor=white" alt="iOS 17 ke atas">
  <img src="https://img.shields.io/badge/price-free-a371f7?style=for-the-badge" alt="Gratis">
  <img src="https://img.shields.io/badge/status-in%20development-d29922?style=for-the-badge" alt="Dalam pengembangan">
  <a href="https://discord.gg/xQJhRzS36D"><img src="https://img.shields.io/badge/discord-join-5865f2?style=for-the-badge&logo=discord&logoColor=white" alt="Gabung Discord kami"></a>
</p>

**Warp** adalah aplikasi berbagi file lintas perangkat untuk Windows, Android, dan iOS. Tujuannya:
mengirim file lewat jaringan lokal, tanpa kabel (Wi-Fi) maupun berkabel, tanpa mengunggahnya ke cloud.

**Gratis. Tanpa akun, tanpa iklan, tanpa cloud.**

> [!IMPORTANT]
> Warp masih dalam tahap pengembangan. Kirim dan terima memakai alamat IP dan kode pairing.
> Pencarian perangkat otomatis, QR, dan riwayat belum ada.

- [Fitur](#fitur)
- [Cara memakai](#cara-memakai)
- [Unduh](#unduh)
- [Kebutuhan sistem](#kebutuhan-sistem)
- [Panduan pemasangan](#panduan-pemasangan)
  - [Windows](#windows)
  - [Android](#android)
  - [iPhone dan iPad](#iphone-dan-ipad)
- [Build sendiri](#build-sendiri)
- [FAQ](#faq)
- [Roadmap](#roadmap)
- [Komponen pihak ketiga](#komponen-pihak-ketiga)

## Fitur

| Fitur | Status |
|---|---|
| Kirim dan terima antara Windows, Android, dan iOS | Tersedia (versi uji) |
| Koneksi terenkripsi AES-256-GCM dengan kode pairing | Tersedia |
| Persetujuan penerima, verifikasi SHA-256, tidak menimpa file | Tersedia |
| Pilih file dan folder; foto dan video di Android dan iOS | Tersedia |
| Pencarian perangkat otomatis, QR | Direncanakan |
| Riwayat transfer, notifikasi, jalan di latar belakang | Direncanakan |

## Cara memakai

1. Sambungkan kedua perangkat ke jaringan yang sama:
   - **Tanpa kabel:** Wi-Fi yang sama, atau hotspot dari salah satu HP.
   - **Berkabel:** kabel LAN, atau kabel USB dengan **USB tethering** (Android) / **Personal Hotspot** (iPhone). Kabel data tanpa tethering tidak cukup.
2. Di **penerima**, buka **Terima → Mulai menerima**. Muncul kode dan alamat IP.
3. Di **pengirim**, buka **Kirim**, pilih file, isi alamat IP dan kode, tekan **Kirim**.
4. Di penerima, tekan **Terima** (batas waktu 45 detik).

File tersimpan di `Downloads\Warp` (Windows), `Download/Warp` (Android 10+), atau app **Files → iPhone Saya → Warp** (iOS).

**Tidak bisa terhubung?**
- Windows: saat Firewall bertanya, izinkan Warp untuk jaringan **Private** dan **Public**.
- iPhone: **Settings → Privacy & Security → Local Network → Warp** harus aktif.
- Jika ada beberapa alamat IP, coba satu per satu. Wi-Fi tamu sering memblokir koneksi antarperangkat.
- Biarkan Warp tetap terbuka di HP selama transfer.
- Transfer putus: kirim ulang selagi penerima masih terbuka, lanjutan dimulai dari bagian yang sudah diterima.

Detail keamanan: [core/SECURITY.md](core/SECURITY.md).

## Unduh

Ambil build terbaru di **[halaman Releases](../../releases)**.

| File | Platform | Keterangan |
|---|---|---|
| `Warp-Windows-Setup.exe` | Windows | Installer, dilengkapi uninstaller |
| `Warp-Windows-Portable.exe` | Windows | Langsung dijalankan tanpa dipasang |
| `Warp-Android-debug.apk` | Android | Build pengujian |
| `Warp-iOS-unsigned.ipa` | iOS | Belum ditandatangani, dipasang lewat sideload |
| `SHA256SUMS.txt` | Semua | Checksum untuk memastikan unduhan utuh |

### Periksa unduhan

Di Windows, jalankan di Command Prompt lalu cocokkan hasilnya dengan `SHA256SUMS.txt`:

```bat
certutil -hashfile Warp-Windows-Setup.exe SHA256
```

## Kebutuhan sistem

| Platform | Minimum |
|---|---|
| **Windows** | Windows 10 atau 11 64-bit, RAM 4 GB, Microsoft Edge WebView2 Runtime |
| **Android** | Android 8.0 (API 26) |
| **iOS** | iOS atau iPadOS 17. Liquid Glass tampil di versi 26 ke atas |

## Panduan pemasangan

### Windows

**Installer**
1. Unduh `Warp-Windows-Setup.exe`.
2. Klik dua kali. Pemasangan hanya untuk pengguna saat ini, tanpa perlu hak administrator.
3. Jika muncul peringatan SmartScreen (file belum memiliki tanda tangan kode), pastikan file berasal dari
   repository ini, lalu klik **More info → Run anyway**.
4. Buka **Warp** dari Start Menu.

Untuk menghapus: **Settings → Apps → Installed apps → Warp → Uninstall**.

**Portable**
1. Unduh `Warp-Windows-Portable.exe`, simpan di folder mana saja.
2. Klik dua kali untuk menjalankan.
3. Jika jendela tidak muncul, pasang [WebView2 Runtime](https://developer.microsoft.com/microsoft-edge/webview2/).
   Windows 11 umumnya sudah memilikinya.

### Android

1. Unduh `Warp-Android-debug.apk` di HP.
2. Buka file tersebut. Jika diminta, izinkan **Instal aplikasi tidak dikenal** untuk browser atau pengelola file yang dipakai.
3. Ketuk **Instal**, lalu **Buka**.
4. Setelah selesai, izin tadi boleh dimatikan kembali.

> [!NOTE]
> Kunci tanda tangan build pengujian berubah setiap build. Copot versi lama sebelum memasang versi baru.

### iPhone dan iPad

File IPA belum ditandatangani, jadi tidak bisa langsung dipasang. Gunakan alat sideload seperti
[AltStore](https://altstore.io) atau [Sideloadly](https://sideloadly.io).

**Contoh dengan Sideloadly (perlu komputer)**
1. Pasang Sideloadly di komputer dan sambungkan iPhone dengan kabel. Ketuk **Trust** di iPhone.
2. Unduh `Warp-iOS-unsigned.ipa`, lalu tarik ke jendela Sideloadly.
3. Masukkan Apple ID Anda, klik **Start**.
4. Di iPhone, buka **Settings → General → VPN & Device Management**, pilih Apple ID Anda, ketuk **Trust**.
5. Aktifkan **Settings → Privacy & Security → Developer Mode**, lalu mulai ulang iPhone.
6. Buka **Warp**.

> [!NOTE]
> Dengan Apple ID gratis, aplikasi berlaku 7 hari dan perlu dipasang ulang. Jumlah aplikasi sideload juga dibatasi.

## Build sendiri

**Ketiga platform sekaligus (GitHub Actions)**
1. Fork atau unggah repository ini, termasuk folder `.github`.
2. Buka tab **Actions**, pilih **Build dan Release**, klik **Run workflow**.
3. Hasilnya muncul di **Releases** sebagai pre-release. Platform yang gagal di-build dilewati.

**Di komputer sendiri**

| Platform | Kebutuhan | Perintah |
|---|---|---|
| Windows | Rust (MSVC), Node 22, WebView2 | `cd app && npm install && npm run tauri build` |
| Android | JDK 17, Android SDK 35, Gradle 8.14.3 | `cd android && gradle :core:test :app:assembleDebug` |
| iOS | Mac, Xcode 26+, XcodeGen | `cd ios && xcodegen generate && open Warp.xcodeproj` |

Struktur proyek: `core/` mesin transfer Rust dan [spesifikasi protokol](core/PROTOCOL.md), `app/` Windows,
`core-aes/` enkripsi Windows,
`android/` Android, `ios/` iOS. Status pengerjaan ada di [point.md](point.md).

## FAQ

**Apakah Warp gratis?**
Ya. Tanpa keanggotaan, akun, atau iklan.

**Apakah file saya diunggah ke internet?**
Tidak. Warp dirancang untuk transfer langsung di jaringan lokal.

**Perlu internet?**
Tidak. Cukup kedua perangkat saling terhubung di jaringan lokal.

**Menemukan bug?**
Buka [issue](../../issues) atau beri tahu kami di [Discord](https://discord.gg/xQJhRzS36D). Sertakan versi Warp, jenis perangkat, versi sistem, dan langkah untuk mengulanginya.

## Roadmap

- [x] Enkripsi dan kode pairing
- [x] Kirim dan terima antara Windows, Android, dan iOS
- [ ] Pencarian perangkat otomatis dan QR
- [ ] Riwayat transfer dan notifikasi
- [ ] macOS
- [ ] Web

## Komponen pihak ketiga

Setiap komponen mengikuti lisensinya masing-masing.

- [Tauri](https://github.com/tauri-apps/tauri)
- [React](https://github.com/facebook/react)
- [React Icons](https://github.com/react-icons/react-icons) dan [Lucide](https://lucide.dev)
- [Jetpack Compose dan AndroidX](https://developer.android.com/jetpack)
- [XcodeGen](https://github.com/yonaskolb/XcodeGen)

Bagikan hanya file yang Anda berhak bagikan.

---

<p align="center">
  <b>Created by FindX Studios.</b>
</p>

<p align="center">
  <img src="assets/findx-studios.png" alt="FindX Studios" width="720">
</p>
