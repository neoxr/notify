# Notify Cloud Chat

[English](#english) · [Bahasa Indonesia](#bahasa-indonesia)

## English

Host one persistent room on a separate Cloudflare Worker. The browser can close after setup. A SQLite-backed Durable Object stores participants, message history and upload state. Google Drive holds the actual files. No R2 bucket, D1 database, Firebase credentials, Android server or cloudflared process is required.

### Deploy once

1. Use Node.js 24. This branch includes its own web assets in `web/`. If the Worker name is already taken in the account, change the name in `wrangler.toml` first. Never overwrite the FCM Worker.

   ```sh
   git clone --single-branch --branch worker/cloud-chat https://github.com/neoxr/notify.git notify-cloud-chat
   cd notify-cloud-chat
   npm ci
   npm test
   npx wrangler login
   npm run deploy
   ```

2. Copy the HTTPS origin Wrangler prints, for example `https://notify-cloud-chat.example.workers.dev`. The initial page disables Google sign-in until configured. To deploy from Cloudflare Workers Builds, connect the repository, set the production branch to `worker/cloud-chat`, use the repository root (`/`), `npm ci && npm run build` as the build command and `npm run deploy` as the deploy command.
3. In [Google Cloud](https://console.cloud.google.com/apis/library/drive.googleapis.com), create or select a project and enable **Google Drive API**. In **Google Auth Platform** configure Branding, Audience and Data Access. When using External in Testing, add the owner email as a test user. Request `openid`, `email` and `https://www.googleapis.com/auth/drive.file`. The last scope limits access to files used with this application.
4. In [Clients](https://console.cloud.google.com/auth/clients), create an OAuth client of type **Web application**. Add the exact **Authorized redirect URI** for the final domain, for example `https://notify-cloud-chat.example.workers.dev/oauth/callback`. No trailing slash. Update this URI if switching to a custom domain.
5. In **Cloudflare → Workers & Pages → notify-cloud-chat → Settings → Variables and Secrets**, add these three runtime secrets and deploy the changes. Keep them out of Git, browser code and chat.

   | Secret | Value |
   | --- | --- |
   | `GOOGLE_CLIENT_ID` | Web application client ID ending in `.apps.googleusercontent.com` |
   | `GOOGLE_CLIENT_SECRET` | Secret from the same Google OAuth client |
   | `OWNER_EMAIL` | Exact verified Google email of the one room owner |

   Alternatively run `npx wrangler secret put GOOGLE_CLIENT_ID`, `npx wrangler secret put GOOGLE_CLIENT_SECRET` and `npx wrangler secret put OWNER_EMAIL` from the repository root.

### Start and verify

- Open the Worker URL, optionally enter a display name, click **Connect Google Drive** and approve Google's prompt. This creates a private **Notify Chat** folder and opens the room. Reconnecting with the same account restores the room and replaces the earlier owner session. A different Google account cannot claim it.
- Choose **… → Invite**. Each QR, link or six-character code admits one device for five minutes. Making a new invite invalidates the old code. Test in a separate browser profile. Guests need no Google account. On Notify Android v1.9.2.121, enter a display name in **Chat → Tunnel → Join room** and scan the QR or enter the HTTPS origin and code. Do not start a server on the phone.
- Send a file, close the owner tab, then download the file from a participant device. Check the owner's Drive folder. The web client uses WebSockets with HTTPS sync as a fallback. Android uses its current HTTPS sync protocol.
- **Appearance** on the start screen or under **…** saves theme, eight accent presets or a custom color, font, text scale, corners and language per browser. Choose **Sign out** to leave the room running. **End room** revokes access and queues deletion of shared files.
- **Reconnect Drive** renews Google authorization. External apps in Google's Testing status may receive refresh tokens lasting only seven days. Check Google's publishing requirements before depending on long-lived authorization. For `redirect_uri_mismatch`, match the callback exactly. If access is denied, verify the account, test user and Drive scope.

### Storage and privacy

- Up to seven members including the owner. Files default to 100 MiB each, adjustable to 5 GiB, with a 10 GiB room cap subject to the owner's Drive quota and API limits. Uploads use 512 KiB resumable chunks. A large transfer can consume many Worker requests.
- The most recent 500 entries or about 260,000 serialized UTF-16 units are retained, whichever comes first. Eviction, deleting for everyone, clearing for everyone and ending the room **permanently delete associated Drive files** through a retry queue. Keep separate backups. An existing download outside Notify cannot be recalled reliably.
- New members see retained history. The Worker processes plaintext over HTTPS. This is not end-to-end encryption. The Google refresh token stays in Durable Object storage, and a browser session ticket stays in local storage. Protect the Cloudflare account. Never make the Drive folder public. View-only previews cannot prevent screen capture.
- Ending a room retains the owner binding and Drive authorization for deletion retries and room recreation. Wait for pending deletes before revoking access in Google Account settings. A fresh owner needs a separate Worker. Kicking also blocks the current IP for that room, which may affect shared networks.
- For local development, `npm test` uses Miniflare with simulated Google services. Run `npx playwright install chromium` once and `npm run test:browser` for the two-client flow. Run `npx wrangler deploy --dry-run` to validate the bundle. No test needs production secrets.

## Bahasa Indonesia

Satu Worker terpisah menampung satu ruang permanen. Browser pemilik boleh ditutup setelah tersambung. Durable Object berbasis SQLite menyimpan peserta, pesan dan status unggahan. File disimpan di Google Drive. Tidak perlu R2, D1, Firebase, server HP atau cloudflared.

### Persiapan sekali saja

1. Gunakan Node.js 24. Semua aset web ada di folder `web/` pada branch ini. Jika nama Worker sudah dipakai, ubah dulu di `wrangler.toml`. Jangan menimpa Worker FCM.

   ```sh
   git clone --single-branch --branch worker/cloud-chat https://github.com/neoxr/notify.git notify-cloud-chat
   cd notify-cloud-chat
   npm ci
   npm test
   npx wrangler login
   npm run deploy
   ```

2. Salin URL HTTPS dari Wrangler, misalnya `https://notify-cloud-chat.example.workers.dev`. Tombol Google aktif setelah konfigurasi selesai. Jika memakai Workers Builds, hubungkan repositori di Cloudflare, pilih branch produksi `worker/cloud-chat`, folder utama `/`, perintah build `npm ci && npm run build` dan perintah deploy `npm run deploy`.
3. Di [Google Cloud](https://console.cloud.google.com/apis/library/drive.googleapis.com), pilih atau buat proyek. Aktifkan **Google Drive API**. Di **Google Auth Platform**, lengkapi Branding, Audience, dan Data Access. Untuk External dalam mode Testing, tambahkan email pemilik sebagai test user. Pilih scope `openid`, `email` dan `https://www.googleapis.com/auth/drive.file`. Scope terakhir membatasi akses pada file yang digunakan bersama aplikasi ini.
4. Di [Clients](https://console.cloud.google.com/auth/clients) buat OAuth client tipe **Web application**. Masukkan URL Worker ditambah `/oauth/callback` ke **Authorized redirect URIs**. Contohnya `https://notify-cloud-chat.example.workers.dev/oauth/callback`. Jangan tambahkan garis miring di akhir. Jika memakai domain sendiri, sesuaikan URL ini.
5. Buka **Cloudflare → Workers & Pages → notify-cloud-chat → Settings → Variables and Secrets**. Tambahkan tiga secret runtime berikut lalu deploy. Jangan menaruh nilainya di Git, kode browser, atau chat.

   | Secret | Isi |
   | --- | --- |
   | `GOOGLE_CLIENT_ID` | Client ID tipe Web application dengan akhiran `.apps.googleusercontent.com` |
   | `GOOGLE_CLIENT_SECRET` | Client secret dari OAuth client yang sama |
   | `OWNER_EMAIL` | Alamat Google terverifikasi milik pemilik ruang |

### Mulai dan uji

- Buka URL Worker, isi nama tampilan bila perlu, klik **Hubungkan Google Drive** dan setujui izin Google. Folder privat **Notify Chat** dibuat otomatis. Login kembali dengan akun yang sama akan membuka ruang lama dan mengganti sesi pemilik sebelumnya.
- Pilih **… → Undang**. Tamu bisa memakai QR, tautan atau kode enam karakter tanpa login Google. Undangan berlaku lima menit untuk satu perangkat. Membuat kode baru membatalkan kode lama. Untuk uji, pakai profil browser kedua. Di Notify Android v1.9.2.121, isi nama di **Chat → Tunnel → Gabung ruang**. Pindai QR atau isi URL HTTPS dan kode. HP tidak perlu menjalankan server.
- Kirim file, tutup tab pemilik, lalu coba unduh dari perangkat peserta. Periksa juga folder Drive pemilik. Web memakai WebSocket dengan cadangan sinkronisasi HTTPS. Android memakai protokol HTTPS yang sudah ada.
- Pilih **Tampilan** pada halaman awal atau menu **…** untuk mengatur tema, delapan aksen atau warna sendiri, font, ukuran teks, sudut kartu dan bahasa. Pilihan disimpan di browser masing-masing. **Keluar** membiarkan ruang aktif. **Bubarkan ruang** mencabut akses dan menjadwalkan penghapusan file.
- Jika izin kedaluwarsa, pilih **Hubungkan ulang Drive**. Dalam mode Testing eksternal Google, refresh token bisa kedaluwarsa setelah tujuh hari. Periksa syarat publikasi Google untuk pemakaian jangka panjang. Jika muncul `redirect_uri_mismatch`, periksa kembali alamat callback. Jika akses ditolak, periksa email, test user dan izin Drive.

### Penyimpanan dan privasi

- Maksimal tujuh anggota termasuk pemilik. Batas awal 100 MiB per file bisa diubah hingga 5 GiB. Batas ruang 10 GiB, mengikuti sisa kuota Drive dan batas API. Setiap bagian unggahan berukuran maksimal 512 KiB. Transfer besar dapat menghabiskan banyak request Worker.
- Riwayat menyimpan hingga 500 entri atau sekitar 260.000 unit UTF-16 setelah serialisasi, mana yang tercapai dulu. Saat riwayat lama tersingkir, pesan dihapus untuk semua, ruang dibersihkan untuk semua atau dibubarkan, **file Drive terkait ikut dihapus permanen** lewat antrean. Simpan cadangan terpisah. Salinan di luar Notify tidak selalu bisa ditarik kembali.
- Anggota baru dapat membaca riwayat yang tersimpan. HTTPS melindungi koneksi, tetapi Worker dapat membaca isi pesan. Belum ada enkripsi end-to-end. Refresh token Google tersimpan di Durable Object. Tiket sesi web tersimpan di browser. Amankan akun Cloudflare dan jangan bagikan folder Drive secara publik. Mode lihat saja tidak bisa mencegah tangkapan layar.
- Saat ruang dibubarkan, identitas pemilik dan izin Drive tetap disimpan untuk menyelesaikan penghapusan dan membuka ruang baru. Tunggu penghapusan selesai sebelum mencabut akses lewat akun Google. Gunakan Worker terpisah untuk pemilik lain. Kick juga memblokir IP di ruang tersebut dan dapat berdampak pada peserta lain yang berbagi jaringan.

### Permanent Cloud invites

Open **Trusted devices → Permanent invite link** as an admin. Copy the URL privately. Anyone with it can join and read retained history. Reopening the panel returns the same URL until an admin revokes the link or revokes a device. Revoking the link leaves current participants connected. The six-character code and QR remain single-use.

Notify 1.11.3 supports verified Android links on `chat.neoxr.eu/r/…`. Other hosts open in the browser and their HTTPS links can be pasted into the Cloud tab. Avoid logging invitation paths.

**Revoke access** permits a fresh invitation. **Kick** blocks the installation and its join IP until the room ends. Shared networks may be affected. Clearing client storage and changing networks can defeat anonymous device identification. Signing out preserves the room. **End room** is available to admins and removes the room, history and invitations immediately. Drive file deletion retries in the background while Drive remains authorized.

When an Android browser keeps an invite on chat.neoxr.eu, tap **Open in Notify** to launch the app or **Continue in browser** to use the web room. The browser waits for this choice before joining. Android may also open verified links directly when opening supported links is enabled.

Admins can hold or right-click a message row to pin up to three messages. Tap the pinned preview to jump to a message and cycle through pins. Deleting a message for everyone removes its pin. A local hide affects only the current member.
