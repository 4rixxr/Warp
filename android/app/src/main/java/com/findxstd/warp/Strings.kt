package com.findxstd.warp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Bahasa aplikasi. Teks sumber berbahasa Indonesia; terjemahan Inggris ada di tabel `en`. */
object Lang {
    var current by mutableStateOf("id")
    val options = listOf("id" to "Bahasa Indonesia", "en" to "English")
}

fun tr(text: String): String = if (Lang.current == "en") en[text] ?: text else text

private val en = mapOf(
    "Beranda" to "Home", "Kirim" to "Send", "Terima" to "Receive", "Riwayat" to "History", "Pengaturan" to "Settings",
    "Berbagi file langsung antarperangkat." to "Share files directly between devices.",
    "Perangkat tersedia" to "Available devices", "Belum ada perangkat" to "No devices yet",
    "Di perangkat lain buka Terima lalu Mulai menerima, atau scan QR-nya di halaman Kirim." to "On the other device open Receive, tap Start receiving, or scan its QR on the Send page.",
    "Folder" to "Folder", "Media" to "Media", "File" to "File", "Belum ada file" to "No files yet",
    "Pilih file, folder, foto, atau video." to "Choose files, folders, photos, or videos.",
    "Hapus semua" to "Clear all", "Ukuran tidak diketahui" to "Unknown size",
    "Tidak ada aplikasi untuk pratinjau." to "No app available for preview.",
    "Scan QR" to "Scan QR", "Arahkan ke QR di layar penerima" to "Point at the QR on the receiver's screen",
    "Alamat IP penerima" to "Receiver IP address", "Kode pairing" to "Pairing code",
    "Tambah tujuan" to "Add destination", "Perangkat tujuan" to "Destination devices",
    "Hingga 8 perangkat sekaligus. Tiap perangkat butuh kodenya sendiri." to "Up to 8 devices at once. Each device needs its own code.",
    "Kirim ke" to "Send to", "perangkat" to "device(s)", "Uji kecepatan" to "Speed test", "Hapus" to "Remove",
    "Hasil uji kecepatan" to "Speed test result",
    "Penerima akan diminta menyetujui file uji 32 MiB bernama warp-benchmark.bin." to "The receiver will be asked to accept a 32 MiB test file named warp-benchmark.bin.",
    "Batalkan" to "Cancel", "Menunggu..." to "Waiting...", "dtk" to "s",
    "Penerima membuat kode baru setiap kali mulai. Biarkan aplikasi tetap terbuka." to "The receiver makes a new code each time. Keep the app open.",
    "Mulai menerima" to "Start receiving", "Berhenti menerima" to "Stop receiving",
    "Scan QR ini dari perangkat pengirim, atau ketik kodenya:" to "Scan this QR from the sender, or type the code:",
    "Alamat perangkat ini" to "This device's addresses", "Segarkan alamat" to "Refresh addresses",
    "Tidak ada jaringan. Sambungkan Wi-Fi atau aktifkan USB tethering." to "No network. Connect Wi-Fi or enable USB tethering.",
    "Terima file?" to "Accept files?", "Tolak" to "Reject", "Dari" to "From",
    "Riwayat kosong" to "History is empty", "Transfer yang sudah dilakukan akan tercatat di sini." to "Completed transfers will be listed here.",
    "Tampilan" to "Appearance", "Sistem" to "System", "Terang" to "Light", "Gelap" to "Dark", "Bahasa" to "Language", "Tentang" to "About",
    "Mesin transfer" to "Transfer engine",
    "Ukuran potongan menyesuaikan jaringan. Transfer terputus dilanjutkan dari bagian terakhir. Setiap file diperiksa SHA-256 sebelum dianggap diterima." to
        "Chunk size adapts to the network. Interrupted transfers resume where they stopped. Every file is checked with SHA-256 before it counts as received.",
    "Pilih bahasa Anda" to "Choose your language", "Bisa diubah nanti di Pengaturan." to "You can change it later in Settings.",
    "Terkirim dan terverifikasi." to "Sent and verified.",
    "Kode harus 16 karakter seperti di layar penerima." to "The code must be 16 characters, as shown on the receiver.",
    "Masih ada transfer berjalan." to "A transfer is still running.", "Transfer dibatalkan." to "Transfer cancelled.",
    "QR itu bukan kode pairing Warp." to "That QR is not a Warp pairing code.", "QR pairing" to "QR pairing",
)
