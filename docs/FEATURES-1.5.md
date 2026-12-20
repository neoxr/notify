# Notify 1.5

[English](#english) · [Bahasa Indonesia](#bahasa-indonesia)

## English

### Alerts

In Settings, open delivery options. Work uses normal priority with no default vibration, Personal uses high priority, Server uses maximum priority and Silent mutes sound, vibration and speech. Quiet hours still apply. Android channel settings can override the app.

Use the first matching rule to assign a category its own channel. Set the desired local notification sound first. Enter a category such as billing, an optional source substring, colour, priority and vibration pattern in milliseconds. Use false for no vibration. Set title and body templates such as **Invoice {{id}}** and **{{message}}**. A blank template inherits the global setting. Re-select local audio after moving to a new phone.

Enable critical reminders to repeat an unread critical alert roughly every 15 minutes using WorkManager. Android power saving may delay reminders. Reading or removing the entry stops repeats. This is not an emergency service.

Rich text supports **bold**, _italic_, inline code and HTTPS links. Enable notification actions to open the first link using a button. To send button responses, also set a trusted HTTPS callback under Security & privacy → Secure delivery. Protect that URL like a secret. Allow only trusted senders and validate every action server-side. A webhook button sends a POST containing id, action and notification. Deduplicate on notification and require a separate confirmation for sensitive operations. The sender cannot set the callback destination.

### Monitor and manage

- Home shows activity from the last 15 minutes of retained history. Tap Lock now to lock immediately after configuring an app lock. The widget shows today's delivered, failed and duplicate counts. Latest-title preview is optional.
- Expand a History item for its timeline and inspector. FCM send time is estimated from sender timestamps. LAN request headers are optional and filtered. Swipe to show actions. Use Filter for CSV/JSON export. These files are unencrypted.
- Developer tools checks payload syntax and shows the error line. Test Workers measures the full FCM token refresh request. The timestamp is the last successful test.
- Home → FCM → Worker administration manages QR pairing, scoped keys, usage, device sessions and recent delivery logs. See the [Worker guide](https://github.com/neoxr/notify/blob/worker/fcm/API.md) for setup, optional analytics, and sender-side encryption.
- Security & privacy → Secure delivery stores the shared key and callback separately from backups. Require encryption applies to incoming LAN and FCM messages. Reconfigure it on each phone. A trusted sender must wrap the payload before transmission.

## Bahasa Indonesia

### Notifikasi

Di pengaturan pengiriman, Work memakai prioritas normal tanpa getaran bawaan, Personal tinggi, Server maksimum dan Silent membisukan suara, getaran serta TTS. Jam senyap tetap berlaku. Pengaturan kanal Android bisa mengubah hasilnya.

Aturan pertama yang cocok menentukan kanal. Pilih suara lokal terlebih dahulu. Isi kategori seperti billing, sebagian nama sumber bila perlu, warna, prioritas, dan pola getaran dalam milidetik. Isi false untuk mematikan getaran. Templat judul dan isi bisa memakai **Tagihan {{id}}** dan **{{message}}**. Kolom kosong mengikuti pengaturan umum. Pilih ulang audio saat pindah HP.

Aktifkan pengingat kritis untuk mengulang pesan kritis yang belum dibaca sekitar tiap 15 menit. Penghemat baterai Android bisa menundanya. Baca atau hapus pesan untuk menghentikannya. Jangan mengandalkannya untuk kondisi darurat.

Teks berformat mendukung tebal, miring, kode dan tautan HTTPS. Aktifkan tombol aksi untuk membuka tautan pertama. Untuk respons webhook, isi tujuan HTTPS tepercaya di Keamanan dan privasi → Pengiriman aman. Jaga kerahasiaan URL dan batasi pengirim. Tombol mengirim POST berisi id, action dan notification. Periksa aksi dan cegah duplikat di server menggunakan notification. Minta konfirmasi terpisah untuk tindakan sensitif. Pengirim tidak bisa menentukan alamat callback.

### Pemantauan

- Beranda menampilkan aktivitas 15 menit terakhir dari riwayat yang tersimpan. Setelah mengatur kunci aplikasi, ketuk Kunci sekarang untuk mengunci seketika. Widget menampilkan jumlah terkirim, gagal dan duplikat hari ini.
- Buka entri riwayat untuk melihat linimasa dan isi permintaan. Waktu kirim FCM merupakan perkiraan. Header LAN bersifat opsional dan disaring. Geser untuk aksi cepat. Ekspor JSON/CSV di Filter tidak terenkripsi.
- Alat Pengembang memeriksa sintaks JSON dan menampilkan nomor baris kesalahan. Uji Worker mengukur durasi pembaruan token FCM dan menampilkan waktu tes terakhir yang berhasil.
- Beranda → FCM → Administrasi Worker mengelola QR, kunci, statistik penggunaan, sesi perangkat dan log. Baca [panduan Worker](https://github.com/neoxr/notify/blob/worker/fcm/API.md) untuk konfigurasi, analitik opsional serta enkripsi di pengirim.
- Kunci bersama dan URL callback tersimpan di luar cadangan. Wajib terenkripsi berlaku pada pesan LAN dan FCM yang masuk. Konfigurasikan di setiap HP dan enkripsi pesan di sisi pengirim.

### Example / Contoh

```json
{
  "id": "invoice-17",
  "title": "Billing",
  "category": "billing",
  "message": "**Review** _invoice_ `17` https://example.org/invoices/17",
  "critical": true,
  "actions": [
    {"type":"webhook","label":"Approve","value":"approve"},
    {"type":"webhook","label":"Reject","value":"reject"},
    {"type":"webhook","label":"Retry","value":"retry"}
  ]
}
```
