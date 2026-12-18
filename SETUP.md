# Notify setup

[English](#english) · [Bahasa Indonesia](#bahasa-indonesia) · [Android source](https://github.com/neoxr/notify/tree/master) · [Worker source](https://github.com/neoxr/notify/tree/worker/fcm)

## English

**For Wi-Fi only, finish steps 1 and 2.** For internet push, complete step 1 and steps 3–6. The commands use Bash. On Windows use Git Bash or Android Studio and the Gradle wrapper `gradlew.bat`.

### 1. Build Android

Install Git, [Android Studio](https://developer.android.com/studio), JDK 17, Android SDK Platform 35, Build Tools 34.0.0 and Platform Tools. Use SDK Manager to install missing packages. Set `ANDROID_HOME` to your SDK directory or open the project in Android Studio to generate `local.properties`.

Use a phone running Android 8.0 or newer. Enable Developer options and USB debugging. Connect the phone, accept its authorization dialog and check that `adb devices` lists it as `device`.

```bash
git clone --branch master https://github.com/neoxr/notify.git notify-android
cd notify-android
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Launch Notify, allow notifications and tap **Home → Send test notification**. Check the notification shade and **History**. The app uses package `com.neoxr.notify`. Android installs it separately from builds with another package name. Settings and history stay with the previous app. An existing install signed with a different key can cause `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. Use a separate test device or the original signing key to preserve existing data.

### 2. Receive a local webhook

On a trusted Wi-Fi network, open **Home → Network**. Set a strong token, leave port `8080` and path `/webhook`, then switch on **Server**. Copy the phone's endpoint. On a computer on the same network, replace the example IP below. Enter the same token when prompted.

```bash
PHONE=http://192.168.1.10:8080
curl -i "$PHONE/health"
read -rs -p 'Network token: ' LAN_TOKEN; echo
curl -i "$PHONE/webhook" -H "X-Webhook-Token: $LAN_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"title":"Notify","message":"Wi-Fi test"}'
unset LAN_TOKEN
```

Expect HTTP 200 and a new History entry. Check the phone IP and Wi-Fi client isolation if the request times out. Local HTTP is unencrypted. Do not expose this port directly to the internet. Stop Server when finished.

### 3. Configure Firebase for push

1. Create a project in the [Firebase console](https://console.firebase.google.com/). Under **Project settings → General**, add an Android app with package `com.neoxr.notify`. If the project already has an Android app with another package name, add a new Android app in the same Firebase project. Download the new client file to `notify-android/app/google-services.json`.
2. Under **Project settings → Cloud Messaging**, enable **Firebase Cloud Messaging API (V1)** for this project. In **Service accounts → Firebase Admin SDK**, choose **Generate new private key**. The sample SDK language does not matter. Save the downloaded JSON outside both repositories. Use an account permitted to send FCM messages, for example with the Firebase Cloud Messaging API Admin role.
3. Rebuild and reinstall on a device with Google Play services. Keep the same Firebase project for the Android client and Worker. Never put the Admin SDK key in the APK.

```bash
# From notify-android
test -s app/google-services.json
./gradlew :app:installDebug
```

### 4. Create the Worker and database

Create a [Cloudflare account](https://dash.cloudflare.com/), enable Workers and your workers.dev subdomain, and install [Node.js 24](https://nodejs.org/). Keep the Worker in a separate checkout. Start in `notify-android`.

```bash
cd ..
git clone --single-branch --branch worker/fcm https://github.com/neoxr/notify.git notify-worker
cd notify-worker
node worker.test.mjs
npx wrangler@4 login
npx wrangler@4 d1 create notify-push
cp wrangler.toml wrangler.local.toml
```

Copy the returned D1 UUID into `database_id = ""` in **wrangler.local.toml**. Keep `binding = "DB"`. If the database already exists, use `npx wrangler@4 d1 list` to locate its ID. Choose a unique Worker `name` if needed to avoid overwriting an existing deployment. The local file is ignored by Git. Leave the tracked template blank.

```bash
npx wrangler@4 d1 execute notify-push --config wrangler.local.toml --remote --file schema.sql
npx wrangler@4 deploy --config wrangler.local.toml
```

Save the printed HTTPS URL. The root path can return 404 because only the API paths are implemented.

### 5. Set the three Worker secrets

Generate two different random values with a password manager or run `openssl rand -hex 32` twice. Save both securely. Replace the file path with the location of the private key from step 3.

```bash
npx wrangler@4 secret put FIREBASE_SERVICE_ACCOUNT --config wrangler.local.toml < "$HOME/private/firebase-admin.json"
npx wrangler@4 secret put REGISTER_TOKEN --config wrangler.local.toml
npx wrangler@4 secret put WEBHOOK_TOKEN --config wrangler.local.toml
```

| Secret | Value and use |
| --- | --- |
| FIREBASE_SERVICE_ACCOUNT | Entire Admin SDK JSON, including the private key. Only the Worker uses it. |
| REGISTER_TOKEN | First random value. Enter it in the Android registration form. |
| WEBHOOK_TOKEN | Second random value. Keep it on the sending server. |

Keep credentials out of Git, screenshots and logs. The Worker derives its Firebase project from `project_id` in the Admin SDK JSON.

### 6. Register and verify delivery

Turn off the local server. Open **Home → FCM**. Enter only the HTTPS origin, for example `https://notify-push.example.workers.dev`, and the registration token. Tap **Register device** and copy the displayed URL ending in `/api/webhook/{id}`. Paste the full URL and the sending token at the prompts.

```bash
read -r -p 'Device webhook URL: ' NOTIFY_URL
read -rs -p 'WEBHOOK_TOKEN: ' WEBHOOK_TOKEN; echo
curl -i "$NOTIFY_URL" -H "Authorization: Bearer $WEBHOOK_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"title":"Notify","message":"FCM test"}'
unset WEBHOOK_TOKEN
```

Expect HTTP 202 and `"accepted":true`. Confirm **FCM test** appears in History and in the notification shade. Try again on mobile data to verify delivery across networks.

| Symptom | What to check |
| --- | --- |
| Firebase unavailable | Check the Android file location, package name and Google Play services. Rebuild the app. |
| 401 | Check which of the two tokens is being used. |
| 404 or 410 on the webhook | Check the deployment and device URL. Reconnect and copy the new URL if the registration expired. |
| 502 or 503 | Check the DB binding, schema, full service account JSON, key status, API permissions and project match. |
| 202 but no visible alert | Check History, Android notification permissions, Do Not Disturb and internet access. Reopen the app after a force stop. |

Use **Disconnect device** before uninstalling to remove the D1 registration. To replace a leaked sending token, update `WEBHOOK_TOKEN` on the Worker and sender. Existing devices stay registered.

### Automatic GitHub releases

Fork the Android project and enable workflows under **Actions**. Use a checkout of your own fork on its default branch. Confirm the destination with `git remote -v`. Put the Firebase **Android client** file from step 3 in `app/`. This file will be public in a public repository. Review your Firebase security rules and API restrictions before publishing. Never commit an Admin SDK key.

#### First stable release with in-place updates

Install Bash, Git, [GitHub CLI](https://cli.github.com/), JDK 17 (including `keytool`), OpenSSL, jq and base64. Sign in with `gh auth login` as a repository administrator. Use a recent clone with no unpushed commits. Check that `origin` points to your own trusted GitHub repository and that Git has your author name and email. Run this **instead of the first manual push**.

```bash
bash publish.sh
```

The script checks the client file and the destination. For a fresh installation it generates a unique PKCS12 key, saves `NOTIFY_SIGNING` as a repository secret and `SIGNING_CERT_SHA256` as a variable, then commits and pushes just the Android client. If it is already committed, the script requests a fresh workflow run. Existing signing settings are preserved.

**Back up both files** from `~/.notify-signing/OWNER/REPO/` securely. The directory contains `notify.p12` and `password.txt`. Never commit it. GitHub cannot return the secret value. To recover, restore the original directory before running the command again. For an existing distribution, use its original key. Do not generate a replacement.

For subsequent updates, commit your changes and use `git push` on the default branch. Download the new stable APK in **Releases** and install it over the previous stable version. Keep the package name and signing certificate unchanged. Android still asks the user to install the update.

#### Preview only

Without permanent signing, a plain push of the client file produces a disposable preview.

```bash
git add app/google-services.json
git commit -m "Configure Firebase Android client"
git push origin HEAD
```

The workflow also accepts a single `google-services.json` at the repository root. A committed file takes priority. To keep it out of Git, remove the file from the checkout, set **Settings → Secrets and variables → Actions → GOOGLE_SERVICES_JSON** to the full client JSON and run **Actions → Android APK → Run workflow** on the default branch. Changing a secret alone does not trigger a run. The APK still includes client configuration.

| Default branch configuration | Result after Android 8 and 13 checks |
| --- | --- |
| Firebase client only | Installable APK marked **Pre-release** under Releases |
| Verified permanent signing, with or without Firebase | Stable release. Without Firebase only Network works. |
| Neither | Build artifacts only |
| Invalid client or partial/invalid signing | Workflow fails before publication |

Each preview uses a different temporary key. Switching builds or moving to stable may require uninstalling the previous app, which erases local settings and history. Disconnect FCM first. To allow in-place updates, configure permanent signing **before the first push**.

#### Manual signing alternative

For signed releases use your own PKCS12 keystore, alias `notify`, with the same password for the store and key. Keep a private backup. For a new distribution you can generate one outside the repository.

```bash
keytool -genkeypair -keystore "$HOME/notify.p12" -storetype PKCS12 -alias notify -keyalg RSA -keysize 3072 -validity 10000
keytool -list -v -keystore "$HOME/notify.p12" -alias notify
```

In **Settings → Secrets and variables → Actions**, set the **variable** `SIGNING_CERT_SHA256` to the certificate SHA-256 fingerprint. Set the **secret** `NOTIFY_SIGNING` to the password, a colon and the Base64 of the entire keystore on one line. Use a password without whitespace or colons. With an authenticated GitHub CLI, run this from the Android checkout.

```bash
read -rs -p 'Keystore password: ' PASS; echo
{ printf '%s:' "$PASS"; base64 < "$HOME/notify.p12" | tr -d '\r\n'; } | gh secret set NOTIFY_SIGNING
unset PASS
```

Push to the default branch or start a new workflow run. Each run adds its number to the base version name and code. For example, run 42 produces version `1.1.2.42`, code 54. Re-running the same run does not replace an existing release. Pull requests only test builds. Check **Actions → Android APK** for progress and **Releases** for the APK.

## Bahasa Indonesia

**Untuk Wi-Fi saja, cukup ikuti langkah 1 dan 2.** Untuk notifikasi lewat internet, ikuti langkah 1 dan 3–6. Contoh perintah menggunakan Bash. Di Windows gunakan Git Bash atau Android Studio dengan `gradlew.bat`.

### 1. Pasang aplikasi Android

Instal Git, [Android Studio](https://developer.android.com/studio), JDK 17, Android SDK Platform 35, Build Tools 34.0.0 dan Platform Tools. Pasang komponen Android melalui SDK Manager. Arahkan `ANDROID_HOME` ke folder SDK atau buka proyek di Android Studio agar `local.properties` dibuat otomatis.

Siapkan ponsel Android 8.0 atau lebih baru. Aktifkan opsi pengembang dan USB debugging, sambungkan kabel USB lalu setujui izin di ponsel. Pastikan `adb devices` menampilkan status `device`.

```bash
git clone --branch master https://github.com/neoxr/notify.git notify-android
cd notify-android
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Buka Notify, izinkan notifikasi dan ketuk **Home → Send test notification**. Cek panel notifikasi dan **History**. Untuk bahasa Indonesia, buka **Settings → Appearance → Language** dan pilih **Bahasa Indonesia**.

Nama paket aplikasi adalah `com.neoxr.notify`. Android memasangnya sebagai aplikasi terpisah dari versi dengan nama paket berbeda. Pengaturan dan riwayat tetap di aplikasi sebelumnya. Jika muncul `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, aplikasi yang terpasang mungkin memakai kunci berbeda. Gunakan perangkat uji terpisah atau kunci asli agar data lama tetap aman.

### 2. Terima webhook lewat Wi-Fi

Hubungkan ponsel dan komputer ke Wi-Fi tepercaya yang sama. Di **Beranda → Jaringan**, isi token yang kuat, biarkan port `8080` dan jalur `/webhook`, lalu aktifkan **Server**. Salin alamat yang muncul. Ganti IP contoh berikut dengan IP ponsel. Jalankan di komputer dan masukkan token yang sama saat diminta.

```bash
PHONE=http://192.168.1.10:8080
curl -i "$PHONE/health"
read -rs -p 'Token jaringan: ' LAN_TOKEN; echo
curl -i "$PHONE/webhook" -H "X-Webhook-Token: $LAN_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"title":"Notify","message":"Tes Wi-Fi"}'
unset LAN_TOKEN
```

Jika berhasil, responsnya HTTP 200 dan pesan masuk ke **Riwayat**. Jika koneksi habis waktu, cek IP ponsel dan pengaturan isolasi perangkat pada router. HTTP lokal tidak terenkripsi. Jangan buka port ini langsung ke internet. Matikan server setelah selesai.

### 3. Siapkan Firebase untuk FCM

1. Buat proyek di [Firebase Console](https://console.firebase.google.com/). Di **Project settings → General**, tambahkan aplikasi Android dengan nama paket `com.neoxr.notify`. Jika nama paket sebelumnya berbeda, tambahkan aplikasi Android baru di proyek Firebase yang sama. Unduh berkas klien baru dan letakkan di `notify-android/app/google-services.json`.
2. Di **Project settings → Cloud Messaging**, aktifkan **Firebase Cloud Messaging API (V1)**. Buka **Service accounts → Firebase Admin SDK → Generate new private key**. Pilihan bahasa contoh SDK bebas. Simpan JSON kunci privat di luar kedua repositori. Akun layanan harus boleh mengirim pesan FCM, misalnya melalui peran Firebase Cloud Messaging API Admin.
3. Gunakan proyek Firebase yang sama untuk Android dan Worker. Jangan masukkan kunci Admin SDK ke APK. Jalankan perintah berikut dari direktori `notify-android` dengan ponsel yang memiliki Google Play services.

```bash
# Dari notify-android
test -s app/google-services.json
./gradlew :app:installDebug
```

### 4. Buat Worker dan database

Daftar di [Cloudflare](https://dash.cloudflare.com/), aktifkan Workers dan subdomain workers.dev, lalu instal [Node.js 24](https://nodejs.org/). Mulai dari folder `notify-android`. Kode Worker akan berada di folder terpisah.

```bash
cd ..
git clone --single-branch --branch worker/fcm https://github.com/neoxr/notify.git notify-worker
cd notify-worker
node worker.test.mjs
npx wrangler@4 login
npx wrangler@4 d1 create notify-push
cp wrangler.toml wrangler.local.toml
```

Salin UUID database D1 hasil perintah tadi ke bagian `database_id = ""` di **wrangler.local.toml**. Pertahankan `binding = "DB"`. Jika database sudah ada, cek ID dengan `npx wrangler@4 d1 list`. Ganti nilai `name` Worker jika namanya sudah dipakai agar deployment lama tidak tertimpa. Git mengabaikan file lokal ini. Biarkan ID pada templat `wrangler.toml` kosong.

```bash
npx wrangler@4 d1 execute notify-push --config wrangler.local.toml --remote --file schema.sql
npx wrangler@4 deploy --config wrangler.local.toml
```

Simpan URL HTTPS yang muncul. Alamat utama tanpa jalur API bisa mengembalikan 404 karena Worker hanya melayani jalur API tertentu.

### 5. Isi tiga secret Cloudflare

Buat dua token acak yang berbeda dengan pengelola kata sandi atau jalankan `openssl rand -hex 32` dua kali. Simpan keduanya secara privat. Sesuaikan lokasi file JSON dengan kunci yang diunduh pada langkah 3.

```bash
npx wrangler@4 secret put FIREBASE_SERVICE_ACCOUNT --config wrangler.local.toml < "$HOME/private/firebase-admin.json"
npx wrangler@4 secret put REGISTER_TOKEN --config wrangler.local.toml
npx wrangler@4 secret put WEBHOOK_TOKEN --config wrangler.local.toml
```

| Secret | Isi dan pemakaian |
| --- | --- |
| FIREBASE_SERVICE_ACCOUNT | Seluruh JSON Admin SDK, termasuk kunci privat. Hanya untuk Worker. |
| REGISTER_TOKEN | Token acak pertama. Masukkan ke formulir pendaftaran di Android. |
| WEBHOOK_TOKEN | Token acak kedua. Simpan di server pengirim. |

Worker mengambil ID proyek dari `project_id` pada JSON akun layanan. Jangan simpan kredensial di Git, tangkapan layar atau log.

### 6. Daftarkan perangkat dan kirim pesan

Matikan server lokal. Buka **Beranda → FCM**, masukkan URL HTTPS dasar seperti `https://notify-push.example.workers.dev` tanpa jalur tambahan dan isi token pendaftaran. Ketuk **Daftarkan perangkat**. Salin URL lengkap yang berakhiran `/api/webhook/{id}`. Masukkan URL tersebut dan token pengirim saat menjalankan perintah ini.

```bash
read -r -p 'URL webhook perangkat: ' NOTIFY_URL
read -rs -p 'WEBHOOK_TOKEN: ' WEBHOOK_TOKEN; echo
curl -i "$NOTIFY_URL" -H "Authorization: Bearer $WEBHOOK_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"title":"Notify","message":"Tes FCM"}'
unset WEBHOOK_TOKEN
```

Jika Worker mengembalikan HTTP 202 dan `"accepted":true`, FCM sudah menerima permintaan. Pastikan **Tes FCM** muncul di Riwayat dan panel notifikasi. Ulangi dengan data seluler untuk menguji pengiriman lintas jaringan.

| Kendala | Yang perlu diperiksa |
| --- | --- |
| Firebase belum dikonfigurasi | Cek lokasi file Android, nama paket dan Google Play services. Build dan pasang ulang aplikasi. |
| 401 | Pastikan token pendaftaran dan token pengirim tidak tertukar. |
| 404 atau 410 saat mengirim | Periksa Worker dan URL perangkat. Jika pendaftaran kedaluwarsa, hubungkan ulang dan salin URL baru. |
| 502 atau 503 | Periksa binding DB, tabel D1, kelengkapan JSON akun layanan, status kunci, izin API dan kecocokan proyek Firebase. |
| 202 tetapi pesan belum terlihat | Cek Riwayat, izin notifikasi, mode Jangan Ganggu dan internet. Buka aplikasi kembali jika pernah dipaksa berhenti. |

Ketuk **Putuskan perangkat** sebelum menghapus aplikasi agar data pendaftaran di D1 dihapus. Jika token pengirim bocor, ganti `WEBHOOK_TOKEN` di Worker dan server pengirim. Perangkat tetap terdaftar.

### Rilis otomatis lewat GitHub Actions

Fork proyek Android dan aktifkan workflow di tab **Actions**. Gunakan branch default di salinan fork sendiri. Periksa tujuan push dengan `git remote -v`. Letakkan file **klien Android** dari langkah 3 di folder `app/`. File yang di-push ke repo publik dapat dibaca siapa pun. Periksa aturan keamanan Firebase dan pembatasan API. Jangan pernah mengunggah kunci Admin SDK ke Git.

#### Rilis stabil pertama yang bisa ditimpa

Siapkan Bash, Git, [GitHub CLI](https://cli.github.com/), JDK 17 (termasuk `keytool`), OpenSSL, jq dan base64. Login lewat `gh auth login` sebagai admin repo. Gunakan clone terbaru tanpa commit lokal yang belum di-push. Pastikan `origin` mengarah ke repo GitHub Anda sendiri yang tepercaya dan nama serta email Git sudah diatur. Untuk **push pertama**, cukup jalankan perintah ini.

```bash
bash publish.sh
```

Skrip memeriksa file klien dan tujuan push. Untuk instalasi baru, skrip membuat kunci PKCS12 unik, mengisi secret `NOTIFY_SIGNING` dan variable `SIGNING_CERT_SHA256`, lalu melakukan commit dan push hanya untuk file klien Android. Jika file sudah di-commit dan di-push, skrip menjalankan ulang CI. Konfigurasi signing yang sudah ada dipertahankan.

**Cadangkan kedua file** di `~/.notify-signing/OWNER/REPO/` secara privat. Folder ini berisi `notify.p12` dan `password.txt`. Jangan masukkan ke Git. GitHub tidak bisa menampilkan kembali isi secret. Untuk pemulihan, kembalikan folder asli sebelum menjalankan perintah lagi. Jika APK sudah pernah didistribusikan, gunakan kunci aslinya.

Untuk pembaruan selanjutnya, commit perubahan lalu jalankan `git push` di branch default. Unduh APK stabil baru lewat **Releases** dan pasang di atas versi stabil lama. Pertahankan nama paket dan sertifikat yang sama. Pengguna tetap perlu menyetujui instalasi pembaruan di Android.

#### Hanya untuk uji coba

Jika signing permanen belum disiapkan, push biasa untuk file klien akan menghasilkan prerelease dengan kunci sementara.

```bash
git add app/google-services.json
git commit -m "Configure Firebase Android client"
git push origin HEAD
```

CI juga menerima satu `google-services.json` di direktori utama repo. File yang di-commit diprioritaskan. Jika ingin menyimpannya di luar Git, jangan sertakan file di repo. Isi **Settings → Secrets and variables → Actions → GOOGLE_SERVICES_JSON** dengan seluruh JSON klien lalu pilih **Actions → Android APK → Run workflow** pada branch default. Perubahan secret saja tidak memicu build. Konfigurasi klien tetap disertakan di APK.

| Konfigurasi branch default | Hasil setelah tes Android 8 dan 13 |
| --- | --- |
| Hanya klien Firebase | APK siap dipasang di Releases dengan label **Pre-release** |
| Kunci permanen terverifikasi, dengan atau tanpa Firebase | Rilis stabil. Tanpa Firebase hanya Jaringan yang berfungsi. |
| Keduanya belum tersedia | Hanya artefak build |
| Klien salah atau konfigurasi kunci tidak lengkap atau tidak valid | Workflow gagal sebelum publikasi |

Setiap prerelease memakai kunci sementara berbeda. Saat berganti versi atau pindah ke rilis stabil, aplikasi lama mungkin perlu dicopot sehingga pengaturan dan riwayat lokal terhapus. Putuskan FCM dahulu. Agar bisa memperbarui aplikasi langsung, siapkan kunci permanen **sebelum push pertama**.

#### Alternatif konfigurasi kunci manual

Untuk rilis bertanda tangan, gunakan keystore PKCS12 Anda sendiri dengan alias `notify` dan kata sandi yang sama untuk keystore dan kunci. Simpan cadangan privat. Jika ini distribusi baru, buat kunci di luar repositori.

```bash
keytool -genkeypair -keystore "$HOME/notify.p12" -storetype PKCS12 -alias notify -keyalg RSA -keysize 3072 -validity 10000
keytool -list -v -keystore "$HOME/notify.p12" -alias notify
```

Buka **Settings → Secrets and variables → Actions**. Isi **variable** `SIGNING_CERT_SHA256` dengan sidik jari SHA-256 sertifikat. Isi **secret** `NOTIFY_SIGNING` dengan kata sandi, tanda titik dua dan Base64 seluruh keystore dalam satu baris. Gunakan kata sandi tanpa spasi atau titik dua. Jika sudah login di GitHub CLI, jalankan perintah berikut dari folder Android.

```bash
read -rs -p 'Kata sandi keystore: ' PASS; echo
{ printf '%s:' "$PASS"; base64 < "$HOME/notify.p12" | tr -d '\r\n'; } | gh secret set NOTIFY_SIGNING
unset PASS
```

Push ke branch default atau mulai workflow baru. CI menambahkan nomor proses ke versi dasar dan menaikkan kode versi secara otomatis. Contohnya, proses ke-42 menghasilkan versi `1.1.2.42` dengan kode 54. Menjalankan ulang proses yang sama tidak menimpa rilis yang sudah ada. Pull request hanya menjalankan pengujian. Pantau **Actions → Android APK** dan unduh APK lewat **Releases**.
