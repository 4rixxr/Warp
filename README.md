<p align="center">
  <img src="assets/warp-logo.png" alt="Warp logo" width="180">
</p>

<h1 align="center">Warp</h1>

<p align="center"><i>Share Without Limits. Share files directly between your devices.</i></p>

<p align="center">
  <a href="../../releases"><img src="https://img.shields.io/badge/version-v0.5.0-3fb950?style=for-the-badge" alt="Version 0.5.0"></a>
  <img src="https://img.shields.io/badge/windows-10%20%7C%2011%20(64--bit)-0078d4?style=for-the-badge" alt="Windows 10/11 64-bit">
  <img src="https://img.shields.io/badge/android-8.0%2B-3ddc84?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0 and up">
  <img src="https://img.shields.io/badge/iOS-17%2B-000000?style=for-the-badge&logo=apple&logoColor=white" alt="iOS 17 and up">
  <img src="https://img.shields.io/badge/price-free-a371f7?style=for-the-badge" alt="Free">
  <img src="https://img.shields.io/badge/status-in%20development-d29922?style=for-the-badge" alt="In development">
  <a href="https://discord.gg/xQJhRzS36D"><img src="https://img.shields.io/badge/discord-join-5865f2?style=for-the-badge&logo=discord&logoColor=white" alt="Join our Discord"></a>
</p>

**Warp** is a cross-device file sharing app for Windows, Android, and iOS. It sends files over your local
network, wirelessly (Wi-Fi) or wired, without uploading anything to the cloud.

**Free. No account, no ads, no cloud.**

> [!IMPORTANT]
> Warp is still in development. Device discovery, QR pairing, multi-device sending, the speed test, and the
> language setting are new and have not been tested on real devices yet. If discovery or QR does not work,
> the IP address and pairing code always do.

