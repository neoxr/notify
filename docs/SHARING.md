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

Use Notify 1.6.1 on all phones. Connect to the same **trusted** Wi-Fi or hotspot. LAN chat uses local HTTP and **does not provide end-to-end encryption**. Anyone in the room can see the current history. Avoid sensitive content.

1. Enable **Home → Network** on the host. Open **Chat**, choose a unique display name and tap **Start room**. Leave the room port empty to assign a free port or enter 4–5 digits (1024–65535). Use a different port from Network. If several IPs appear, choose the address on the shared network.
2. Tap **Invite** for each guest. A QR or six-character code works once for five minutes. Up to six guests can join without Firebase or enabling Network.
3. In Notify, enter the port and code. Android discovers the address via local DNS service discovery. Check the displayed address before joining. If discovery is blocked or ambiguous, scan the QR. In a browser, open the address including its port and enter the code, or scan the QR with a phone camera. The page uses the host’s language, font setting, theme and accent when opened. Refreshing the same tab resumes the session when session storage is available. Use Leave to disconnect immediately. Inactive sessions expire after 30 minutes.
4. Hold a message or right-click to edit your own text, delete, or reply. Swipe horizontally for a quoted reply. A filled dot means at least one other current participant has opened the chat through this message. A hollow dot means no such receipt is available. Android notification replies require an unlocked phone with app lock off.
5. Use the paperclip to send multiple files. **Allow downloads** starts on. Turn it off for previews only. This removes normal download controls and blocks the download route, but cannot stop someone from capturing the preview. Nonmedia previews are limited to a text excerpt or a short byte sample. Media playback depends on the device codecs.
6. In **Settings → History & storage → Download folder**, grant access to a folder for notification images and chat attachments. In the chat menu, open **Participants** and enable **Auto-download new files** for each trusted sender. This is off by default and only applies to new downloadable files during the session. Browsers use their own downloads folder and may ask permission for multiple downloads.
7. The host can set a per-file limit from 1 to 200 MiB (default 50 MiB) and promote or demote admins. Lock chat for admin-only posting, or mute a participant. Kicking blocks the participant’s current IP until the room closes. Shared IPs can affect other users, and changing IPs can bypass the block.
8. **Clear chat** hides the session history. The host can also delete all messages and shared files for everyone. Room statistics cover visible history. Only the last 100 events and up to 200 MiB of files are retained. Ending the room or stopping Network removes temporary files. Copies already saved remain on recipients’ devices.

## Bahasa Indonesia

