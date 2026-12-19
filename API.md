# Notify Worker 1.4

[English](#english) · [Bahasa Indonesia](#bahasa-indonesia) · [Examples / Contoh](#json)

## English

Update the deployed Worker using this branch. Keep the existing D1 binding `DB`, database ID, project name and secrets. Existing devices can keep their webhook URLs. The Worker creates the additional tables automatically. Check **Settings → Trigger Events** for the five-minute Cron Trigger `*/5 * * * *` after deployment. If deploying through the dashboard editor, add it manually.

Use POST, `Content-Type: application/json` and `Authorization: Bearer WEBHOOK_TOKEN` for the sender routes below. Replace the placeholder with the actual sender secret. The device ID is the final UUID in its webhook URL.

- **One device** — `/api/webhook/{id}` accepts an ordinary notification. HTTP 202 indicates FCM acceptance. A server-side 5xx without a Retry-After header gets one retry after 1–1.5 seconds. Use a stable payload `id` for updates. Respect HTTP 429 and Retry-After in the sender.
- **Broadcast** — `/api/broadcast` accepts either a list of 1–16 device IDs or a topic with up to 16 subscribers on the same Worker. A 207 response lists individual failures. Retry only failed targets. Topic names are case sensitive and use letters, numbers, periods, underscores or hyphens, up to 48 characters.
- **Subscriptions** — On each phone choose Home → FCM, enter up to 16 comma-separated topics and save. Saving a blank list unsubscribes from all topics. Topics are routing labels. Only register trusted devices. Any registered device can subscribe to a known topic.
- **Heartbeat** — Send `/api/heartbeat/{id}` periodically from the monitored server. Each successful ping resets the deadline for that name (5–10,080 minutes). Start with a ping every five minutes and a 15-minute timeout. The next cron check after the deadline sends one alert. A new ping arms it again. A failed delivery can be retried after ten minutes. Up to eight overdue monitors are processed per run. Use the stop example before planned maintenance.
- **Device management** — Notify uses its private device key for POST `/api/topics/{id}` and `/api/rotate/{id}`. Rotate in the app only. If interrupted, retry from the same phone. The sender and registration tokens remain unchanged.

## Bahasa Indonesia

Perbarui Worker dari branch ini. Pertahankan binding D1 `DB`, ID database, nama proyek dan secret lama. URL webhook tetap sama. Worker membuat tabel tambahan secara otomatis. Setelah deploy, cek **Settings → Trigger Events** dan pastikan Cron Trigger `*/5 * * * *` aktif. Jika memakai editor dashboard, tambahkan jadwal ini secara manual.

Gunakan POST dengan `Content-Type: application/json` dan `Authorization: Bearer WEBHOOK_TOKEN` untuk pengiriman. Ganti WEBHOOK_TOKEN dengan nilai secret pengirim. ID perangkat adalah UUID terakhir pada URL webhook.

- **Satu perangkat** — Kirim notifikasi biasa ke `/api/webhook/{id}`. HTTP 202 berarti FCM menerima permintaan. Jika FCM memberi respons 5xx tanpa Retry-After, Worker mencoba sekali lagi setelah 1–1,5 detik. Gunakan `id` tetap untuk pembaruan. Pengirim perlu mengikuti batas HTTP 429 dan Retry-After.
- **Broadcast** — Kirim ke `/api/broadcast` dengan daftar 1–16 ID atau satu topik dengan maksimal 16 pelanggan pada Worker yang sama. Jika respons 207, ulangi hanya untuk perangkat yang gagal. Nama topik membedakan huruf besar dan kecil. Gunakan maksimal 48 karakter berupa huruf Latin, angka, titik, garis bawah atau tanda hubung.
- **Langganan** — Di setiap HP, buka Beranda → FCM, isi hingga 16 topik dipisahkan koma, lalu simpan. Simpan kolom kosong untuk berhenti berlangganan semua topik. Topik hanya untuk pengelompokan. Batasi pendaftaran ke perangkat tepercaya karena setiap perangkat terdaftar bisa mengikuti topik yang diketahui.
- **Heartbeat** — Server yang dipantau mengirim sinyal berkala ke `/api/heartbeat/{id}`. Setiap sinyal berhasil mengatur ulang tenggat sesuai nama (5–10.080 menit). Coba kirim tiap lima menit dengan tenggat 15 menit. Pemeriksaan cron setelah tenggat mengirim satu peringatan. Sinyal baru mengaktifkan kembali pemantauan. Jika pengiriman gagal, Worker dapat mencoba lagi setelah sepuluh menit. Maksimal delapan monitor lewat tenggat diproses tiap putaran. Pakai contoh stop saat pemeliharaan.
- **Kunci perangkat** — Notify menggunakan kunci privat perangkat untuk POST `/api/topics/{id}` dan `/api/rotate/{id}`. Ganti kunci melalui aplikasi. Jika terputus, ulangi dari HP yang sama. Token pengirim dan pendaftaran tetap sama.

## JSON

**POST /api/broadcast**

```json
{"devices":["DEVICE_UUID_1","DEVICE_UUID_2"],"payload":{"title":"Shop","message":"Payment received","receipt":true}}
```

```json
{"topic":"sales","payload":{"title":"Sales","message":"New order","group":"orders"}}
```

**POST /api/heartbeat/{id}**

```json
{"name":"payments","minutes":15}
```

```json
{"name":"payments","stop":true}
```
