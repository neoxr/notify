# Notify Worker 1.5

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

## 1.5 · Administration & encryption

Set a new **ADMIN_TOKEN** secret (at least 32 random characters, different from all other secrets). Keep it on the administrator's phone. In Notify open Home → FCM → Worker administration, verify the HTTPS origin, enter the secret and load the dashboard. Close the session after use. D1 tables are created on first use. The original registration and sender tokens continue working. Rotate REGISTER_TOKEN if a revoked device knew the shared token.

POST JSON to `/api/admin` with `Authorization: Bearer ADMIN_TOKEN`. Never embed this secret in an APK or QR.

- `{"action":"list"}` returns up to 100 recently updated devices, 100 active grants, 50 recent delivery statuses and optional usage. The Worker retains at most 500 delivery entries and lists at most seven days. Only device ID, HTTP status and time are logged for delivery attempts. A 202 means FCM accepted the message. Use receipts to check arrival.
- `{"action":"issue","scope":"send","device":"DEVICE_UUID","name":"Billing","minutes":1440}` returns a token once. Use it in place of WEBHOOK_TOKEN for one device. Omit device for all devices. The receipts scope allows reading delivery receipts. Neither scope authorizes broadcast. Maximum lifetime is 525600 minutes.
- `{"action":"issue","scope":"pair","name":"Phone"}` creates a single-use registration token valid for five minutes. The app generates the QR. On the other phone import google-services.json for the same Firebase project, scan the QR, verify the origin and connect. A failed registration may need a fresh QR.
- `{"action":"revoke","id":"KEY_UUID"}` invalidates a grant. `{"action":"disconnect","id":"DEVICE_UUID"}` removes a device and its scoped grants.
- Optional Cloudflare usage needs CF_ACCOUNT_ID, CF_DATABASE_ID, CF_SCRIPT_NAME and a **CF_ANALYTICS_TOKEN** secret with read-only account analytics permission. Totals are for the UTC day, subject to availability and reporting delay. They do not represent a bill or remaining account-wide allowance.

For end-to-end encryption, generate a separate random 32-byte Base64 key on the trusted sender. Save it in Notify → Security & privacy → Secure delivery and in the sender's NOTIFY_KEY environment variable. Enable Require encryption after testing. Keep an offline backup. Never upload the key to Firebase or the Worker. The sender helper runs on Node.js 20+.

```sh
node -e "console.log(require('node:crypto').randomBytes(32).toString('base64'))"
# Store the output securely before sending
echo '{"title":"Private","message":"Hello"}' | node encrypt.mjs | curl -X POST "$WEBHOOK_URL" -H "Authorization: Bearer $SEND_TOKEN" -H "Content-Type: application/json" --data-binary @-
```

The envelope uses AES-256-GCM with a fresh 12-byte nonce, AAD Notify/v1 and a 16-byte tag appended to the ciphertext. Size limits apply after wrapping. Device IDs, times, outer receipt requests and traffic size remain visible. The receiver stores decrypted content in its encrypted local history. Protect exports, notification previews, remote images, callback values and clipboard separately. Encryption does not prevent replay.

## 1.5 · Administrasi dan enkripsi

Simpan secret **ADMIN_TOKEN** acak minimal 32 karakter yang berbeda dari semua secret lain. Buka Beranda → FCM → Administrasi Worker, periksa domain HTTPS lalu muat dasbor. Tutup sesi setelah selesai. Tabel D1 dibuat otomatis. Token lama tetap berlaku. Ganti REGISTER_TOKEN jika perangkat yang dicabut mengetahui token bersama.

- Contoh JSON di atas memakai POST ke `/api/admin` dengan Bearer ADMIN_TOKEN. Aksi list menampilkan sesi, kunci, dan maksimal 50 status pengiriman dalam tujuh hari. Log terbatas pada ID perangkat, waktu, dan status HTTP. Status 202 berarti FCM menerima permintaan.
- Pilih send untuk mengirim atau receipts untuk membaca tanda terima. Batasi kunci ke satu ID dan tentukan masa berlaku dalam menit. Gunakan revoke untuk mencabut kunci dan disconnect untuk menghapus sesi.
- Pilih pair untuk membuat QR sekali pakai selama lima menit. Impor google-services.json dari proyek yang sama di HP tujuan lalu pindai QR, cek domain dan sambungkan. Buat QR baru jika pendaftaran gagal.
- Untuk statistik harian UTC, isi CF_ACCOUNT_ID, CF_DATABASE_ID, CF_SCRIPT_NAME dan secret CF_ANALYTICS_TOKEN dengan izin baca analitik akun. Data bisa terlambat dan tidak menunjukkan sisa kuota seluruh akun.
- Buat kunci Base64 acak 32 byte di pengirim tepercaya dengan perintah Node.js di atas. Simpan sebagai NOTIFY_KEY di pengirim dan masukkan di Keamanan dan privasi → Pengiriman aman. Uji dulu, lalu aktifkan Wajib terenkripsi. Simpan cadangan privat di luar HP. Jangan kirim kunci ke Worker atau Firebase. ID, waktu, ukuran pesan dan permintaan tanda terima di luar amplop tetap terlihat. Lindungi juga hasil ekspor, gambar, clipboard, dan callback. Pesan terenkripsi tetap dapat dikirim ulang.

## 1.5.1 · Linked phones / HP tertaut

[Pairing instructions](https://github.com/neoxr/notify/blob/master/docs/SHARING.md#english) · [Panduan pairing](https://github.com/neoxr/notify/blob/master/docs/SHARING.md#bahasa-indonesia)

Keep the active D1 binding and existing secrets. GET /health reports sharing support. Notify manages invitations through POST /api/share. The primary phone uses its own device credential for invite, list, cancel and remove. Preview and join use the same single-use 6-character code in Notify 1.6 (8 for legacy 1.5.1 clients). Together they allow up to 12 requests per IP per minute. Only a successful claim consumes the code. New direct webhook messages are copied to up to eight linked phones. The primary response status is preserved. The linked field reports total and accepted copies. FCM acceptance does not guarantee display on the phone.

Pertahankan binding D1 aktif dan secret yang sudah ada. Cek dukungan sharing melalui GET /health. Aplikasi mengelola undangan lewat POST /api/share. HP utama memakai kunci perangkat sendiri. Kode 6 karakter di Notify 1.6 (8 untuk klien lama 1.5.1) berlaku sekali selama lima menit. Batas pemeriksaan dan penautan adalah 12 permintaan per IP per menit. Pesan webhook langsung diteruskan ke maksimal delapan HP tambahan. Status HTTP mengikuti hasil HP utama. Kolom linked melaporkan jumlah HP tambahan dan jumlah pengiriman yang diterima FCM.
