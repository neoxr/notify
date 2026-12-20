# FCM sharing & LAN chat

[English](#english) · [Bahasa Indonesia](#bahasa-indonesia)

## English

Use Notify 1.6.0 or later on both phones. Deploy [worker/fcm](https://github.com/neoxr/notify/tree/worker/fcm) with the existing D1 binding and secrets. GET `/health` should include `"sharing":true`. The Worker creates the pairing tables when needed.

1. On the primary phone, open **Home → FCM → Share connection → QR code or Pairing code**. Only share with someone who should receive every future direct message to this endpoint.
2. On the second phone, open **Home → FCM → Link this phone**. Scan the QR inside Notify, read a saved QR image, or manually enter the Worker URL and the 6-character code. A code works once within five minutes. Creating a new code replaces the previous one.
3. Check the Worker domain and Firebase project before confirming. Choose a device name and tap **Link phone**. Allow notifications. The app obtains public Firebase client settings during pairing. The second phone generates its own FCM token and device key. It must use the same Firebase project.
4. Send a test to the original webhook URL using the same sender credentials. Both phones should receive it. Open Linked phones on the primary phone to see or unlink devices.

Up to eight additional phones can receive direct webhook messages. Device history, lock codes, local rules and secrets remain separate. Configure the same encryption key privately on each phone for encrypted messages. Broadcast, subscriptions and receipts remain per device. Save QR images only when necessary, send privately and delete after use. Unlinking stops future delivery to the linked registration. A removed phone can clear its local connection with Disconnect.

### LAN chat

1. Connect all devices to the same trusted Wi-Fi or hotspot. On the host phone enable **Home → Network**, then open **Chat** in the middle of the navigation bar. Enter a name and tap **Start room**. If several IP addresses appear, choose the one on the shared network.
2. Tap **Invite** for each guest. Scan the QR in Notify or with a phone camera to open the browser. For manual entry, open the displayed address including the port and enter the six-character code. Each invitation is valid once for five minutes. Up to six guests can join. Guests do not need to enable Network or configure Firebase.
3. Send a message or use **+** for images, audio, video and files. A browser also accepts drag and drop. Tap a photo to preview it or save an attachment. Allow notifications on Android for alerts outside the chat. Keep the browser tab open to receive events. Refreshing or closing it leaves the room.
4. Save important files before the host ends the room or disables Network. The room keeps the last 100 events and up to 200 MiB of files, with a 50 MiB limit per file. New guests can read the current history. Ending the room removes its temporary files from the host. Saved copies remain on recipients’ devices.

Local HTTP is unencrypted. Avoid sensitive content and public Wi-Fi. If the address does not open, check that the host is still running and the Wi-Fi allows direct connections between devices. LAN chat uses a separate temporary port and does not forward chat messages to FCM or the Worker.

## Bahasa Indonesia

Pakai Notify 1.6.0 atau lebih baru di kedua HP. Deploy [worker/fcm](https://github.com/neoxr/notify/tree/worker/fcm) dengan binding D1 dan secret yang sudah dipakai. GET `/health` akan memuat `"sharing":true`. Worker otomatis membuat tabel pairing saat diperlukan.

1. Di HP utama, buka **Beranda → FCM → Bagikan koneksi → Kode QR atau Kode pairing**. Bagikan hanya ke orang yang boleh menerima semua pesan langsung berikutnya dari webhook ini.
2. Di HP kedua, buka **Beranda → FCM → Tautkan HP ini**. Pindai QR di Notify, baca gambar QR dari galeri, atau masukkan URL Worker dan kode 6 karakter. Kode berlaku sekali selama lima menit. Kode baru menggantikan kode sebelumnya.
3. Periksa domain Worker dan proyek Firebase sebelum konfirmasi. Isi nama perangkat, ketuk **Tautkan HP** dan izinkan notifikasi. Konfigurasi klien Firebase diambil saat pairing. HP kedua membuat token FCM dan kunci perangkat sendiri. Kedua HP harus memakai proyek Firebase yang sama.
4. Kirim pesan uji ke URL webhook lama dengan kredensial pengirim seperti biasa. Pesan akan masuk ke kedua HP. Di HP utama, buka **HP tertaut** untuk melihat atau melepas perangkat.

Maksimal delapan HP tambahan untuk pesan webhook langsung. Riwayat, kunci aplikasi, aturan lokal dan secret tetap terpisah. Untuk pesan terenkripsi, pasang kunci enkripsi yang sama secara privat di setiap HP. Broadcast, langganan topik dan tanda terima tetap per perangkat. Simpan gambar QR hanya jika perlu, kirim secara privat lalu hapus setelah dipakai. Pelepasan menghentikan pengiriman berikutnya ke perangkat itu. Gunakan Putuskan koneksi untuk menghapus koneksi lokal di HP yang sudah dilepas.

### Chat LAN

1. Sambungkan semua perangkat ke Wi-Fi tepercaya atau hotspot yang sama. Di HP pembuat ruang, aktifkan **Beranda → Jaringan**, lalu buka **Chat** di tengah bilah navigasi. Isi nama dan ketuk **Mulai ruang**. Jika ada beberapa alamat IP, pilih yang sesuai dengan jaringan bersama.
2. Ketuk **Undang** untuk setiap tamu. Pindai QR di Notify atau gunakan kamera HP untuk membuka browser. Untuk cara manual, buka alamat ruang lengkap dengan port lalu ketik kode enam karakter. Setiap kode berlaku sekali selama lima menit. Maksimal enam tamu. Tamu cukup terhubung ke Wi-Fi yang sama tanpa mengaktifkan Jaringan atau menyiapkan Firebase.
3. Kirim teks atau ketuk **+** untuk foto, audio, video, dan file. Di browser, file juga bisa diseret ke halaman. Ketuk **Lihat foto** untuk pratinjau atau **Simpan** untuk mengunduh lampiran. Izinkan notifikasi di Android agar dapat pemberitahuan di luar chat. Biarkan tab browser terbuka. Memuat ulang atau menutup tab akan mengeluarkan peserta.
4. Simpan file penting sebelum ruang ditutup atau Jaringan dinonaktifkan. Ruang menampung 100 aktivitas terakhir dan total file hingga 200 MiB, maksimal 50 MiB per file. Peserta baru bisa membaca riwayat yang masih ada. Saat ruang ditutup, file sementara di HP pembuat ruang dihapus. Salinan yang sudah disimpan peserta tetap ada.

HTTP lokal tidak terenkripsi. Hindari data sensitif dan Wi-Fi publik. Jika alamat sulit diakses, periksa apakah ruang masih aktif dan Wi-Fi mengizinkan koneksi antarperangkat. Chat LAN memakai port sementara yang terpisah. Pesan chat tidak diteruskan ke FCM atau Worker.
