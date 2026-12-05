# Warp (Findxstd) — versi pengembangan
Windows, iOS, Android. Status: `point.md`. Belum bisa mengirim file antarperangkat.

## Build 3 aplikasi sekaligus (GitHub)
1. Unggah isi folder ini ke repository (termasuk `.github`).
2. Tab Actions, pilih "Build dan Release", klik Run workflow.
3. Hasil ada di halaman Releases: Windows Setup + Portable (.exe), Android (.apk), iOS (.ipa belum ditandatangani).

## Build di Windows 10/11
Pasang Rust (MSVC Build Tools), Node 22, dan WebView2, lalu:

    cd core && cargo test
    cd ../app && npm install && npm run tauri build

Installer: `app/src-tauri/target/release/bundle/nsis/`. Uninstaller dibuat otomatis oleh NSIS.

## Platform lain
Lihat `ios/README.md` dan `android/README.md`.
