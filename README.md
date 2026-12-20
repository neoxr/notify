# Notify FCM Worker

[English](#english) · [Bahasa Indonesia](#bahasa-indonesia) · [Android](https://github.com/neoxr/notify/tree/master)

## English

[Broadcast, topics, heartbeat and key rotation](API.md#english)

This branch contains the Cloudflare Worker for Notify. A sender posts JSON to a device webhook. The Worker finds the device in D1 and sends a high-priority data message through Firebase Cloud Messaging HTTP v1.

**[Set up Firebase, D1, the Worker and Android](SETUP.md#english)**

This deployment uses its configured D1 binding. For a fork, set the database name and ID to match your own D1 instance. The Worker reads the Firebase project ID from the service account. Store the full service account JSON in `FIREBASE_SERVICE_ACCOUNT`. Use different random secrets for registration and sending. Anyone with the sending secret can send to any known device ID in this deployment.

| Endpoint | Bearer credential | Success |
| --- | --- | --- |
| POST /api/register | REGISTER_TOKEN | 204 |
| POST /api/webhook/{id} | WEBHOOK_TOKEN | 202 |
| PUT /api/device/{id} | Device key | 204 |
| DELETE /api/device/{id} | Device key | 204 |

Android manages registration, token refresh and disconnection. Send a JSON object with `title` and `message`. The Worker limits the encoded FCM data to 4,000 bytes including metadata. HTTP 202 means FCM accepted the request. Check History on the device to confirm delivery.

Run `node worker.test.mjs` with Node.js 24. The tests use in-memory SQLite and simulated Google responses. They require no cloud account.

## Bahasa Indonesia

[Broadcast, topik, heartbeat dan rotasi kunci](API.md#bahasa-indonesia)

Branch ini berisi Cloudflare Worker untuk Notify. Pengirim mengirim JSON ke webhook perangkat. Worker mencari perangkat di D1 lalu mengirim pesan data berprioritas tinggi lewat Firebase Cloud Messaging HTTP v1.

**[Siapkan Firebase, D1, Worker dan Android](SETUP.md#bahasa-indonesia)**

Deployment ini memakai konfigurasi D1 yang sudah disetel. Untuk fork, sesuaikan nama dan ID database dengan D1 sendiri. Worker membaca ID proyek Firebase dari akun layanan. Simpan seluruh JSON akun layanan di `FIREBASE_SERVICE_ACCOUNT`. Gunakan dua token acak yang berbeda untuk pendaftaran dan pengiriman. Pemegang token pengirim bisa mengirim ke semua ID perangkat yang diketahuinya pada Worker ini.

| Endpoint | Kredensial Bearer | Berhasil |
| --- | --- | --- |
| POST /api/register | REGISTER_TOKEN | 204 |
| POST /api/webhook/{id} | WEBHOOK_TOKEN | 202 |
| PUT /api/device/{id} | Kunci perangkat | 204 |
| DELETE /api/device/{id} | Kunci perangkat | 204 |

Aplikasi Android menangani pendaftaran, pembaruan token dan pemutusan koneksi. Kirim objek JSON berisi `title` dan `message`. Batas data FCM setelah dikemas adalah 4.000 byte termasuk metadata. HTTP 202 berarti FCM menerima permintaan. Cek Riwayat di ponsel untuk memastikan pesan sampai.

Jalankan `node worker.test.mjs` dengan Node.js 24. Tes menggunakan SQLite di memori dan simulasi respons Google sehingga bisa dijalankan tanpa akun cloud.

## Notify 1.3

Optional Worker variables: `ALLOWED_IPS` (comma-separated exact sender IPs) and `REQUESTS_PER_MINUTE` (positive integer per device). Tables for these features are created on first use. Use a separate D1 database per Worker. GET /health returns availability without credentials.

Enable receipts on Android and include `"receipt":true` in the webhook. Save the returned `event` UUID. GET `/api/receipt/{device}/{event}` with the same WEBHOOK_TOKEN bearer credential returns received/opened Unix milliseconds or null. These are device reports, not proof that a human read a message. Records are available for seven days. No polling is required by Notify.

## Bahasa Indonesia

[Broadcast, topik, heartbeat dan rotasi kunci](API.md#bahasa-indonesia)

Variabel opsional `ALLOWED_IPS` berisi IP pengirim dipisahkan koma dan `REQUESTS_PER_MINUTE` membatasi kiriman per perangkat. Gunakan D1 terpisah untuk setiap Worker. Aktifkan laporan penerimaan di Android dan kirim `"receipt":true`. Gunakan nilai `event` dari respons untuk GET `/api/receipt/{device}/{event}` dengan Bearer WEBHOOK_TOKEN. Waktu diterima dan dibuka dilaporkan perangkat dalam milidetik Unix, atau null bila belum dilaporkan. Laporan tersedia tujuh hari.

### Notify 1.5

[Manage devices, issue expiring tokens, pair by QR and encrypt messages](API.md#15--administration--encryption) · [Kelola perangkat, token, QR dan enkripsi](API.md#15--administrasi-dan-enkripsi)