- [Features](#features)
- [How to use](#how-to-use)
- [Download](#download)
- [System requirements](#system-requirements)
- [Installation guide](#installation-guide)
  - [Windows](#windows)
  - [Android](#android)
  - [iPhone and iPad](#iphone-and-ipad)
- [Build it yourself](#build-it-yourself)
- [FAQ](#faq)
- [Roadmap](#roadmap)
- [Third-party components](#third-party-components)

## Features

| Feature | Status |
|---|---|
| Send and receive between Windows, Android, and iOS | Available (test version) |
| AES-256-GCM encrypted connection with a pairing code | Available |
| Receiver approval, SHA-256 verification, never overwrites files | Available |
| Pick files and folders; photos and videos on Android and iOS | Available |
| Automatic device discovery on the local network (mDNS / Bonjour) | New, needs testing |
| QR pairing (webcam on Windows, camera on phones) | New, needs testing |
| **Adaptive Transfer Engine**: chunk size adapts to the network (64 KB to 2 MB) | New, all platforms |
| **Resume**: an interrupted transfer continues where it stopped | Available |
| **Integrity verification**: every file is checked with SHA-256 before it counts as received | Available |
| **Multi Device Transfer**: send to up to 8 devices at once | New, all platforms |
| **Transfer benchmark**: measure real speed to a receiver | New, all platforms |
| **Language**: Bahasa Indonesia and English, chosen on first launch and in Settings | New, all platforms |
| Transfer history, notifications, background transfers | Planned |

## How to use

1. Connect both devices to the same network:
   - **Wireless:** the same Wi-Fi, or a hotspot from one of the phones.
   - **Wired:** a LAN cable, or a USB cable with **USB tethering** (Android) / **Personal Hotspot** (iPhone). A data cable without tethering is not enough.
2. On the **receiver**, open **Receive → Start receiving**. A QR code, a pairing code, and IP addresses appear.
3. On the **sender**, open **Send**, choose files, then add one or more destinations:

   | Method | Steps |
   |---|---|
   | **Scan QR** (fastest) | Tap **Scan QR** and point the camera at the receiver's QR. Address and code are filled in. |
   | **Found devices** | Pick the receiver's name from the list, then type the code shown on its screen. |
   | **Manual** | Type the IP address and the code, then add it. |

   Add up to 8 destinations. Each needs its own code. Tap **Send**.
4. On each receiver, tap **Accept** (45 second timeout).

Files are saved to `Downloads\Warp` (Windows), `Download/Warp` (Android 10+), or the **Files → On My iPhone → Warp** folder (iOS).

**Speed test.** Tap **Speed test** next to a destination. Warp sends a 32 MiB test file named `warp-benchmark.bin`.
The receiver must accept it and the file is saved there. The result is shown in Mbit/s and counts from the moment data
starts flowing, not from the wait for approval.

**Language.** On first launch you choose Bahasa Indonesia or English. Change it any time in **Settings → Language**.
Some error messages produced by the transfer engine are still shown in Indonesian.

> [!NOTE]
> Scan the QR from inside Warp, not with the stock camera app. The QR contains the pairing code, so do not share it as a photo.

**Cannot connect?**
- Windows: when the Firewall asks, allow Warp on **Private** and **Public** networks.
- iPhone: **Settings → Privacy & Security → Local Network → Warp** must be on.
- A device missing from the list: the receiver must be in **Start receiving**. Some routers, hotspots, and guest Wi-Fi block discovery (mDNS, UDP 5353). Use Scan QR or the IP address.
- Camera does not open: allow camera access for Warp, or use another method.
- If there are several IP addresses, try them one by one. Guest Wi-Fi often blocks device-to-device traffic.
- Keep Warp open on phones during a transfer.
- Interrupted transfer: send again while the receiver is still open; it continues from the part already received.

Security details: [core/SECURITY.md](core/SECURITY.md).

## Download

Get the latest build from the **[Releases page](../../releases)**.

| File | Platform | Notes |
|---|---|---|
| `Warp-Windows-Setup.exe` | Windows | Installer with an uninstaller |
| `Warp-Windows-Portable.exe` | Windows | Run directly, no installation |
| `Warp-Android-debug.apk` | Android | Test build |
| `Warp-iOS-unsigned.ipa` | iOS | Unsigned, installed by sideloading |
| `SHA256SUMS.txt` | All | Checksums to confirm the download is intact |

### Check your download

On Windows, run this in Command Prompt and compare the result with `SHA256SUMS.txt`:

```bat
certutil -hashfile Warp-Windows-Setup.exe SHA256
```

## System requirements

| Platform | Minimum |
|---|---|
| **Windows** | Windows 10 or 11 64-bit, 4 GB RAM, Microsoft Edge WebView2 Runtime |
| **Android** | Android 8.0 (API 26) |
| **iOS** | iOS or iPadOS 17. Liquid Glass shows on version 26 and up |

## Installation guide

### Windows

**Installer**
1. Download `Warp-Windows-Setup.exe`.
2. Double-click it. It installs for the current user only, no administrator rights needed.
3. If SmartScreen warns you (the file has no code signature), make sure it came from this
   repository, then click **More info → Run anyway**.
4. Open **Warp** from the Start Menu.

To remove: **Settings → Apps → Installed apps → Warp → Uninstall**.

**Portable**
1. Download `Warp-Windows-Portable.exe` and save it anywhere.
2. Double-click to run.
3. If no window appears, install the [WebView2 Runtime](https://developer.microsoft.com/microsoft-edge/webview2/).
   Windows 11 usually has it already.

### Android

1. Download `Warp-Android-debug.apk` on the phone.
2. Open the file. If asked, allow **Install unknown apps** for the browser or file manager you used.
3. Tap **Install**, then **Open**.
4. Afterwards you can turn that permission off again.

> [!NOTE]
> The signing key of test builds changes with every build. Uninstall the old version before installing a new one.

### iPhone and iPad

The IPA is unsigned, so it cannot be installed directly. Use a sideloading tool such as
[AltStore](https://altstore.io) or [Sideloadly](https://sideloadly.io).

**Example with Sideloadly (needs a computer)**
1. Install Sideloadly on the computer and connect the iPhone with a cable. Tap **Trust** on the iPhone.
2. Download `Warp-iOS-unsigned.ipa` and drag it into the Sideloadly window.
3. Enter your Apple ID and click **Start**.
4. On the iPhone open **Settings → General → VPN & Device Management**, pick your Apple ID, tap **Trust**.
5. Turn on **Settings → Privacy & Security → Developer Mode**, then restart the iPhone.
6. Open **Warp**.

> [!NOTE]
> With a free Apple ID the app lasts 7 days and must be reinstalled. The number of sideloaded apps is also limited.

## Build it yourself

**All three platforms at once (GitHub Actions)**
1. Fork or upload this repository, including the `.github` folder.
2. Open the **Actions** tab, choose **Build dan Release**, click **Run workflow**.
3. The result appears under **Releases** as a pre-release. Platforms that fail to build are skipped.

**On your own machine**

| Platform | Requirements | Command |
|---|---|---|
| Windows | Rust (MSVC), Node 22, WebView2 | `cd app && npm install && npm run tauri build` |
| Android | JDK 17, Android SDK 35, Gradle 8.14.3 | `cd android && gradle :core:test :app:assembleDebug` |
| iOS | Mac, Xcode 26+, XcodeGen | `cd ios && xcodegen generate && open Warp.xcodeproj` |

Project layout: `core/` is the Rust transfer engine with the [protocol spec](core/PROTOCOL.md), `app/` is Windows,
`core-aes/` is the Windows encryption adapter, `android/` is Android, `ios/` is iOS. Progress is tracked in [point.md](point.md).

## FAQ

**Is Warp free?**
Yes. No membership, account, or ads.

**Are my files uploaded to the internet?**
No. Warp transfers directly on the local network.

**Does it need internet?**
No. Both devices only need to reach each other on a local network.

**Do I need a webcam on my PC?**
Only to scan a QR on the PC. Without one, pick the device from the list, type its address, or show the QR on the PC and scan it from your phone.

**Found a bug?**
Open an [issue](../../issues) or tell us on [Discord](https://discord.gg/xQJhRzS36D). Include the Warp version, device type, system version, and steps to reproduce it.

## Roadmap

- [x] Encryption and pairing code
- [x] Send and receive between Windows, Android, and iOS
- [x] Automatic discovery and QR (waiting for real-device tests)
- [x] Adaptive Transfer Engine, resume, verification, multi-device sending, benchmark, language
- [ ] Trusted device list
- [ ] Transfer history and notifications
- [ ] macOS
- [ ] Web

## Third-party components

Each component follows its own license.

- [Tauri](https://github.com/tauri-apps/tauri)
- [React](https://github.com/facebook/react)
- [React Icons](https://github.com/react-icons/react-icons) and [Lucide](https://lucide.dev)
- [Jetpack Compose and AndroidX](https://developer.android.com/jetpack)
- [XcodeGen](https://github.com/yonaskolb/XcodeGen)
- [aes-gcm (RustCrypto)](https://github.com/RustCrypto/AEADs)
- [mdns-sd](https://github.com/keepsimple1/mdns-sd)
- [node-qrcode](https://github.com/soldair/node-qrcode) and [jsQR](https://github.com/cozmo/jsQR)
- [ZXing](https://github.com/zxing/zxing) and [ZXing Android Embedded](https://github.com/journeyapps/zxing-android-embedded)

Only share files you have the right to share.

---

<p align="center">
  <b>Created by FindX Studios.</b>
</p>

<p align="center">
  <img src="assets/findx-studios.png" alt="FindX Studios" width="720">
</p>
