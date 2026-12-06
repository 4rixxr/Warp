# Saluran Terenkripsi Warp "WSE1"
Protokol transfer (PROTOCOL.md) berjalan di dalam saluran ini. Port bawaan TCP 47800.

1. Penerima membuat rahasia acak 10 byte (80 bit) tiap sesi "Mulai menerima", ditampilkan sebagai
   kode 16 karakter (alfabet `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`).
2. Pengirim -> `"WSE1"` + 32 byte acak. Penerima -> 32 byte acak.
3. `prk = HMAC-SHA256(salt = acakPengirim || acakPenerima, rahasia)`;
   `kunci = HMAC-SHA256(prk, "warp c2s" | "warp s2c" || 0x01)`.
4. Rekaman: panjang u32 BE (termasuk tag 16) + AES-256-GCM. Nonce = 4 byte nol + pencacah u64 BE per arah. AAD = 4 byte panjang.
5. Rekaman pertama: pengirim `client`, penerima `server`. Gagal dibuka = kode salah; tidak ada data lain yang diproses.

Batasan yang diketahui: tanpa forward secrecy (siapa pun yang mendapat kode DAN rekaman lalu lintas sesi itu
bisa membacanya); belum ada daftar perangkat tepercaya; belum diaudit pihak luar.

## Pencarian perangkat dan QR
- mDNS `_warp._tcp` diumumkan hanya selama mode terima. Isinya nama perangkat, alamat, port, dan jenis sistem. Kode tidak ikut.
- Daftar perangkat bisa dipalsukan oleh siapa pun di jaringan yang sama. Perangkat palsu tidak mengetahui kode,
  sehingga jabat tangan gagal sebelum ada data file yang dikirim.
- QR memuat kode pairing: `warp://pair?v=1&c=KODE&p=PORT&h=ip,ip`. Siapa pun yang melihat QR itu bisa mengirim
  permintaan; penerima tetap harus menyetujui. Hanya alamat jaringan lokal yang diterima dari QR.
- Port: TCP 47800 hanya terbuka selama mode terima. UDP 5353 dipakai untuk mencari perangkat selama aplikasi berjalan.

## Mesin adaptif dan multi perangkat
- Ukuran potongan hanya mengubah isi frame DATA (maks 2 MiB, batas frame tetap 8 MiB); verifikasi SHA-256 dan enkripsi tidak berubah.
- Multi perangkat membuka satu koneksi terenkripsi per penerima dengan kode masing-masing. Kode satu penerima tidak dipakai untuk penerima lain.
- Uji kecepatan memakai persetujuan penerima yang sama; tidak ada penerimaan otomatis.
