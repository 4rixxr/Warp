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
