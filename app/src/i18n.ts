export type Lang = "id" | "en";
export const LANGS: [Lang, string][] = [["id", "Bahasa Indonesia"], ["en", "English"]];

const en: Record<string, string> = {
  home: "Home", send: "Send", receive: "Receive", devices: "Devices", history: "History", settings: "Settings",
  tagline: "Share files directly between devices, over Wi-Fi or cable.",
  sendFile: "Send files", receiveFile: "Receive files", available: "Available devices", transfer: "Transfer",
  noTransfer: "No transfers in this session yet.",
  noDevice: "No receivers found yet. On the other device open Receive and Start receiving, or use QR.",
  devicesNote: "Lists devices on the same network that are in receive mode.",
  drop: "Drag files or folders into this window", pickFile: "Choose files", pickFolder: "Choose folder", clearAll: "Clear all",
  targets: "Destination devices", scanQr: "Scan QR", add: "Add", choose: "Choose", remove: "Remove", test: "Speed test",
  addrPlaceholder: "IP address, e.g. 192.168.1.5", codePlaceholder: "XXXX-XXXX-XXXX-XXXX", codeFor: "Code for",
  targetHint: "Up to 8 devices at once. Each device needs its own code, or add it by QR.", needCode: "needs code",
  sendBtn: "Send", sendTo: "Send to", devicesCount: "device(s)",
  startReceiving: "Start receiving", stopReceiving: "Stop receiving", refresh: "Refresh addresses",
  receiveHint: "The receiver makes a new code each time it starts.", scanHint: "Scan this QR from the sender, or type the code:",
  thisAddr: "This device's addresses", noNet: "No network. Connect Wi-Fi, LAN cable, or USB tethering.",
  savedIn: "Saved in", firewall: "If Windows Firewall asks, allow it for Private and Public networks.",
  accept: "Accept", reject: "Reject", cancel: "Cancel", connecting: "Connecting, waiting for receiver approval...", left: "left",
  historyEmpty: "History is empty", historyNote: "Completed transfers will be listed here.",
  appearance: "Appearance", system: "Follow system", light: "Light", dark: "Dark", language: "Language", about: "About",
  engine: "Transfer engine", engineNote: "Chunk size adapts to the network. Interrupted transfers resume where they stopped. Every file is checked with SHA-256 before it counts as received.",
  benchTitle: "Speed test result", benchNote: "The receiver must accept a 32 MiB test file named warp-benchmark.bin; it is saved on the receiver.",
  secure: "Local network, encrypted", ready: "Ready to receive", pickLang: "Choose your language", pickLangNote: "You can change it later in Settings.",
  loading: "Loading", close: "Close camera",
};
export const dict: Record<Lang, Record<string, string> | null> = { id: null, en };

const id: Record<string, string> = {
  home: "Beranda", send: "Kirim", receive: "Terima", devices: "Perangkat", history: "Riwayat", settings: "Pengaturan",
  tagline: "Berbagi file langsung antarperangkat, lewat Wi-Fi atau kabel.",
  sendFile: "Kirim file", receiveFile: "Terima file", available: "Perangkat tersedia", transfer: "Transfer",
  noTransfer: "Belum ada transfer pada sesi ini.",
  noDevice: "Belum ada penerima ditemukan. Di perangkat lain buka Terima lalu Mulai menerima, atau gunakan QR.",
  devicesNote: "Daftar berisi perangkat di jaringan yang sama yang sedang dalam mode terima.",
  drop: "Tarik file atau folder ke jendela ini", pickFile: "Pilih file", pickFolder: "Pilih folder", clearAll: "Hapus semua",
  targets: "Perangkat tujuan", scanQr: "Scan QR", add: "Tambah", choose: "Pilih", remove: "Hapus", test: "Uji kecepatan",
  addrPlaceholder: "Alamat IP, mis. 192.168.1.5", codePlaceholder: "XXXX-XXXX-XXXX-XXXX", codeFor: "Kode untuk",
  targetHint: "Hingga 8 perangkat sekaligus. Tiap perangkat butuh kodenya sendiri, atau tambahkan lewat QR.", needCode: "butuh kode",
  sendBtn: "Kirim", sendTo: "Kirim ke", devicesCount: "perangkat",
  startReceiving: "Mulai menerima", stopReceiving: "Berhenti menerima", refresh: "Segarkan alamat",
  receiveHint: "Penerima membuat kode baru setiap kali mulai.", scanHint: "Scan QR ini dari perangkat pengirim, atau ketik kodenya:",
  thisAddr: "Alamat perangkat ini", noNet: "Tidak ada jaringan. Sambungkan Wi-Fi, kabel LAN, atau USB tethering.",
  savedIn: "Disimpan di", firewall: "Jika Windows Firewall bertanya, izinkan untuk jaringan Private dan Public.",
  accept: "Terima", reject: "Tolak", cancel: "Batalkan", connecting: "Menghubungkan, menunggu persetujuan penerima...", left: "sisa",
  historyEmpty: "Riwayat kosong", historyNote: "Transfer yang sudah dilakukan akan tercatat di sini.",
  appearance: "Tampilan", system: "Ikuti sistem", light: "Terang", dark: "Gelap", language: "Bahasa", about: "Tentang",
  engine: "Mesin transfer", engineNote: "Ukuran potongan menyesuaikan jaringan. Transfer yang terputus dilanjutkan dari bagian terakhir. Setiap file diperiksa SHA-256 sebelum dianggap diterima.",
  benchTitle: "Hasil uji kecepatan", benchNote: "Penerima harus menyetujui file uji 32 MiB bernama warp-benchmark.bin; file itu tersimpan di penerima.",
  secure: "Jaringan lokal, terenkripsi", ready: "Siap menerima", pickLang: "Pilih bahasa Anda", pickLangNote: "Bisa diubah nanti di Pengaturan.",
  loading: "Memuat", close: "Tutup kamera",
};
dict.id = id;

export const readLang = (): Lang | null => { try { const v = localStorage.getItem("warp.lang"); return v === "id" || v === "en" ? v : null; } catch { return null; } };
export const saveLang = (l: Lang) => { try { localStorage.setItem("warp.lang", l); } catch { /* penyimpanan tidak tersedia */ } };
export const translator = (lang: Lang) => (key: string) => dict[lang]?.[key] ?? id[key] ?? key;
