# Protokol Transfer Warp v1
Frame: `tipe u8 | panjang u32 BE | isi` (maks 8 MiB). Wajib berjalan di dalam TLS.

| Tipe | Nama | Isi |
|---|---|---|
|1|OFFER|`"WARP"`, versi u16, jumlah u32, lalu per file: panjang jalur u16, jalur UTF-8 (`/`), ukuran u64, mtime ns u64|
|2/3|ACCEPT / REJECT|kosong|
|4|BEGIN|indeks file u64|
|5|RESUME|offset u64|
|6|DATA|potongan file (256 KiB)|
|7|END|SHA-256 seluruh file|
|8/9|OK / BAD|hasil verifikasi|
|10|CANCEL|kosong|
|11|DONE|kosong|
|12|PING|kosong; dikirim pengirim tiap 5 detik saat dijeda|