Pakai Notify 1.6.0 atau lebih baru di kedua HP. Deploy [worker/fcm](https://github.com/neoxr/notify/tree/worker/fcm) dengan binding D1 dan secret yang sudah dipakai. GET `/health` akan memuat `"sharing":true`. Worker otomatis membuat tabel pairing saat diperlukan.

1. Di HP utama, buka **Beranda → FCM → Bagikan koneksi → Kode QR atau Kode pairing**. Bagikan hanya ke orang yang boleh menerima semua pesan langsung berikutnya dari webhook ini.
2. Di HP kedua, buka **Beranda → FCM → Tautkan HP ini**. Pindai QR di Notify, baca gambar QR dari galeri, atau masukkan URL Worker dan kode 6 karakter. Kode berlaku sekali selama lima menit. Kode baru menggantikan kode sebelumnya.
3. Periksa domain Worker dan proyek Firebase sebelum konfirmasi. Isi nama perangkat, ketuk **Tautkan HP** dan izinkan notifikasi. Konfigurasi klien Firebase diambil saat pairing. HP kedua membuat token FCM dan kunci perangkat sendiri. Kedua HP harus memakai proyek Firebase yang sama.
4. Kirim pesan uji ke URL webhook lama dengan kredensial pengirim seperti biasa. Pesan akan masuk ke kedua HP. Di HP utama, buka **HP tertaut** untuk melihat atau melepas perangkat.

Maksimal delapan HP tambahan untuk pesan webhook langsung. Riwayat, kunci aplikasi, aturan lokal dan secret tetap terpisah. Untuk pesan terenkripsi, pasang kunci enkripsi yang sama secara privat di setiap HP. Broadcast, langganan topik dan tanda terima tetap per perangkat. Simpan gambar QR hanya jika perlu, kirim secara privat lalu hapus setelah dipakai. Pelepasan menghentikan pengiriman berikutnya ke perangkat itu. Gunakan Putuskan koneksi untuk menghapus koneksi lokal di HP yang sudah dilepas.

### Chat LAN

Pakai Notify 1.6.1 di semua HP dan sambungkan ke Wi-Fi tepercaya atau hotspot yang sama. Chat LAN memakai HTTP lokal dan **belum terenkripsi end-to-end**. Peserta baru bisa membaca riwayat yang masih ada. Hindari mengirim data sensitif.

1. Aktifkan **Beranda → Jaringan** di HP pembuat ruang. Buka **Chat**, isi nama unik dan ketuk **Mulai ruang**. Kosongkan port agar dipilih otomatis atau isi 4–5 digit (1024–65535). Pilih port yang berbeda dari Jaringan. Jika ada beberapa IP, pilih alamat jaringan yang sama dengan tamu.
2. Ketuk **Undang** untuk setiap tamu. QR atau kode enam karakter berlaku sekali selama lima menit. Maksimal enam tamu. Tamu tidak perlu mengaktifkan Jaringan atau menyiapkan Firebase.
3. Di Notify, masukkan port dan kode. HP mencari alamat ruang secara otomatis lewat jaringan lokal. Periksa alamat sebelum bergabung. Jika tidak ditemukan atau ada beberapa ruang dengan port sama, pindai QR. Di browser, buka alamat lengkap dengan port lalu isi kode, atau pindai QR lewat kamera HP. Bahasa, pilihan font, tema, dan aksen web mengikuti pengaturan pembuat ruang saat dibuka. Muat ulang tab yang sama untuk menyambung kembali jika penyimpanan sesi tersedia. Pilih Keluar untuk langsung keluar. Sesi tanpa aktivitas berakhir setelah 30 menit.
4. Tekan lama atau klik kanan pesan untuk edit teks sendiri, hapus, atau balas. Geser pesan untuk membalas dengan kutipan. Titik penuh berarti setidaknya satu peserta lain yang masih terhubung sudah membuka chat sampai pesan itu. Titik kosong berarti tanda dibaca belum tersedia. Balas langsung dari notifikasi Android tersedia saat layar terbuka dan pengunci aplikasi nonaktif.
5. Ketuk ikon klip untuk memilih beberapa file. **Izinkan unduhan** aktif secara default. Matikan untuk pratinjau saja. Tombol dan jalur unduhan biasa diblokir, tetapi pratinjau masih bisa direkam atau disalin. File nonmedia hanya menampilkan cuplikan teks atau sampel byte. Pemutaran media mengikuti dukungan codec perangkat.
6. Di **Pengaturan → Riwayat dan penyimpanan → Folder unduhan**, pilih dan izinkan folder untuk gambar notifikasi serta lampiran chat. Buka menu chat → **Peserta** lalu aktifkan **Unduh otomatis file baru** untuk setiap pengirim tepercaya. Opsi ini mati secara default dan hanya berlaku untuk file baru yang boleh diunduh selama sesi aktif. Browser memakai folder unduhan sendiri dan mungkin meminta izin untuk unduhan beruntun.
7. Pembuat ruang bisa mengatur batas per file 1–200 MiB (default 50 MiB) dan mengangkat atau menurunkan admin. Kunci chat agar hanya admin yang bisa mengirim pesan, atau bisukan peserta tertentu. Mengeluarkan peserta memblokir IP saat ini hingga ruang ditutup. IP bersama bisa berdampak pada peserta lain. Pergantian IP bisa melewati blokir.
8. **Bersihkan chat** menyembunyikan riwayat sesi. Pembuat ruang juga bisa menghapus semua pesan dan file bersama untuk semua peserta. Statistik dihitung dari riwayat yang terlihat. Ruang menyimpan maksimal 100 aktivitas terakhir dan 200 MiB file. Menutup ruang atau menonaktifkan Jaringan menghapus file sementara. Salinan yang sudah disimpan peserta tetap ada.
