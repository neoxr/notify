## English

Install over v1.4.2. See the [feature guide](https://github.com/neoxr/notify/blob/master/docs/FEATURES-1.5.md#english) and [Worker setup](https://github.com/neoxr/notify/blob/worker/fcm/API.md).

- Statistics now separates delivered, failed and duplicate counts by source. Home shows a live 15-minute chart. Test Workers uses one spinner and shows latency.
- Add category channels, profiles, source templates, rich text, critical reminders and trusted webhook buttons. Open History for the request inspector and timeline. Developer tools highlights invalid JSON by line.
- Lock immediately from Home after configuring app lock. Follow system language or select English or Indonesian.
- Optional AES-256-GCM messages require a shared sender key. Store that key separately from backups. Update the Worker and set a unique ADMIN_TOKEN for one-time pairing, expiring keys, device sessions and logs. Cloudflare usage requires additional analytics credentials.

## Bahasa Indonesia

Pasang langsung di atas v1.4.2. Baca [panduan fitur](https://github.com/neoxr/notify/blob/master/docs/FEATURES-1.5.md#bahasa-indonesia) dan [pengaturan Worker](https://github.com/neoxr/notify/blob/worker/fcm/API.md).

- Statistik memisahkan jumlah terkirim, gagal dan duplikat per sumber. Beranda menampilkan grafik 15 menit. Uji Worker hanya memakai spinner tombol dan menampilkan latensi.
- Atur kanal kategori, profil, templat per sumber, teks berformat, pengingat kritis dan tombol webhook tepercaya. Buka Riwayat untuk linimasa dan detail permintaan. Alat Pengembang menunjukkan baris JSON yang salah.
- Kunci langsung dari Beranda setelah mengaktifkan kunci aplikasi. Pilih bahasa sistem, Inggris, atau Indonesia.
- Enkripsi AES-256-GCM opsional memerlukan kunci bersama dengan pengirim. Simpan kunci terpisah dari cadangan. Perbarui Worker dan atur ADMIN_TOKEN unik untuk QR sekali pakai, kunci berjangka, sesi dan log. Penggunaan Cloudflare memerlukan akses analitik tambahan.
