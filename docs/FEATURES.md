# Notify 1.4

[English](#english) · [Bahasa Indonesia](#bahasa-indonesia)

## English

### New in 1.4

Install over v1.3.3 or the local v1.3.4 build. Back up before upgrading. History, Trash, templates, counters and new scheduled alerts use AES-GCM with an Android Keystore key. The app migrates existing local history on first launch. Uninstalling removes the key. **Backup** is the portable encrypted copy of settings and optional active history. It excludes Trash, separate large attachments, templates, sounds, counters and device keys.

- **Security & privacy → Sensitive masking** is off by default. Turning it on hides common emails, number sequences and labeled secrets in new notifications, spoken text, Home and History. It hides pictures, action buttons and raw content on those surfaces. The filter is heuristic. Previously posted notifications, the JSON editor, source data and exports can still contain original values. **Lock when screen turns off** requires an active App Lock.
- **History → Filter** includes date boundaries, Bookmarks and Trash. Expand a row to bookmark, save the displayed image or snooze for 5, 10, 30 or 60 minutes. Snooze uses Android WorkManager and may run later in battery saver mode. Manual deletions move up to 100 recent entries to Trash for seven days. Automatic expiry and capacity pruning are permanent. To restore an expired entry, first increase the retention period and make room. **History & storage → Exclude pins from auto-clear** protects pins from age-based removal.
- **Statistics** shows on-device attempts, deliveries, failures and suppressed duplicates since 1.4. Choose daily, weekly or monthly periods and filter by source. Use distinct names for Workers. A delivery means Android accepted the notification. FCM latency in History uses the Worker timestamp or Firebase send time and depends on clock accuracy.
- **Rules & quiet hours** includes a default timeout in seconds and source grouping. Payload `timeout` overrides the default and `group` overrides `category`. Use `large_icon` for an HTTPS or Base64 picture beside the text. The small Android status icon still uses a built-in name such as `check`. Image host restrictions apply to both images.
- **Developer tools → Payload templates** stores up to 20 named examples. Load an example by tapping its name. Image previews explain failures. Save the rendered image to Pictures/Notify on Android 10+ or choose a destination on older devices.
- **Home → FCM** lets each Worker use its own local sound. To manage topics, rotate device keys, broadcast or monitor heartbeats, deploy the [1.4 Worker](https://github.com/neoxr/notify/blob/worker/fcm/API.md#english) with its five-minute cron. A monitored server sends the heartbeat. The phone never polls.

Update over 1.2.4 with **Settings → About → Check for updates**. Existing LAN and Firebase client settings are retained. If you registered a Worker on 1.2.4, the registration migrates when you add, pause or remove a connection. The phone uses one active Firebase project at a time. Connect up to 16 different Worker origins backed by the same project, each with a separate D1 database. Pause delivery locally with the switch. Disconnect all Workers before switching projects. Import another Android client to save profiles. Reconnect each Worker with its registration token after switching back.

Use one emoji per Worker, including flags or joined emoji. **Home → FCM** accepts a camera photo or image file of a QR code containing an HTTPS origin or JSON such as `{"url":"https://example.workers.dev","name":"Shop"}`. An optional `registration` field fills the private token. Keep codes containing a token private. Check the destination before connecting. The Android client file is still required. The diagnostics button synchronizes the current Firebase token with registered Workers. Successful synchronization confirms registration, not end-to-end message delivery.

**Settings → History & storage** offers Never, 1, 3 (default), 7, 14 or 30 days and a separate limit of 50, 100, 200 (default), 500 or 1,000 entries. Cleanup runs when opening the app, changing history and periodically through Android WorkManager. Pins take priority within the limit. The Home counts cover retained records. In History search by text, source or YYYY-MM-DD, filter, select multiple items, or swipe horizontally to reveal actions. **Clear all** keeps pinned entries unless **Include pinned notifications** is enabled. Tap a row marked **Image** to load its picture. **Read all** marks the entire history as read, including items hidden by filters, without sending opened receipts. Replay creates a new local alert immediately. JSON and CSV exports are unencrypted. Protect them as private data.

**Backup** lets you include LAN credentials, Firebase and Worker profiles, rules and optionally history. History merges by entry ID and is subject to the imported limits. App settings are included. The maximum encrypted file size is 8 MiB. Disable history export if the backup exceeds this. Audio files, device IDs, messaging tokens, registration secrets and lock codes remain local. Import only trusted backups and verify the settings before confirming.

**Settings → Security & privacy** supports no lock, a six-digit PIN, password, a continuous swipe through at least four distinct dots, device credentials and Android biometric prompts (Android 9+ with supported hardware). Device credentials are the fallback for biometrics. Verify the chosen device method during setup. A six-digit PIN submits on the sixth digit. Lift your finger after connecting at least four dots to submit a pattern. Passwords still use **Unlock**. For older variable-length PINs, use **Done** on the keyboard.

**Forgot PIN, password or pattern?** Tap the recovery link and confirm the Android screen lock. This replaces the app code with device credentials and keeps local data. Choose a new code under **Settings → Security & privacy**. Anyone who knows the phone’s screen lock can use this option. Without a secure device lock, recovery is unavailable. Keep an encrypted backup.

**Network → Keep LAN awake** is off by default to save battery. Turn it on if Android delays local webhooks while the screen is off. It does not affect FCM.

**Lock timing.** The timer starts when the activity stops. New locks default to five minutes. Changing the timer saves immediately without replacing the credential. Cold starts always require authentication when enabled. Locking also blocks screenshots. Local history encryption is independent of App Lock. Enable private notifications separately. Use the LAN IP list for exact addresses, separated by commas. A rate of 0 disables the per-connection minute limit. Rotating the LAN token requires changing your senders.

**Settings → Appearance** controls system font, size, card shape (Soft by default), AMOLED black and widget preview. Add the widget from your launcher. It hides titles when app lock or private notifications are active.

**Settings → Developer tools** validates a JSON object, previews the rendered title and body, sends a local test and generates examples in cURL, JavaScript, PHP, Python and Go. Replace WEBHOOK_TOKEN with your own sender credential. Never put Firebase Admin keys on a phone.

### Example

```json
{
  "id": "order-42",
  "title": "Order #42",
  "message": "Packing",
  "priority": "high",
  "icon": "check",
  "color": "#22C55E",
  "sound": "default",
  "vibrate": [0,200,100,200],
  "group": "orders",
  "progress": {"current":75,"max":100},
  "persistent": false,
  "timeout": 60,
  "image": "https://example.org/order.png",
  "actions": [
    {"type":"url","label":"Details","value":"https://example.org/orders/42"},
    {"type":"copy","label":"Copy","value":"order-42"}
  ],
  "tts": "Order forty two is being packed",
  "receipt": true
}
```

- The same sender and id replace the visible alert. History keeps each delivery. Priority accepts low, normal, high or max. Icons include bell, chat, check, alert, star and download. Use silent or default for sound, or omit it for the selected local audio. Vibration alternates pauses and pulses in milliseconds. Timeout is in seconds. Android controls grouping, sound, ongoing notification dismissal and channel settings.
- In **Rules & quiet hours**, filters use case-insensitive source and payload substrings. First match wins. Quiet hours use the local clock, with equal start and end meaning all day. They mute sound, vibration and speech. Duplicate suppression is on by default. It compares identical payloads from the same source during the last 60 seconds in retained history.
- Enable scheduling before sending a future `schedule` field such as `"2030-02-01T10:00:00Z"` (choose a time within the next 365 days), Unix seconds or milliseconds. Android schedules best-effort local delivery with WorkManager, up to 200 queued alerts of 64 KiB each. Battery restrictions may delay alerts. Keep total FCM data under 4 KB.
- Enable action buttons and approve exact HTTPS image hosts in **Security & privacy**. Only trust your own endpoints. Notify loads HTTPS images on the phone on delivery and again when expanding a History entry. The same host list, 2 MiB limit and no-redirect rule apply to both.
- The `image` field also accepts standard Base64 or a data URI such as `data:image/png;base64,…` (PNG, JPEG or WebP). Inline images need no trusted host. Use HTTPS for photos over FCM because the Worker limits the whole FCM data object to 4,000 bytes. LAN accepts up to 1 MiB per request including Base64 overhead. Scheduled requests are limited to 64 KiB. For inline payloads over 65,536 characters, the original is stored separately on the device until the entry is removed. This separate attachment is excluded from exports and backups. Up to three buttons can open HTTPS links or copy text.
- **Text to Speech** is off initially. Android's active speech engine supplies voices. Some voices use the network. Select an installed offline voice for private content. When enabled, ordinary messages follow the title and body switches. A string in tts replaces spoken content, and false skips speech. New speech replaces the previous utterance. Headset mode checks connected outputs at playback start. Background speech can depend on device restrictions.
- To request delivery reports, deploy the updated [Worker](https://github.com/neoxr/notify/tree/worker/fcm), enable receipts under Security & privacy and include receipt true. GET /api/receipt/{device}/{event} with the sender bearer token, using the event from the webhook response. Received and opened are device-reported Unix milliseconds, or null. They do not prove a person read a message. Old Workers continue to support regular messages.

## Bahasa Indonesia

### Fitur baru 1.4

Pasang langsung di atas v1.3.3 atau APK lokal v1.3.4. Buat cadangan sebelum memperbarui. Riwayat, Sampah, templat, statistik dan notifikasi terjadwal baru memakai AES-GCM dengan kunci Android Keystore. Aplikasi memindahkan riwayat lama saat pertama dibuka. Menghapus aplikasi juga menghapus kunci. **Cadangan** menyimpan pengaturan dan riwayat aktif opsional dalam berkas terenkripsi. Sampah, lampiran besar terpisah, templat, suara, statistik dan kunci perangkat tidak ikut.

- **Keamanan dan privasi → Samarkan data sensitif** secara bawaan mati. Saat aktif, email, deretan angka dan kode berlabel disamarkan pada notifikasi baru, suara TTS, Beranda dan Riwayat. Gambar, tombol aksi dan data mentah juga disembunyikan di tampilan tersebut. Filter tidak selalu mengenali semua data sensitif. Notifikasi lama, editor JSON, data sumber dan ekspor masih bisa memuat nilai asli. **Kunci saat layar mati** memerlukan kunci aplikasi yang aktif.
- **Riwayat → Filter** menyediakan rentang tanggal, Markah dan Sampah. Buka entri untuk menandai, menyimpan gambar atau menunda pengingat 5, 10, 30 atau 60 menit. Penghemat baterai bisa menunda pengingat WorkManager. Penghapusan manual menyimpan maksimal 100 entri terbaru di Sampah selama tujuh hari. Penghapusan otomatis karena umur dan batas jumlah bersifat permanen. Untuk memulihkan entri kedaluwarsa, naikkan masa simpan dan sediakan ruang. Aktifkan **Riwayat dan penyimpanan → Kecualikan pin dari hapus otomatis** agar umur entri yang disematkan diabaikan.
- **Statistik** menampilkan jumlah percobaan, keberhasilan, kegagalan dan duplikat sejak 1.4. Pilih periode harian, mingguan atau bulanan dan filter berdasarkan sumber. Gunakan nama berbeda untuk setiap Worker. Status terkirim berarti Android menerima notifikasi. Latensi FCM memakai waktu pengiriman Worker atau Firebase dan dipengaruhi ketepatan jam.
- **Aturan dan jam senyap** mengatur waktu penutupan dalam detik dan pengelompokan per sumber. Nilai `timeout` di payload menggantikan pengaturan bawaan dan `group` lebih diutamakan daripada `category`. Gunakan `large_icon` untuk gambar HTTPS atau Base64 di samping teks. Ikon kecil di bilah status tetap memakai nama bawaan seperti `check`.
- **Alat pengembang → Templat payload** menyimpan hingga 20 contoh. Ketuk nama untuk memuat contoh. Pratinjau gambar menampilkan alasan kegagalan. Simpan gambar yang tampil ke Pictures/Notify di Android 10+ atau pilih lokasi pada versi sebelumnya.
- **Beranda → FCM** menyediakan pilihan suara lokal tiap Worker. Untuk langganan topik, rotasi kunci, broadcast dan heartbeat, deploy [Worker 1.4](https://github.com/neoxr/notify/blob/worker/fcm/API.md#bahasa-indonesia) beserta cron lima menit. Server yang dipantau mengirim sinyal. HP tidak melakukan polling.

Pasang di atas v1.2.4 lewat **Pengaturan → Tentang → Cek pembaruan**. Di **Beranda → FCM**, gunakan hingga 16 alamat Worker berbeda dengan proyek Firebase yang sama dan D1 terpisah. Sakelar menjeda penerimaan lokal. Putuskan semua Worker sebelum berganti proyek Firebase. Impor klien Android lain untuk menyimpan profil. Saat berpindah kembali, hubungkan Worker dengan token pendaftaran. Gunakan tepat satu emoji untuk setiap Worker. QR dapat berisi alamat HTTPS atau JSON `{"url":"https://example.workers.dev","name":"Toko"}`. Kolom opsional `registration` berisi token rahasia. Periksa domain sebelum menghubungkan. Sinkronisasi token menguji registrasi. Uji pengiriman dengan webhook sungguhan.

Di **Riwayat dan penyimpanan**, pilih Tidak pernah, 1, 3 (bawaan), 7, 14 atau 30 hari. Batas jumlah terpisah, yaitu 50, 100, 200 (bawaan), 500 atau 1.000 entri. Pembersihan berjalan saat aplikasi dibuka, riwayat berubah, dan berkala melalui WorkManager. Pin diprioritaskan dalam batas jumlah. Statistik memakai entri yang masih tersimpan. Cari judul, pesan, sumber atau tanggal YYYY-MM-DD. Geser kartu untuk melihat aksi atau pilih beberapa entri sekaligus. **Hapus semua** mempertahankan entri yang disematkan kecuali opsi **Sertakan notifikasi yang disematkan** aktif. Ketuk entri bertanda **Gambar** untuk melihat gambarnya. **Baca semua** menandai seluruh riwayat sebagai sudah dibaca termasuk entri di luar filter, tanpa mengirim laporan pembukaan. Pemutaran ulang mengirim notifikasi lokal langsung. Ekspor JSON dan CSV tidak terenkripsi.

Di **Cadangan**, pilih LAN, profil Firebase dan Worker, aturan dan riwayat opsional. Pengaturan aplikasi selalu disertakan. Batas file 8 MiB. Riwayat digabung berdasarkan ID dan batas yang diimpor. Kode kunci, token perangkat, identitas perangkat, token pendaftaran dan audio lokal tidak ikut. Hanya impor berkas tepercaya.

**Keamanan dan privasi** menyediakan tanpa kunci, PIN enam angka, sandi, pola yang digeser melewati minimal empat titik, kredensial perangkat, atau biometrik pada Android 9+ yang mendukungnya. Kunci perangkat menjadi cadangan untuk biometrik. PIN enam angka langsung diperiksa saat angka terakhir diisi. Pola diperiksa saat jari diangkat setelah melewati minimal empat titik. Sandi tetap memakai tombol **Buka kunci**. Untuk PIN lama dengan panjang bervariasi, tekan **Selesai** pada keyboard.

**Lupa PIN, sandi, atau pola?** Ketuk tautan pemulihan dan verifikasi kunci layar Android. Kunci perangkat akan menggantikan kode aplikasi tanpa menghapus data lokal. Atur kode baru di **Pengaturan → Keamanan dan privasi**. Siapa pun yang mengetahui kunci layar HP bisa memakai fitur ini. Pemulihan tidak tersedia tanpa kunci layar yang aman. Simpan cadangan terenkripsi.

**Jaringan → Jaga koneksi LAN tetap aktif** secara bawaan mati untuk menghemat baterai. Aktifkan jika webhook lokal terlambat saat layar mati. FCM tidak terpengaruh.

**Waktu penguncian.** Waktu penguncian bawaan lima menit dan bisa diubah langsung tanpa menyetel ulang kunci. Timer dimulai saat aktivitas berhenti dan aplikasi yang baru dijalankan selalu meminta autentikasi jika kunci aktif. Kunci memblokir tangkapan layar dan melindungi antarmuka. Enkripsi riwayat bekerja terpisah dari kunci aplikasi. Aktifkan privasi layar kunci secara terpisah. Daftar IP LAN menggunakan alamat persis dipisahkan koma. Batas 0 berarti tanpa pembatasan. Perbarui token di pengirim setelah mengganti token LAN.

**Tampilan** mengatur font, ukuran, sudut kartu (bawaan Soft), AMOLED dan pratinjau widget. Tambahkan widget dari layar utama. Judul disembunyikan saat kunci atau notifikasi privat aktif.

Di **Alat pengembang**, tempel [contoh JSON](#example) untuk memvalidasi, memformat, melihat pratinjau dan mencoba notifikasi. Pilih contoh cURL, JavaScript, PHP, Python atau Go. Ganti WEBHOOK_TOKEN dengan token pengirim. Jangan simpan kunci Admin SDK di HP.

- ID yang sama dari sumber yang sama memperbarui notifikasi. Riwayat menyimpan setiap pengiriman. Gunakan priority low, normal, high atau max. Untuk sound pilih silent, default, atau hilangkan agar audio lokal dipakai. Durasi getaran dalam milidetik, timeout dalam detik. Android mengatur perilaku kanal, grup dan notifikasi persisten.
- **Aturan dan jam senyap** memakai aturan pertama yang cocok dengan sumber dan isi. Jam mulai dan selesai yang sama berarti sepanjang hari. Mode senyap mematikan suara, getar dan TTS. Pencegahan duplikat aktif secara bawaan dan memeriksa pesan identik dari sumber sama selama 60 detik.
- Aktifkan penjadwalan lalu tambahkan schedule berupa waktu ISO 8601 UTC atau Unix detik/milidetik dalam 365 hari mendatang. WorkManager dapat menunda sesuai kondisi baterai. Maksimal 200 antrean lokal, masing-masing 64 KiB. Data FCM harus di bawah 4 KB.
- Aktifkan tombol aksi dan daftar host gambar HTTPS tepercaya di **Keamanan dan privasi**. Notify mengunduh gambar HTTPS saat pesan masuk dan saat entri riwayat dibuka. Keduanya memakai daftar host yang sama, maksimal 2 MiB tanpa pengalihan.
- Kolom `image` juga menerima Base64 standar atau data URI seperti `data:image/png;base64,…` (PNG, JPEG, WebP). Base64 tidak perlu daftar host. Gunakan HTTPS untuk foto lewat FCM karena Worker membatasi seluruh data FCM hingga 4.000 byte. Permintaan LAN maksimal 1 MiB termasuk Base64. Pesan terjadwal maksimal 64 KiB. Jika payload dengan Base64 melebihi 65.536 karakter, data asli disimpan terpisah di perangkat sampai entri dihapus. Lampiran terpisah ini tidak ikut diekspor atau dicadangkan. Maksimal tiga tombol HTTPS atau salin.
- TTS awalnya mati. Pilih suara offline jika isi pesan bersifat pribadi. Nilai tts berupa teks menggantikan judul dan pesan, false melewati pembacaan. Suara baru menggantikan yang sebelumnya. Mode headset memeriksa perangkat terhubung saat pembacaan dimulai. Android dapat membatasi pembacaan di latar belakang.
- Untuk laporan penerimaan, pasang [Worker terbaru](https://github.com/neoxr/notify/tree/worker/fcm), aktifkan laporan di aplikasi dan kirim receipt true. Gunakan event dari respons untuk GET /api/receipt/{device}/{event} dengan Bearer WEBHOOK_TOKEN. Nilai received dan opened berasal dari laporan HP dalam milidetik Unix atau null. Worker lama tetap dapat mengirim pesan biasa.
