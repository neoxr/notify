# Notify tanpa terminal

Pasang APK resmi, hubungkan Firebase milik Anda, lalu kirim notifikasi lewat internet. HP bisa memakai data seluler meskipun pengirim memakai Wi-Fi. Server lokal di Notify boleh tetap mati.

Siapkan HP Android 8 atau lebih baru dengan Google Play services, browser, akun GitHub dan akun Google. Untuk langkah di dashboard, layar laptop lebih nyaman. Anda tidak perlu membangun APK atau memasang Git, Node.js maupun Android Studio.

[Instal APK](#1-instal-notify) · [D1](#2-buat-database-d1) · [Skema](#3-impor-schemasql) · [Kode Worker](#4-salin-branch-workerfcm) · [Deploy](#5-buat-worker-di-cloudflare) · [Firebase](#6-siapkan-firebase) · [Secret](#7-simpan-tiga-secret) · [Hubungkan HP](#8-daftarkan-hp) · [Tes](#9-kirim-notifikasi-pertama)

## 1. Instal Notify

1. Buka [rilis terbaru Notify](https://github.com/neoxr/notify/releases/latest) di HP. Di **Assets**, pilih berkas bernama `Notify-v…apk`. Lewati arsip **Source code**.
2. Buka APK dan pilih **Instal**. Jika Android meminta izin memasang aplikasi dari browser, izinkan sementara. Anda bisa mencabutnya lagi sesudah instalasi.
3. Buka Notify, izinkan notifikasi, lalu ketuk **Home → Send test notification**. Pastikan pesan muncul di panel notifikasi Android dan tab **History**.

Tes ini hanya memeriksa notifikasi lokal. Pengiriman lewat internet diuji di langkah 9.

## 2. Buat database D1

1. [Daftar di Cloudflare](https://dash.cloudflare.com/sign-up), verifikasi email, lalu masuk ke [dashboard](https://dash.cloudflare.com/). Pilih akun yang akan dipakai untuk database dan Worker.
2. Buka **Storage & databases → D1 SQL Database**. Anda juga bisa mencari **D1** di dashboard. D1 menggunakan SQLite.
3. Pilih **Create database**, beri nama `notify-push`, biarkan lokasi otomatis, lalu pilih **Create**.
4. Buka database tersebut. Salin **Database ID** dari halaman ringkasan. Simpan bersama nama database. ID ini berbentuk UUID dan berbeda dari **Account ID**.

## 3. Impor schema.sql

Untuk skema kecil ini, cukup jalankan isi berkas melalui editor SQL di browser.

1. Buka [schema.sql dari branch worker/fcm](https://github.com/neoxr/notify/blob/worker/fcm/schema.sql). Klik **Copy raw file** atau buka **Raw** dan salin seluruh teks SQL.
2. Kembali ke database `notify-push` di Cloudflare. Buka **Console**, tempel SQL, lalu klik **Execute** atau **Run**.
3. Di **Tables** atau **Data**, muat ulang daftar tabel. Pastikan ada tabel `devices` dengan kolom `id`, `key_hash`, `token` dan `updated_at`. Tabel kosong sebelum HP didaftarkan.

Jika ingin mengecek lewat editor SQL yang sama, jalankan kueri ini. Hasil awal yang diharapkan adalah `0`.

```sql
SELECT COUNT(*) AS jumlah_perangkat FROM devices;
```

## 4. Salin branch worker/fcm

Cara ini menyalin kode Worker ke repositori privat lewat browser. Salinan ini tidak mengikuti perubahan di repositori asal secara otomatis.

1. Buka [branch worker/fcm](https://github.com/neoxr/notify/tree/worker/fcm). Pastikan pemilih branch menampilkan **worker/fcm**, lalu pilih **Code → Download ZIP**. [Unduh ZIP branch Worker langsung](https://github.com/neoxr/notify/archive/refs/heads/worker/fcm.zip).
2. Ekstrak ZIP. Buka [New repository](https://github.com/new) di GitHub, beri nama `notify-push`, pilih **Private**, centang **Add a README**, lalu klik **Create repository**.
3. Di repositori baru, pilih **Add file → Upload files**. Unggah hanya `index.mjs`, `wrangler.toml` dan `schema.sql` dari dalam folder hasil ekstraksi. Klik **Commit changes**. Ketiga berkas harus sejajar dengan README di halaman utama repositori.
4. Buka `wrangler.toml` di repositori Anda, lalu klik ikon pensil. Isi dua kolom kosong di bagian `[[d1_databases]]`. Ganti teks `GANTI_DENGAN_DATABASE_ID` di bawah dengan UUID dari langkah 2. Pertahankan tanda kutip.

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

5. Klik **Commit changes** dan simpan ke branch utama salinan Anda, biasanya `main`.

| Kolom | Nilai yang dipakai |
| --- | --- |
| `name` | Nama Worker di Cloudflare. Jika sudah dipakai di akun Anda, pilih nama baru untuk menghindari penimpaan. |
| `database_name` | Nama database D1 persis seperti di langkah 2. |
| `database_id` | Database ID dari D1 milik Anda. |
| `binding` | Tetap `DB` dengan huruf kapital karena kode mengakses `env.DB`. |

> Jangan unggah file Firebase, kunci privat, atau token ke GitHub. Simpan hanya konfigurasi Worker dan kode di repositori.

## 5. Buat Worker di Cloudflare

1. Di akun Cloudflare yang sama, buka **Workers & Pages → Create application → Workers**. Pilih **Import a repository** atau **Connect to Git**. Jika diminta membuat subdomain `workers.dev`, pilih nama yang tersedia.
2. Hubungkan GitHub. Berikan akses hanya ke repositori privat yang Anda buat, lalu pilih repositori tersebut.
3. Samakan **Project name** dengan `name` di `wrangler.toml`. Pilih branch yang memuat tiga berkas tadi, biasanya `main`. Gunakan folder utama repositori sebagai **Root directory**. Biarkan **Build command** kosong dan pertahankan **Deploy command** bawaan Workers, yaitu `npx wrangler deploy`. Cloudflare menjalankannya otomatis.
4. Klik **Save and deploy**. Setelah berhasil, buka Worker → **Bindings**. Pastikan binding D1 bernama `DB` menunjuk ke database Anda.
5. Salin URL produksi dari **Settings → Domains & Routes**, misalnya `https://notify-push.contoh.workers.dev`. Buka URL tersebut dengan tambahan `/health` di browser.

Respons yang diharapkan:

```json
{"ok":true,"receipts":true}
```

Respons ini memastikan Worker bisa diakses. Pemeriksaan D1 dan Firebase dilakukan saat pendaftaran dan pengiriman. Membuka alamat dasar tanpa `/health` bisa menghasilkan `Unknown endpoint`, dan itu normal.

## 6. Siapkan Firebase

1. Buka [Firebase Console](https://console.firebase.google.com/) → **Create a project**. Beri nama proyek dan ikuti petunjuk. Google Analytics boleh dinonaktifkan.
2. Di **Project overview**, klik ikon Android atau **Add app → Android**. Masukkan **Android package name** persis `com.neoxr.notify`. Nama panggilan bebas. SHA-1 boleh dikosongkan untuk setup FCM ini. Klik **Register app**.
3. Klik **Download google-services.json**. Simpan file ini di HP. Anda bisa mengunduhnya lagi lewat **Project settings → General → Your apps**. Karena APK resmi sudah berisi SDK, lanjutkan melewati petunjuk Gradle sampai **Continue to console**.
4. Buka ikon roda gigi → **Project settings → Cloud Messaging**. Pastikan **Firebase Cloud Messaging API (V1)** berstatus **Enabled**. Jika belum, buka **Manage API in Google Cloud Console**, periksa nama proyek, lalu klik **Enable**.
5. Di proyek yang sama, buka **Project settings → Service accounts → Firebase Admin SDK**. Pilihan Node.js, Java, Python atau Go hanya mengubah contoh kode. Klik **Generate new private key → Generate key**. Simpan file JSON privat di perangkat tepercaya.

| Berkas | Tujuan | Cara memastikan proyek cocok |
| --- | --- | --- |
| `google-services.json` | Diimpor ke aplikasi Notify di HP | Lihat `project_info.project_id` |
| JSON privat Admin SDK | Disalin ke secret Cloudflare pada langkah 7 | Lihat `project_id`. Nilainya harus sama dengan proyek Android. |

**Jaga kerahasiaan kunci Admin SDK.** Jangan impor ke Notify, unggah ke layanan pemformat JSON, atau kirim melalui chat.

## 7. Simpan tiga secret

1. Gunakan generator di pengelola kata sandi untuk membuat **dua nilai acak berbeda**, misalnya masing-masing 48 huruf dan angka tanpa spasi. Simpan sebagai `REGISTER_TOKEN` dan `WEBHOOK_TOKEN`. Anda membuat keduanya sendiri.
2. Buka Cloudflare → **Workers & Pages → Worker Anda → Settings → Variables and Secrets → Add**. Pilih tipe **Secret** untuk setiap baris di bawah. Gunakan lingkungan produksi.

| Nama persis | Isi kolom Value |
| --- | --- |
| `FIREBASE_SERVICE_ACCOUNT` | Buka file privat Admin SDK dengan editor teks lokal. Salin **seluruh JSON** dari `{` sampai `}`, termasuk `private_key`. Pertahankan karakter `\n`, tanpa tambahan tanda kutip atau Base64. |
| `REGISTER_TOKEN` | Nilai acak pertama untuk mendaftarkan HP. |
| `WEBHOOK_TOKEN` | Nilai acak kedua untuk sistem pengirim notifikasi. |

3. Klik **Save and deploy** atau **Deploy**. Pastikan versi aktif memuat ketiga nama secret. Simpan token asli di pengelola kata sandi karena nilai secret disembunyikan setelah disimpan.

## 8. Daftarkan HP

1. Buka **Notify → Home → FCM → Import google-services.json**. Pilih file Android dari langkah 6 dan periksa ID proyek yang tampil.
2. Pada **Add Worker**, isi **Name** dan pilih satu emoji. Isi **Worker URL** dengan alamat dasar HTTPS milik Anda, misalnya `https://notify-push.contoh.workers.dev`. Hapus `/health` atau path lain.
3. Periksa domain, lalu isi **Registration token** dengan nilai `REGISTER_TOKEN` tanpa awalan `Bearer`. Jika Anda mengubah URL, isikan kembali token.
4. Ketuk **Register device**. Pada kartu perangkat, ketuk **Copy** untuk menyalin URL lengkap yang berakhir dengan `/api/webhook/{id}`. Simpan URL ini untuk pengirim. Jika Anda mengulang kueri langkah 3, jumlah perangkat sekarang seharusnya bertambah.

## 9. Kirim notifikasi pertama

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

## Jika belum berhasil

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
