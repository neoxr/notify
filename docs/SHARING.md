# Share an FCM webhook

[English](#english) · [Bahasa Indonesia](#bahasa-indonesia)

## English

Use Notify 1.5.1 or later on both phones. Deploy [worker/fcm](https://github.com/neoxr/notify/tree/worker/fcm) with the existing D1 binding and secrets. GET `/health` should include `"sharing":true`. The Worker creates the pairing tables when needed.

1. On the primary phone, open **Home → FCM → Share connection → Create QR & code**. Only share with someone who should receive every future direct message to this endpoint.
2. On the second phone, open **Home → FCM → Link this phone**. Scan the QR inside Notify, read a saved QR image, or manually enter the Worker URL and the 16-character code. A code works once within five minutes. Creating a new code replaces the previous one.
3. Check the Worker domain and Firebase project before confirming. Choose a device name and tap **Link phone**. Allow notifications. The app obtains public Firebase client settings during pairing. The second phone generates its own FCM token and device key. It must use the same Firebase project.
4. Send a test to the original webhook URL using the same sender credentials. Both phones should receive it. Refresh the linked phone list on the primary phone to see or unlink devices.

Up to eight additional phones can receive direct webhook messages. Device history, lock codes, local rules and secrets remain separate. Configure the same encryption key privately on each phone for encrypted messages. Broadcast, subscriptions and receipts remain per device. Save QR images only when necessary, send privately and delete after use. Unlinking stops future delivery to the linked registration. A removed phone can clear its local connection with Disconnect.

## Bahasa Indonesia

Pakai Notify 1.5.1 atau lebih baru di kedua HP. Deploy [worker/fcm](https://github.com/neoxr/notify/tree/worker/fcm) dengan binding D1 dan secret yang sudah dipakai. GET `/health` akan memuat `"sharing":true`. Worker otomatis membuat tabel pairing saat diperlukan.

1. Di HP utama, buka **Beranda → FCM → Bagikan koneksi → Buat QR dan kode**. Bagikan hanya ke orang yang boleh menerima semua pesan langsung berikutnya dari webhook ini.
2. Di HP kedua, buka **Beranda → FCM → Tautkan HP ini**. Pindai QR di Notify, baca gambar QR dari galeri, atau masukkan URL Worker dan kode 16 karakter. Kode berlaku sekali selama lima menit. Kode baru menggantikan kode sebelumnya.
3. Periksa domain Worker dan proyek Firebase sebelum konfirmasi. Isi nama perangkat, ketuk **Tautkan HP** dan izinkan notifikasi. Konfigurasi klien Firebase diambil saat pairing. HP kedua membuat token FCM dan kunci perangkat sendiri. Kedua HP harus memakai proyek Firebase yang sama.
4. Kirim pesan uji ke URL webhook lama dengan kredensial pengirim seperti biasa. Pesan akan masuk ke kedua HP. Di HP utama, ketuk **Muat ulang** pada daftar HP tertaut untuk melihat atau melepas perangkat.

Maksimal delapan HP tambahan untuk pesan webhook langsung. Riwayat, kunci aplikasi, aturan lokal dan secret tetap terpisah. Untuk pesan terenkripsi, pasang kunci enkripsi yang sama secara privat di setiap HP. Broadcast, langganan topik dan tanda terima tetap per perangkat. Simpan gambar QR hanya jika perlu, kirim secara privat lalu hapus setelah dipakai. Pelepasan menghentikan pengiriman berikutnya ke perangkat itu. Gunakan Putuskan koneksi untuk menghapus koneksi lokal di HP yang sudah dilepas.
