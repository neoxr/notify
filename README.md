<p align="center"><a href="docs/notify-logo-hd.png"><img src="docs/logo.svg" width="96" height="96" alt="Notify"></a></p>

<h1 align="center">Notify</h1>

<p align="center"><a href="#english">English</a> · <a href="#bahasa-indonesia">Bahasa Indonesia</a></p>

## English

Turn webhooks into Android notifications. Start with a phone and a computer on the same Wi-Fi, or use Firebase Cloud Messaging (FCM) to reach your phone over the internet.

**[Setup without a terminal](docs/SIMPLE-SETUP.md#english)** · **[Set up Notify](SETUP.md#english)** · [FCM Worker source](https://github.com/neoxr/notify/tree/worker/fcm)

| Choose in Home | Best for | What you need |
| --- | --- | --- |
| **Network** | Local scripts and trusted Wi-Fi | The Android app and a local token |
| **FCM** | Internet alerts with the phone server off | Google Play services, your Firebase project and a Cloudflare Worker with D1 |

[Share one webhook across phones](docs/SHARING.md#english) · [LAN chat and file transfers](docs/SHARING.md#lan-chat) · [Cloudflare Tunnel](docs/SHARING.md#cloudflare-tunnel)

**Cloud Chat** · [Set up the Google Drive Worker](https://github.com/neoxr/notify/tree/worker/cloud-chat#english). In **Chat → Cloud**, scan the QR, paste an invitation link or enter the HTTPS origin and six-character code. Only the owner connects Google Drive in the browser.

### Install and update

[Download the latest stable APK](https://github.com/neoxr/notify/releases/latest). Each user can use a separate Firebase project and Cloudflare Worker with this one APK. Register `com.neoxr.notify` in Firebase, download the **Android client** file, then open **Home → FCM → Import google-services.json**. Enter your Worker URL and registration token. Keep the Admin SDK private key on Cloudflare only.

Open **Settings → About → Check for updates** to check GitHub on demand. Choose **Download** to get the new stable APK or **Later** to dismiss the prompt. Notify checks the package, version and signing certificate, then opens the Android installer. If prompted, allow installs from Notify and confirm the update. You can retry with **Install update**. Android keeps your settings, history and registration when the package and signing key match.

### Optional build for fork maintainers

Fork this project, enable GitHub Actions and clone **your fork**. Add `app/google-services.json` for `com.neoxr.notify`. With GitHub CLI signed in, run this once from the project root.

```bash
bash publish.sh
```

The script sets up permanent signing and pushes the Android client file. This file is public in a public fork. Back up the private signing files outside Git. Future pushes to the default branch produce updates you can install over the previous stable APK. See [requirements and recovery](SETUP.md#automatic-github-releases).

### Quick start

With JDK 17, Android SDK 35 and a USB debugging device ready, run these commands from the repository root.

```sh
./gradlew :app:installDebug
```

Allow notifications, tap **Home → Send test notification**, then open **History**. For a real webhook, open **Network**, set a token, start the server and use **Copy cURL**. The sample may contain your token. Only share it with trusted senders.

### Customize alerts

[Notify 1.5 · Profiles, actions, device management and encryption](docs/FEATURES-1.5.md#english)

[Notify 1.4 feature guide and JSON examples](docs/FEATURES.md#english)

- Use **Settings → Notification** to change templates, local audio, vibration, icon and LED color. For a payload with `{"order":{"id":123}}`, the template `Order #{{order.id}}` displays **Order #123**.
- **Settings → Appearance** offers eight accents, custom HEX/RGB and English or Indonesian.
- **Settings → Appearance → Font** lets you switch between Plus Jakarta Sans and the Android system font.
- Tap a test, network or FCM notification to open and highlight its entry in **History**. The **Activity** card shows the saved count and opens the latest entry.
- **History** holds 200 entries by default with their payloads. Deletion requires confirmation. Avoid sending passwords and confidential data.

### Encrypted backup

In **Backup → Encrypted backup**, export a `.notify` file with a unique password of at least eight characters. Keep it separately. Import with the same password and verify the Worker URL before confirming. Stop the LAN server first and disconnect FCM if changing projects or Workers.

AES-256-GCM protects settings, LAN credentials, Firebase client configuration and the saved Worker URL. History is optional. Device keys, FCM tokens, REGISTER_TOKEN, lock codes and local audio stay out of the file. On a new phone, reconnect with REGISTER_TOKEN, update senders to the new webhook, and reselect audio. A backup without Firebase leaves the installed client in place.

### Development

Run `./gradlew testDebugUnitTest lintDebug assembleDebug`. GitHub Actions checks installation on Android 8 and 13. Enable Actions in your fork and push your Android client file to the default branch. CI publishes a **prerelease** with a temporary key or a **stable release** with verified permanent signing. See [setup and release instructions](SETUP.md#english).

## Bahasa Indonesia

Notify mengubah webhook menjadi notifikasi Android. Coba lewat Wi-Fi yang sama atau gunakan Firebase Cloud Messaging (FCM) agar ponsel bisa menerima pesan lewat internet.

**[Setup tanpa terminal](docs/SIMPLE-SETUP.md#bahasa-indonesia)** · **[Panduan dari awal](SETUP.md#bahasa-indonesia)** · [Kode Worker FCM](https://github.com/neoxr/notify/tree/worker/fcm)

| Pilihan di Beranda | Cocok untuk | Kebutuhan |
| --- | --- | --- |
| **Jaringan** | Skrip lokal di Wi-Fi tepercaya | Aplikasi Android dan token lokal |
| **FCM** | Notifikasi lewat internet saat server ponsel mati | Google Play services, proyek Firebase sendiri dan Cloudflare Worker dengan D1 |

[Bagikan satu webhook ke beberapa HP](docs/SHARING.md#bahasa-indonesia) · [Chat LAN dan kirim file](docs/SHARING.md#chat-lan) · [Tunnel Cloudflare](docs/SHARING.md#tunnel-cloudflare)

**Cloud Chat** · [Siapkan Worker Google Drive](https://github.com/neoxr/notify/tree/worker/cloud-chat#bahasa-indonesia). Di **Chat → Cloud**, pindai QR, tempel tautan undangan atau isi URL HTTPS dan kode enam karakter. Hanya pemilik yang perlu menghubungkan Google Drive di browser.

### Instalasi dan pembaruan

[Unduh APK stabil terbaru](https://github.com/neoxr/notify/releases/latest). Satu APK bisa dipakai dengan proyek Firebase dan Worker Cloudflare milik masing-masing pengguna. Daftarkan `com.neoxr.notify` di Firebase, unduh file **klien Android**, lalu buka **Beranda → FCM → Impor google-services.json**. Masukkan URL Worker dan token pendaftaran. Kunci privat Admin SDK hanya untuk Cloudflare.

Buka **Pengaturan → Tentang → Cek pembaruan** untuk memeriksa GitHub saat diperlukan. Pilih **Unduh** untuk mendapatkan APK stabil baru atau **Nanti saja** untuk menutup dialog. Notify memeriksa paket, versi dan sertifikat, lalu membuka pemasang Android. Jika diminta, izinkan pemasangan dari Notify dan konfirmasi pembaruan. Untuk mencoba lagi, ketuk **Pasang pembaruan**. Android mempertahankan pengaturan, riwayat dan pendaftaran jika nama paket dan kunci signing cocok.

### Build opsional untuk pengelola fork

Fork proyek ini, aktifkan GitHub Actions dan clone **fork sendiri**. Tambahkan `app/google-services.json` untuk `com.neoxr.notify`. Setelah login di GitHub CLI, jalankan satu kali dari folder utama.

```bash
bash publish.sh
```

Skrip menyiapkan kunci permanen dan melakukan push file klien Android. Jika fork bersifat publik, siapa pun bisa membaca file tersebut. Cadangkan berkas signing secara privat di luar Git. Push berikutnya ke branch default menghasilkan APK yang bisa dipasang menimpa rilis stabil sebelumnya. Lihat [persyaratan dan pemulihan](SETUP.md#rilis-otomatis-lewat-github-actions).

### Coba langsung

Siapkan JDK 17, Android SDK 35 dan ponsel dengan USB debugging. Jalankan perintah ini di direktori utama proyek.

```sh
./gradlew :app:installDebug
```

Izinkan notifikasi, ketuk **Beranda → Kirim notifikasi tes**, lalu buka **Riwayat**. Untuk menerima webhook, buka **Jaringan**, isi token, nyalakan server dan salin contoh cURL. Contoh ini bisa memuat token rahasia. Bagikan hanya kepada pengirim tepercaya.

### Sesuaikan notifikasi

[Notify 1.5 · Profil, aksi, pengelolaan perangkat dan enkripsi](docs/FEATURES-1.5.md#bahasa-indonesia)

[Panduan fitur Notify 1.4 dan contoh JSON](docs/FEATURES.md#bahasa-indonesia)

- **Pengaturan → Notifikasi** mengatur templat, audio lokal, getaran, ikon dan warna LED. Dengan data `{"order":{"id":123}}`, templat `Pesanan #{{order.id}}` menampilkan **Pesanan #123**.
- **Pengaturan → Tampilan** menyediakan delapan warna aksen, HEX/RGB kustom dan pilihan bahasa Inggris atau Indonesia.
- **Pengaturan → Tampilan → Font** menyediakan pilihan Plus Jakarta Sans bawaan aplikasi dan font sistem Android.
- Ketuk notifikasi tes, jaringan, atau FCM untuk membuka dan menyorot entri terkait di **Riwayat**. Kartu **Aktivitas** menampilkan jumlah yang tersimpan dan membuka entri terbaru.
- **Riwayat** secara bawaan menyimpan 200 entri beserta isi pesan. Penghapusan perlu konfirmasi. Hindari mengirim kata sandi atau data rahasia.

### Cadangan terenkripsi

Buka **Cadangan → Cadangan terenkripsi**, ekspor file `.notify` dengan kata sandi unik minimal delapan karakter. Simpan sandi terpisah. Saat mengimpor, masukkan sandi yang sama dan periksa URL Worker sebelum menyetujui. Hentikan server LAN terlebih dahulu dan putuskan FCM jika mengganti proyek atau Worker.

AES-256-GCM melindungi pengaturan, token LAN, konfigurasi klien Firebase dan URL Worker tersimpan. Riwayat bersifat opsional. Kunci perangkat, token FCM, REGISTER_TOKEN, kode kunci dan audio lokal tidak disalin. Di HP baru, hubungkan lagi dengan REGISTER_TOKEN, perbarui alamat webhook di sisi pengirim dan pilih ulang audio. Jika cadangan tidak berisi Firebase, klien yang terpasang tetap digunakan.

### Pengembangan

Jalankan `./gradlew testDebugUnitTest lintDebug assembleDebug`. GitHub Actions menguji instalasi di Android 8 dan 13. Aktifkan Actions di repositori hasil fork, lalu push file klien Android ke branch default. CI menerbitkan **prerelease** dengan kunci sementara atau **rilis stabil** dengan kunci permanen terverifikasi. Lihat [panduan rilis](SETUP.md#bahasa-indonesia).

---

[PNG 4096 × 4096](docs/notify-logo-hd.png) · [SVG](docs/logo.svg) · [WA Bot Engine design and navigation](https://github.com/zlyvo/wa-bot-engine) ([MIT](docs/WA-Bot-Engine-LICENSE)) · [Plus Jakarta Sans](app/src/main/assets/plusjakartasans-OFL.txt)
