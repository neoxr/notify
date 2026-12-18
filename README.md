# Notify FCM Worker

[English](#english) · [Bahasa Indonesia](#bahasa-indonesia) · [Android](https://github.com/neoxr/notify/tree/master)

## English

This branch contains the Cloudflare Worker for Notify. A sender posts JSON to a device webhook. The Worker finds the device in D1 and sends a high-priority data message through Firebase Cloud Messaging HTTP v1.

**[Set up Firebase, D1, the Worker and Android](SETUP.md#english)**

The template leaves `database_id` empty. The Worker reads the Firebase project ID from the service account. Store the full service account JSON in `FIREBASE_SERVICE_ACCOUNT`. Use different random secrets for registration and sending. Anyone with the sending secret can send to any known device ID in this deployment.

| Endpoint | Bearer credential | Success |
| --- | --- | --- |
| POST /api/register | REGISTER_TOKEN | 204 |
| POST /api/webhook/{id} | WEBHOOK_TOKEN | 202 |
| PUT /api/device/{id} | Device key | 204 |
| DELETE /api/device/{id} | Device key | 204 |

Android manages registration, token refresh and disconnection. Send a JSON object with `title` and `message`. The Worker limits the encoded FCM data to 4,000 bytes including metadata. HTTP 202 means FCM accepted the request. Check History on the device to confirm delivery.

Run `node worker.test.mjs` with Node.js 24. The tests use in-memory SQLite and simulated Google responses. They require no cloud account.

## Bahasa Indonesia

Branch ini berisi Cloudflare Worker untuk Notify. Pengirim mengirim JSON ke webhook perangkat. Worker mencari perangkat di D1 lalu mengirim pesan data berprioritas tinggi lewat Firebase Cloud Messaging HTTP v1.

**[Siapkan Firebase, D1, Worker dan Android](SETUP.md#bahasa-indonesia)**

Nilai `database_id` pada templat dikosongkan. Worker membaca ID proyek Firebase dari akun layanan. Simpan seluruh JSON akun layanan di `FIREBASE_SERVICE_ACCOUNT`. Gunakan dua token acak yang berbeda untuk pendaftaran dan pengiriman. Pemegang token pengirim bisa mengirim ke semua ID perangkat yang diketahuinya pada Worker ini.

| Endpoint | Kredensial Bearer | Berhasil |
| --- | --- | --- |
| POST /api/register | REGISTER_TOKEN | 204 |
| POST /api/webhook/{id} | WEBHOOK_TOKEN | 202 |
| PUT /api/device/{id} | Kunci perangkat | 204 |
| DELETE /api/device/{id} | Kunci perangkat | 204 |

Aplikasi Android menangani pendaftaran, pembaruan token dan pemutusan koneksi. Kirim objek JSON berisi `title` dan `message`. Batas data FCM setelah dikemas adalah 4.000 byte termasuk metadata. HTTP 202 berarti FCM menerima permintaan. Cek Riwayat di ponsel untuk memastikan pesan sampai.

Jalankan `node worker.test.mjs` dengan Node.js 24. Tes menggunakan SQLite di memori dan simulasi respons Google sehingga bisa dijalankan tanpa akun cloud.
