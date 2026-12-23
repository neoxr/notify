# Notify Chat · Node.js

[Indonesia](#indonesia) · [Android](https://github.com/neoxr/notify/releases/latest) · [Cloudflare version](https://github.com/neoxr/notify/tree/worker/cloud-chat)

Self-host one persistent Chat room with Node.js 24+, built from [neoxr/open-api](https://github.com/neoxr/open-api/tree/a8f54bb) (MIT). The entry point, router, middleware and PM2 configuration follow Open-API. Native HTTP and ws replace Webly and Socket.IO to stream binary uploads and use the same WebSocket protocol as the Worker. SQLite stores room state. The owner connects Google Drive for shared files. No R2 or Cloudflare account required.

## Setup

1. Enable Google Drive API in Google Cloud. Configure OAuth consent, add the owner as a test user if in testing, create a Web application OAuth client and register the exact redirect URI https://chat.example.com/oauth/callback using your domain.
2. Clone this branch and configure the server.

```sh
git clone -b worker/cloud-chat-node --single-branch https://github.com/neoxr/notify.git notify-chat
cd notify-chat
npm ci
cp .env.example .env
chmod 600 .env
```

3. Fill in PUBLIC_ORIGIN (HTTPS origin without trailing slash), OWNER_EMAIL, GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET. Keep secrets and data/ private. Start with `npm start` or `pm2 start pm2.config.cjs`. Run one process only, with persistent storage. Protect data/chat.sqlite and its backups like credentials.
4. Reverse proxy HTTPS and WebSocket upgrades to 127.0.0.1:3000. Preserve Origin and Authorization. Allow at least 1 MiB requests and 60 second read timeouts. Disable access logging for OAuth and ticket URLs. Set TRUST_PROXY=1 only if the proxy overwrites X-Real-IP with the verified remote address. Otherwise IP bans and IP rate limits share the proxy address.
5. Open the site, enter a name and connect Google Drive. From the menu create an invitation. Guests can open the invite or use Chat → Cloud in Notify with the domain and six-character code. Use a new invite per device.

Test with `npm test` and `CHROME_PATH=/usr/bin/chromium npm run test:browser`. Tests use a simulated Google account and Drive.

## Indonesia

Gunakan Node.js 24 atau lebih baru. Aktifkan Google Drive API, atur layar persetujuan OAuth dan tambahkan email pemilik ke daftar penguji. Buat OAuth client jenis Web application, lalu daftarkan https://chat.example.com/oauth/callback sesuai domain.

Jalankan perintah instalasi di atas. Isi .env dengan domain HTTPS tanpa garis miring di akhir, email pemilik, client ID dan secret. Jalankan `npm start` atau PM2 dalam satu proses. Simpan folder data/ secara permanen dan lindungi file SQLite beserta cadangannya karena berisi sesi dan kredensial.

Teruskan HTTPS dan WebSocket ke 127.0.0.1:3000 lewat reverse proxy. Pertahankan Origin dan Authorization, izinkan 1 MiB per permintaan dan timeout 60 detik. Hindari pencatatan URL OAuth dan tiket. Aktifkan TRUST_PROXY=1 hanya jika proxy menimpa X-Real-IP dengan IP asli yang sudah diverifikasi agar pemblokiran dan batas permintaan berlaku per IP.

Buka situs, isi nama, hubungkan Google Drive, lalu buat undangan lewat menu. Tamu bisa buka tautan atau pilih Chat → Cloud di Notify dan masukkan domain serta kode enam karakter. Buat satu undangan untuk setiap perangkat.

### Permanent Cloud invites

Open **Trusted devices → Permanent invite link** as an admin. Copy the URL privately. Anyone with it can join and read retained history. Reopening the panel returns the same URL until an admin revokes the link or revokes a device. Revoking the link leaves current participants connected. The six-character code and QR remain single-use.

Notify 1.11.3 supports verified Android links on `chat.neoxr.eu/r/…`. Other hosts open in the browser and their HTTPS links can be pasted into the Cloud tab. Avoid logging invitation paths.

**Revoke access** permits a fresh invitation. **Kick** blocks the installation and its join IP until the room ends. Shared networks may be affected. Clearing client storage and changing networks can defeat anonymous device identification. Signing out preserves the room. **End room** is available to admins and removes the room, history and invitations immediately. Drive file deletion retries in the background while Drive remains authorized.

When an Android browser keeps an invite on chat.neoxr.eu, tap **Open in Notify** to launch the app or **Continue in browser** to use the web room. The browser waits for this choice before joining. Android may also open verified links directly when opening supported links is enabled.

Admins can hold or right-click a message row to pin up to three messages. Tap the pinned preview to jump to a message and cycle through pins. Deleting a message for everyone removes its pin. A local hide affects only the current member.
