# Notify setup without a terminal

[English](#english) · [Bahasa Indonesia](#bahasa-indonesia)

## English

Install the official APK, connect your own Firebase project and send your first notification over the internet. Your phone can use mobile data while the sender uses Wi-Fi. You can leave Notify’s local server off.

You’ll need an Android 8 or newer phone with Google Play services, a browser, a GitHub account and a Google account. A laptop makes the dashboard steps easier. You can skip installing Git, Node.js and Android Studio.

[Install](#1-install-notify) · [D1](#2-create-a-d1-database) · [Schema](#3-import-schemasql) · [Worker code](#4-copy-the-workerfcm-branch) · [Deploy](#5-create-a-cloudflare-worker) · [Firebase](#6-set-up-firebase) · [Secrets](#7-save-three-secrets) · [Register](#8-register-your-phone) · [Test](#9-send-your-first-notification) · [Troubleshooting](#troubleshooting)

### 1. Install Notify

1. On your phone, open the [latest Notify release](https://github.com/neoxr/notify/releases/latest). Under **Assets**, download the file named `Notify-v…apk`. Skip the **Source code** archives.
2. Open the APK and tap **Install**. If Android asks for permission to install apps from your browser, allow it temporarily. You can revoke that permission afterward.
3. Open Notify and tap **Allow notifications** on Home if shown. Grant access, then tap **Home → Send test notification**. Check the Android notification shade and the **History** tab.

This first test checks local notifications. Step 9 tests delivery over the internet.

### 2. Create a D1 database

1. [Sign up for Cloudflare](https://dash.cloudflare.com/sign-up), verify your email and open the [dashboard](https://dash.cloudflare.com/). Use the same Cloudflare account for D1 and the Worker.
2. Open **Storage & databases → D1 SQL Database** or search for **D1** in the dashboard. D1 uses SQLite.
3. Click **Create database**, name it `notify-push`, leave location selection on automatic and click **Create**.
4. Open the database and copy the **Database ID** from its overview. Save this UUID alongside the database name. The **Account ID** is a separate value.

### 3. Import schema.sql

You can run the entire schema in Cloudflare’s browser-based SQL editor.

1. Open [schema.sql on the worker/fcm branch](https://github.com/neoxr/notify/blob/worker/fcm/schema.sql). Click **Copy raw file** or open **Raw** and copy all the SQL.
2. In Cloudflare, open **D1 → notify-push → Console**, paste the SQL and click **Execute** or **Run**.
3. Refresh **Tables** or **Data**. Look for the `devices` table with columns `id`, `key_hash`, `token` and `updated_at`.

Run this query in the same editor. A new database should return `0` until you register a phone.

```sql
SELECT COUNT(*) AS device_count FROM devices;
```

### 4. Copy the worker/fcm branch

These steps give you a private copy of the Worker code. Future changes to the original repository won’t sync automatically.

1. Open the [worker/fcm branch](https://github.com/neoxr/notify/tree/worker/fcm). Check that the branch selector says **worker/fcm**, then choose **Code → Download ZIP**. You can also [download the Worker ZIP directly](https://github.com/neoxr/notify/archive/refs/heads/worker/fcm.zip).
2. Extract the archive. On GitHub, select [New repository](https://github.com/new), name it `notify-push`, choose **Private**, enable **Add a README** and click **Create repository**.
3. In your new repository, choose **Add file → Upload files**. Upload only `index.mjs`, `wrangler.toml` and `schema.sql` from the extracted folder. Click **Commit changes**. All three files should appear alongside the README at the repository root.
4. Open `wrangler.toml` in your copy and click the pencil icon. Fill in the two empty fields under `[[d1_databases]]`. Replace `YOUR_DATABASE_ID` with the UUID from step 2. Keep the quotes.

```toml
name = "notify-push"
main = "index.mjs"
compatibility_date = "2025-04-01"
workers_dev = true

[[d1_databases]]
binding = "DB"
database_name = "notify-push"
database_id = "YOUR_DATABASE_ID"
```

5. Click **Commit changes** and save to the default branch of your copy, usually `main`.

| Field | What to enter |
| --- | --- |
| `name` | Your Cloudflare Worker name. Choose an unused name to avoid replacing an existing Worker. |
| `database_name` | The exact database name from step 2. |
| `database_id` | Your D1 Database ID. |
| `binding` | Keep uppercase `DB`. The code uses `env.DB`. |

> Keep Firebase files, private keys and tokens out of GitHub, even in a private repository.

### 5. Create a Cloudflare Worker

1. In the same Cloudflare account, open **Workers & Pages → Create application → Workers**. Choose **Import a repository** or **Connect to Git**. If asked to set up a `workers.dev` subdomain, pick an available name.
2. Connect GitHub, grant access only to the private repository you created and select it.
3. Match **Project name** to `name` in `wrangler.toml`. Choose the branch containing the three files, usually `main`. Use the repository root for **Root directory**. Leave **Build command** empty and keep the default **Deploy command** of `npx wrangler deploy`. Cloudflare runs it for you.
4. Click **Save and deploy**. When deployment succeeds, open your Worker’s **Bindings** and check that the D1 binding named `DB` points to your database.
5. Under **Settings → Domains & Routes**, copy your production URL, for example `https://notify-push.example.workers.dev`. Append `/health` and open it in your browser.

Expect this response.

```json
{"ok":true,"receipts":true}
```

This confirms the Worker is reachable. Registration and delivery will test D1 and Firebase. Opening the base URL alone may return `Unknown endpoint`, which is normal.

### 6. Set up Firebase

1. Open the [Firebase console](https://console.firebase.google.com/) and choose **Create a project**. Name your project and follow the prompts. Google Analytics is optional.
2. In **Project overview**, click the Android icon or **Add app → Android**. Enter exactly `com.neoxr.notify` for **Android package name**. Choose any nickname. You can skip SHA-1 for this FCM setup. Click **Register app**.
3. Click **Download google-services.json** and save the file on your phone. You can download it again under **Project settings → General → Your apps**. The official APK already includes the SDK, so skip the Gradle instructions and select **Continue to console**.
4. Open the gear menu → **Project settings → Cloud Messaging**. Check that **Firebase Cloud Messaging API (V1)** is **Enabled**. If needed, choose **Manage API in Google Cloud Console**, confirm the project and click **Enable**.
5. In the same project, open **Project settings → Service accounts → Firebase Admin SDK**. The Node.js, Java, Python and Go options only change the sample code. Click **Generate new private key → Generate key**. Save the private JSON on a trusted computer.

| File | Where it goes | Project check |
| --- | --- | --- |
| `google-services.json` | Import into Notify on your phone | Look up `project_info.project_id`. |
| Admin SDK private JSON | Copy into a Cloudflare secret in step 7 | Its `project_id` must match the Android file. |

**Protect your Admin SDK key.** Never import it into Notify, upload it to an online JSON formatter or share it in chat.

### 7. Save three secrets

1. Use a password manager to generate **two different random values**, for example 48 letters and digits each without spaces. Save them as `REGISTER_TOKEN` and `WEBHOOK_TOKEN`. You create both tokens yourself.
2. Open **Cloudflare → Workers & Pages → your Worker → Settings → Variables and Secrets → Add**. Choose **Secret** for each entry in the production environment.

| Exact name | Value |
| --- | --- |
| `FIREBASE_SERVICE_ACCOUNT` | Open the private Admin SDK file in a local text editor. Copy the **entire JSON** from `{` to `}`, including `private_key`. Preserve the `\n` sequences. Do not add quotes or encode it in Base64. |
| `REGISTER_TOKEN` | The first random value, used to register your phone. |
| `WEBHOOK_TOKEN` | The second random value, used by the sender. |

3. Click **Save and deploy** or **Deploy**. Check that all three names appear in the active version. Keep your tokens in the password manager because Cloudflare hides their values after saving.

### 8. Register your phone

1. Open **Notify → Home → FCM → Import google-services.json**. Choose the Android file from step 6 and check the displayed project ID.
2. Under **Add Worker**, enter a **Name** and choose one emoji. Paste only the base HTTPS address in **Worker URL**, for example `https://notify-push.example.workers.dev`. Remove `/health` or any other path.
3. Verify the domain, then enter the value of `REGISTER_TOKEN` in **Registration token** without the `Bearer` prefix. If you edit the URL, enter the token again.
4. Tap **Register device**. On the device card, tap **Copy** to save the full URL ending in `/api/webhook/{id}` for the sender. Running the query from step 3 again should now show an increased device count.

### 9. Send your first notification

Use [Postman Desktop](https://www.postman.com/downloads/) locally without signing in, or use another trusted local HTTP client. Avoid public HTTP testing websites to protect your token.

1. Create an **HTTP Request**, choose **POST** and paste the full webhook URL copied from Notify.
2. Under **Authorization**, select **Bearer Token**. Enter only the value of `WEBHOOK_TOKEN`. Postman adds the `Bearer` prefix automatically.
3. Select **Body → raw → JSON** to set `Content-Type` to `application/json`. Paste this message.

```json
{
  "title": "Hello from the Worker",
  "message": "My first notification arrived!",
  "icon": "check"
}
```

4. Click **Send**. HTTP **202** with `"accepted": true` means Firebase accepted the request. Verify delivery in the Android notification shade and **History**. When testing again within 60 seconds, change the message so Notify’s duplicate filter lets it through.

### Troubleshooting

| Symptom | What to check |
| --- | --- |
| Deployment cannot find `index.mjs` | Check the selected branch and make sure the file is at the repository root alongside `wrangler.toml`. |
| `no such table: devices` or a database error | Check the Database ID and `DB` binding, then run step 3 on the connected database. |
| HTTP 401 | Use `REGISTER_TOKEN` for registration and `WEBHOOK_TOKEN` for sending. Remove extra spaces. |
| HTTP 404 | Copy the URL from the active device card again and use POST. |
| HTTP 410 | In FCM, tap **Test & refresh token** and retry. |
| HTTP 503 or `Invalid FIREBASE_SERVICE_ACCOUNT` | Check that the production secret contains the complete Admin SDK JSON. |
| HTTP 502 or `FCM rejected notification` | Verify both files belong to the same project, API V1 is enabled and the service account can send FCM messages. |
| HTTP 202 but no alert | Check History, notification permissions, Google Play services, internet access, rules and quiet hours. Try a different message. |

For more options, see the [full setup guide](../SETUP.md#english) and [Notify features](FEATURES.md).

---

## Bahasa Indonesia

[English](#english) · [Bahasa Indonesia](#bahasa-indonesia)

Pasang APK resmi, hubungkan proyek Firebase sendiri, lalu kirim notifikasi lewat internet. HP bisa memakai data seluler meskipun pengirim memakai Wi-Fi. Server lokal di Notify boleh tetap mati.

Siapkan HP Android 8 atau lebih baru dengan Google Play services, browser, akun GitHub dan akun Google. Untuk langkah di dashboard, layar laptop lebih nyaman. Tidak perlu membangun APK atau memasang Git, Node.js maupun Android Studio.

[Instal APK](#1-instal-notify) · [D1](#2-buat-database-d1) · [Skema](#3-impor-schemasql) · [Kode Worker](#4-salin-branch-workerfcm) · [Deploy](#5-buat-worker-di-cloudflare) · [Firebase](#6-siapkan-firebase) · [Secret](#7-simpan-tiga-secret) · [Hubungkan HP](#8-daftarkan-hp) · [Tes](#9-kirim-notifikasi-pertama) · [Kendala](#jika-belum-berhasil)

### 1. Instal Notify

1. Buka [rilis terbaru Notify](https://github.com/neoxr/notify/releases/latest) di HP. Di **Assets**, pilih berkas bernama `Notify-v…apk`. Lewati arsip **Source code**.
2. Buka APK dan pilih **Instal**. Jika Android meminta izin memasang aplikasi dari browser, izinkan sementara. Cabut kembali izin tersebut setelah instalasi selesai.
3. Buka Notify dan ketuk **Izinkan notifikasi** di Beranda jika muncul. Beri izin, lalu ketuk **Home → Send test notification**. Pastikan pesan muncul di panel notifikasi Android dan tab **History**.

Tes ini hanya memeriksa notifikasi lokal. Pengiriman lewat internet diuji di langkah 9.

### 2. Buat database D1

1. [Daftar di Cloudflare](https://dash.cloudflare.com/sign-up), verifikasi email, lalu masuk ke [dashboard](https://dash.cloudflare.com/). Pilih akun yang akan dipakai untuk database dan Worker.
2. Buka **Storage & databases → D1 SQL Database**. Jika menu sulit ditemukan, cari **D1** di dashboard. D1 menggunakan SQLite.
3. Pilih **Create database**, beri nama `notify-push`, biarkan lokasi otomatis, lalu pilih **Create**.
4. Buka database tersebut. Salin **Database ID** dari halaman ringkasan. Simpan bersama nama database. ID ini berbentuk UUID dan berbeda dari **Account ID**.

### 3. Impor schema.sql

Untuk skema kecil ini, cukup jalankan isi berkas melalui editor SQL di browser.

1. Buka [schema.sql dari branch worker/fcm](https://github.com/neoxr/notify/blob/worker/fcm/schema.sql). Klik **Copy raw file** atau buka **Raw** dan salin seluruh teks SQL.
2. Kembali ke database `notify-push` di Cloudflare. Buka **Console**, tempel SQL, lalu klik **Execute** atau **Run**.
3. Di **Tables** atau **Data**, muat ulang daftar tabel. Pastikan ada tabel `devices` dengan kolom `id`, `key_hash`, `token` dan `updated_at`. Tabel kosong sebelum HP didaftarkan.

Jika ingin mengecek lewat editor SQL yang sama, jalankan kueri ini. Hasil awal yang diharapkan adalah `0`.

```sql
SELECT COUNT(*) AS jumlah_perangkat FROM devices;
```

### 4. Salin branch worker/fcm

Cara ini menyalin kode Worker ke repositori privat lewat browser. Salinan ini tidak mengikuti perubahan di repositori asal secara otomatis.

1. Buka [branch worker/fcm](https://github.com/neoxr/notify/tree/worker/fcm). Pastikan pemilih branch menampilkan **worker/fcm**, lalu pilih **Code → Download ZIP**. [Unduh ZIP branch Worker langsung](https://github.com/neoxr/notify/archive/refs/heads/worker/fcm.zip).
2. Ekstrak ZIP. Buka [New repository](https://github.com/new) di GitHub, beri nama `notify-push`, pilih **Private**, centang **Add a README**, lalu klik **Create repository**.
3. Di repositori baru, pilih **Add file → Upload files**. Unggah hanya `index.mjs`, `wrangler.toml` dan `schema.sql` dari dalam folder hasil ekstraksi. Klik **Commit changes**. Ketiga berkas harus sejajar dengan README di halaman utama repositori.
4. Buka `wrangler.toml` di repositori privat tadi, lalu klik ikon pensil. Isi dua kolom kosong di bagian `[[d1_databases]]`. Ganti teks `GANTI_DENGAN_DATABASE_ID` di bawah dengan UUID dari langkah 2. Pertahankan tanda kutip.

```toml
name = "notify-push"
main = "index.mjs"
compatibility_date = "2025-04-01"
workers_dev = true

[[d1_databases]]
binding = "DB"
database_name = "notify-push"
database_id = "GANTI_DENGAN_DATABASE_ID"
```

5. Klik **Commit changes** dan simpan ke branch utama repositori privat, biasanya `main`.

| Kolom | Nilai yang dipakai |
| --- | --- |
| `name` | Nama Worker di Cloudflare. Jika nama tersebut sudah dipakai, pilih nama baru untuk menghindari penimpaan. |
| `database_name` | Nama database D1 persis seperti di langkah 2. |
| `database_id` | Database ID dari langkah 2. |
| `binding` | Tetap `DB` dengan huruf kapital karena kode mengakses `env.DB`. |

> Jangan unggah file Firebase, kunci privat, atau token ke GitHub. Simpan hanya konfigurasi Worker dan kode di repositori.

### 5. Buat Worker di Cloudflare

1. Di akun Cloudflare yang sama, buka **Workers & Pages → Create application → Workers**. Pilih **Import a repository** atau **Connect to Git**. Jika diminta membuat subdomain `workers.dev`, pilih nama yang tersedia.
2. Hubungkan GitHub. Berikan akses hanya ke repositori privat yang baru dibuat, lalu pilih repositori tersebut.
3. Samakan **Project name** dengan `name` di `wrangler.toml`. Pilih branch yang memuat tiga berkas tadi, biasanya `main`. Gunakan folder utama repositori sebagai **Root directory**. Biarkan **Build command** kosong dan pertahankan **Deploy command** bawaan Workers, yaitu `npx wrangler deploy`. Cloudflare menjalankannya otomatis.
4. Klik **Save and deploy**. Setelah berhasil, buka Worker → **Bindings**. Pastikan binding D1 bernama `DB` menunjuk ke database dari langkah 2.
5. Salin URL produksi dari **Settings → Domains & Routes**, misalnya `https://notify-push.contoh.workers.dev`. Buka URL tersebut dengan tambahan `/health` di browser.

Berikut respons yang diharapkan.

```json
{"ok":true,"receipts":true}
```

Respons ini memastikan Worker bisa diakses. Pemeriksaan D1 dan Firebase dilakukan saat pendaftaran dan pengiriman. Membuka alamat dasar tanpa `/health` bisa menghasilkan `Unknown endpoint`, dan itu normal.

### 6. Siapkan Firebase

1. Buka [Firebase Console](https://console.firebase.google.com/) → **Create a project**. Beri nama proyek dan ikuti petunjuk. Google Analytics boleh dinonaktifkan.
2. Di **Project overview**, klik ikon Android atau **Add app → Android**. Masukkan **Android package name** persis `com.neoxr.notify`. Nama panggilan bebas. SHA-1 boleh dikosongkan untuk setup FCM ini. Klik **Register app**.
3. Klik **Download google-services.json**. Simpan file ini di HP. File ini bisa diunduh lagi lewat **Project settings → General → Your apps**. Karena APK resmi sudah berisi SDK, lanjutkan melewati petunjuk Gradle sampai **Continue to console**.
4. Buka ikon roda gigi → **Project settings → Cloud Messaging**. Pastikan **Firebase Cloud Messaging API (V1)** berstatus **Enabled**. Jika belum, buka **Manage API in Google Cloud Console**, periksa nama proyek, lalu klik **Enable**.
5. Di proyek yang sama, buka **Project settings → Service accounts → Firebase Admin SDK**. Pilihan Node.js, Java, Python atau Go hanya mengubah contoh kode. Klik **Generate new private key → Generate key**. Simpan file JSON privat di perangkat tepercaya.

| Berkas | Tujuan | Cara memastikan proyek cocok |
| --- | --- | --- |
| `google-services.json` | Diimpor ke aplikasi Notify di HP | Lihat `project_info.project_id` |
| JSON privat Admin SDK | Disalin ke secret Cloudflare pada langkah 7 | Lihat `project_id`. Nilainya harus sama dengan proyek Android. |

**Jaga kerahasiaan kunci Admin SDK.** Jangan impor ke Notify, unggah ke layanan pemformat JSON, atau kirim melalui chat.

### 7. Simpan tiga secret

1. Gunakan generator di pengelola kata sandi untuk membuat **dua nilai acak berbeda**, misalnya masing-masing 48 huruf dan angka tanpa spasi. Simpan sebagai `REGISTER_TOKEN` dan `WEBHOOK_TOKEN`.
2. Buka Cloudflare → **Workers & Pages → nama Worker → Settings → Variables and Secrets → Add**. Pilih tipe **Secret** untuk setiap baris di bawah. Gunakan lingkungan produksi.

| Nama persis | Isi kolom Value |
| --- | --- |
| `FIREBASE_SERVICE_ACCOUNT` | Buka file privat Admin SDK dengan editor teks lokal. Salin **seluruh JSON** dari `{` sampai `}`, termasuk `private_key`. Pertahankan karakter `\n`, tanpa tambahan tanda kutip atau Base64. |
| `REGISTER_TOKEN` | Nilai acak pertama untuk mendaftarkan HP. |
| `WEBHOOK_TOKEN` | Nilai acak kedua untuk sistem pengirim notifikasi. |

3. Klik **Save and deploy** atau **Deploy**. Pastikan versi aktif memuat ketiga nama secret. Simpan token asli di pengelola kata sandi karena nilai secret disembunyikan setelah disimpan.

### 8. Daftarkan HP

1. Buka **Notify → Home → FCM → Import google-services.json**. Pilih file Android dari langkah 6 dan periksa ID proyek yang tampil.
2. Pada **Add Worker**, isi **Name** dan pilih satu emoji. Isi **Worker URL** dengan alamat HTTPS utama Worker, misalnya `https://notify-push.contoh.workers.dev`. Hapus `/health` atau path lain.
3. Periksa domain, lalu isi **Registration token** dengan nilai `REGISTER_TOKEN` tanpa awalan `Bearer`. Jika URL berubah, isikan kembali token.
4. Ketuk **Register device**. Pada kartu perangkat, ketuk **Copy** untuk menyalin URL lengkap yang berakhir dengan `/api/webhook/{id}`. Simpan URL ini untuk pengirim. Ulangi kueri pada langkah 3 untuk memastikan jumlah perangkat bertambah.

### 9. Kirim notifikasi pertama

Gunakan [Postman Desktop](https://www.postman.com/downloads/) dalam mode lokal tanpa masuk akun, atau klien HTTP lokal tepercaya. Hindari situs penguji HTTP publik agar token tidak bocor.

1. Buat **HTTP Request** baru. Pilih **POST** lalu tempel URL webhook lengkap yang disalin dari Notify.
2. Di **Authorization**, pilih **Bearer Token**. Masukkan nilai asli `WEBHOOK_TOKEN` saja. Postman menambahkan awalan `Bearer` secara otomatis.
3. Pilih **Body → raw → JSON** agar `Content-Type` menjadi `application/json`. Tempel pesan berikut.

```json
{
  "title": "Halo dari Worker",
  "message": "Notifikasi pertama saya berhasil masuk!",
  "icon": "check"
}
```

4. Klik **Send**. HTTP **202** dengan `"accepted": true` berarti Firebase menerima permintaan. Pastikan pesan benar-benar muncul di panel notifikasi HP dan **History**. Untuk mencoba lagi dalam 60 detik, ubah isi pesan karena Notify dapat mengabaikan duplikat.

### Jika belum berhasil

| Gejala | Yang perlu diperiksa |
| --- | --- |
| Deploy gagal menemukan `index.mjs` | Pastikan Worker menggunakan branch salinan yang benar dan berkas berada di folder utama bersama `wrangler.toml`. |
| `no such table: devices` atau error database | Cocokkan Database ID dan binding `DB`, lalu jalankan langkah 3 pada database yang terhubung. |
| HTTP 401 | Saat daftar gunakan `REGISTER_TOKEN`. Saat kirim gunakan `WEBHOOK_TOKEN`. Pastikan token tidak mengandung spasi tambahan. |
| HTTP 404 | Untuk pengiriman, salin ulang URL dari kartu perangkat aktif. Gunakan POST. |
| HTTP 410 | Di FCM, ketuk **Test & refresh token** lalu coba lagi. |
| HTTP 503 atau `Invalid FIREBASE_SERVICE_ACCOUNT` | Periksa isi lengkap JSON privat Admin SDK di secret produksi. |
| HTTP 502 atau `FCM rejected notification` | Pastikan kedua JSON berasal dari proyek yang sama, API V1 aktif dan akun layanan berizin mengirim pesan FCM. |
| HTTP 202 tetapi HP diam | Periksa History, izin notifikasi, Google Play services, koneksi internet, aturan dan jam senyap. Coba pesan berbeda. |

Untuk opsi lain, lihat [panduan lengkap](../SETUP.md#bahasa-indonesia) dan [fitur Notify](FEATURES.md).
