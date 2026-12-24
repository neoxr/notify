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

**Local** is the default. For guests on other networks, use [Tunnel](#cloudflare-tunnel).

Update Notify on all phones before creating a permanent room. Connect to the same **trusted** Wi-Fi or hotspot. LAN chat uses local HTTP and **does not provide end-to-end encryption**. Anyone in the room can see the current history. Avoid sensitive content.

1. LAN Chat runs independently of **Home → Network**. Open **Chat**, choose a unique display name and tap **Start room**. Leave the room port empty to assign a free port or enter 4–5 digits (1024–65535). Use a different port from Network. If several IPs appear, choose the address on the shared network.
2. Tap **Invite** for each guest. A QR or six-character code works once for five minutes. Up to 249 guests (250 participants including the host) can join without Firebase or enabling Network.
3. In Notify, enter the port and code. Android discovers the address via local DNS service discovery. Check the displayed address before joining. If discovery is blocked or ambiguous, scan the QR. In a browser, open the address including its port and enter the code, or scan the QR with a phone camera. Scanning joins automatically. The browser uses the previous display name for that address or assigns a guest name. The page uses the host’s language, font setting, theme and accent when opened. Reopen the same address in the same browser profile to reconnect automatically.
4. Hold a message or right-click to copy text or captions, edit your own text, delete, or reply. Swipe horizontally for a quoted reply. A filled dot means at least one other current participant has opened the chat through this message. A hollow dot means no such receipt is available. Android notification replies require an unlocked phone with app lock off.
5. Use the paperclip to send multiple files. Add a caption of up to 512 characters to the first photo or video. Up to six consecutive photos and videos from one sender form an album when sent in a batch or within a minute of each other. **Allow downloads** starts on. Turn it off for previews only. This removes normal download controls and blocks the download route, but cannot stop someone from capturing the preview. Nonmedia previews are limited to a text excerpt or a short byte sample. Double-click or double-tap media in the browser to enlarge it. On Android, tap play on an album video to open the full player. Press × during upload to cancel the current file and the rest of the queue. Completed files stay in the chat. Tap HTTP, HTTPS and www links in messages and captions. Media playback depends on the device codecs.
6. In **Settings → History & storage → Download folder**, grant access to a folder for notification images and chat attachments. In the chat menu, open **Participants** and enable **Auto-download new files** for each trusted sender. This is off by default and only applies to new downloadable files during the session. Android checks saved items again on returning to the chat. A web check mark means a download was requested. Confirm completion in the browser. Browsers use their own downloads folder and may ask permission for multiple downloads.
7. The host can set a per-file limit from 1 to 5120 MiB (5 GiB, default 100 MiB) and promote or demote admins. Lock chat for admin-only posting, or mute a participant. Kicking blocks the participant’s current IP until the room closes. Shared IPs can affect other users, and changing IPs can bypass the block.
8. **Clear chat** hides the session history. The host can also delete all messages and shared files for everyone. Room statistics cover visible history. Only the last 100 events and up to 10 GiB of files are retained. The oldest entries are removed first. Copies already saved remain on recipients’ devices.

### Cloudflare Tunnel

1. Update both Android phones to a build with Tunnel support. In **Chat → Tunnel**, choose an unused port, for example `8788`. A room that already exists can switch modes via **Stop server** without losing its history.
2. On the host phone, install Termux and run the following commands. Keep Termux running while the room is online.

   ```sh
   pkg install cloudflared
   cloudflared tunnel --url http://127.0.0.1:8788
   ```

3. Paste the printed `https://…trycloudflare.com` address into Notify. Use the same port and tap **Start room**. The invite dialog checks that the HTTPS address reaches this room before it shows the QR and code.
4. On Android choose **Chat → Tunnel → Scan QR** or enter the URL and code. In a browser, open the HTTPS URL and enter the code. Each invite works once for five minutes.
5. For a stable address, route a named Cloudflare Tunnel to the same HTTP origin on the phone. Preserve the public Host header, require HTTPS, and bypass caching for this hostname. Use a dedicated hostname without a path. Notify does not handle interactive Cloudflare Access sign-ins.

Notify binds to loopback in Tunnel mode. The phone runs the room and Termux runs the connector. Restart the connector after reboot. If the Quick Tunnel address changes, stop the room server, update the URL, restart it and share a new QR. Browser storage belongs to the old hostname. HTTPS protects the connection to Cloudflare. Cloudflare can read the traffic. Share the invitation privately and use a domain you trust. The tunnel only serves chat, not the notification webhook.

### Permanent rooms and trusted devices

- **Stop server** pauses hosting and keeps the room, members and files on the host. **Start server** resumes it. A running host restarts after boot once Android allows startup, the phone is unlocked and LAN is available. A manually stopped server stays stopped. After a force-stop, reopen Notify.
- Android looks for the same host when its IP or port changes. If discovery is blocked, use **Scan QR**. Browsers may need a new invitation after the address changes or site data is cleared. Revoke an old entry if it occupies a slot. Protect the browser profile. An encrypted ticket stored there grants access.
- **Trusted devices** lists online and offline devices. **Revoke access** cancels one device’s credentials. **Kick** also blocks its current IP. **Leave** removes only this device. An offline departure can be delivered when the original host address is reachable again.
- **End room** permanently removes room history, files and memberships after admin confirmation. A status-only service lets offline members learn the room was dissolved and clear their saved access when they reconnect. Keep it available until those devices return. Removing Notify or clearing its app data on the host also removes the local room and its keys.

## Bahasa Indonesia

Pakai Notify 1.6.0 atau lebih baru di kedua HP. Deploy [worker/fcm](https://github.com/neoxr/notify/tree/worker/fcm) dengan binding D1 dan secret yang sudah dipakai. GET `/health` akan memuat `"sharing":true`. Worker otomatis membuat tabel pairing saat diperlukan.

1. Di HP utama, buka **Beranda → FCM → Bagikan koneksi → Kode QR atau Kode pairing**. Bagikan hanya ke orang yang boleh menerima semua pesan langsung berikutnya dari webhook ini.
2. Di HP kedua, buka **Beranda → FCM → Tautkan HP ini**. Pindai QR di Notify, baca gambar QR dari galeri, atau masukkan URL Worker dan kode 6 karakter. Kode berlaku sekali selama lima menit. Kode baru menggantikan kode sebelumnya.
3. Periksa domain Worker dan proyek Firebase sebelum konfirmasi. Isi nama perangkat, ketuk **Tautkan HP** dan izinkan notifikasi. Konfigurasi klien Firebase diambil saat pairing. HP kedua membuat token FCM dan kunci perangkat sendiri. Kedua HP harus memakai proyek Firebase yang sama.
4. Kirim pesan uji ke URL webhook lama dengan kredensial pengirim seperti biasa. Pesan akan masuk ke kedua HP. Di HP utama, buka **HP tertaut** untuk melihat atau melepas perangkat.

Maksimal delapan HP tambahan untuk pesan webhook langsung. Riwayat, kunci aplikasi, aturan lokal dan secret tetap terpisah. Untuk pesan terenkripsi, pasang kunci enkripsi yang sama secara privat di setiap HP. Broadcast, langganan topik dan tanda terima tetap per perangkat. Simpan gambar QR hanya jika perlu, kirim secara privat lalu hapus setelah dipakai. Pelepasan menghentikan pengiriman berikutnya ke perangkat itu. Gunakan Putuskan koneksi untuk menghapus koneksi lokal di HP yang sudah dilepas.

### Chat LAN

Mode awal adalah **Lokal**. Untuk tamu di jaringan lain, pilih [Tunnel](#tunnel-cloudflare).

Perbarui Notify di semua HP dan sambungkan ke Wi-Fi tepercaya atau hotspot yang sama. Chat LAN memakai HTTP lokal dan **belum terenkripsi end-to-end**. Peserta baru bisa membaca riwayat yang masih ada. Hindari mengirim data sensitif.

1. Chat LAN tetap berjalan saat **Beranda → Jaringan** mati. Buka **Chat**, isi nama unik dan ketuk **Mulai ruang**. Kosongkan port agar dipilih otomatis atau isi 4–5 digit (1024–65535). Pilih port yang berbeda dari Jaringan. Jika ada beberapa IP, pilih alamat jaringan yang sama dengan tamu.
2. Ketuk **Undang** untuk setiap tamu. QR atau kode enam karakter berlaku sekali selama lima menit. Maksimal 249 tamu (250 peserta termasuk host). Tamu tidak perlu mengaktifkan Jaringan atau menyiapkan Firebase.
3. Di Notify, masukkan port dan kode. HP mencari alamat ruang secara otomatis lewat jaringan lokal. Periksa alamat sebelum bergabung. Jika tidak ditemukan atau ada beberapa ruang dengan port sama, pindai QR. Di browser, buka alamat lengkap dengan port lalu isi kode, atau pindai QR lewat kamera HP. Pemindaian QR langsung menghubungkan peserta. Browser memakai nama sebelumnya untuk alamat tersebut atau membuat nama tamu. Bahasa, pilihan font, tema, dan aksen web mengikuti pengaturan pembuat ruang saat dibuka. Buka kembali alamat yang sama di profil browser yang sama untuk tersambung otomatis.
4. Tekan lama atau klik kanan pesan untuk menyalin teks atau keterangan, mengedit teks sendiri, menghapus, atau membalas. Geser pesan untuk membalas dengan kutipan. Titik penuh berarti setidaknya satu peserta lain yang masih terhubung sudah membuka chat sampai pesan itu. Titik kosong berarti tanda dibaca belum tersedia. Balas langsung dari notifikasi Android tersedia saat layar terbuka dan pengunci aplikasi nonaktif.
5. Ketuk ikon klip untuk memilih beberapa file. Tambahkan keterangan hingga 512 karakter pada foto atau video pertama. Hingga enam foto dan video berurutan dari pengirim yang sama menjadi album jika dikirim sekaligus atau dengan jeda maksimal satu menit. **Izinkan unduhan** aktif secara default. Matikan untuk pratinjau saja. Tombol dan jalur unduhan biasa diblokir, tetapi pratinjau masih bisa direkam atau disalin. File nonmedia hanya menampilkan cuplikan teks atau sampel byte. Klik atau ketuk dua kali pada media di browser untuk memperbesar. Di Android, ketuk putar pada video album untuk membuka pemutar layar penuh. Tekan × saat mengunggah untuk membatalkan file yang sedang dikirim dan sisa antrean. File yang sudah terkirim tetap ada di chat. Link HTTP, HTTPS dan www di pesan serta keterangan bisa diketuk. Pemutaran media mengikuti dukungan codec perangkat.
6. Di **Pengaturan → Riwayat dan penyimpanan → Folder unduhan**, pilih dan izinkan folder untuk gambar notifikasi serta lampiran chat. Buka menu chat → **Peserta** lalu aktifkan **Unduh otomatis file baru** untuk setiap pengirim tepercaya. Opsi ini mati secara default dan hanya berlaku untuk file baru yang boleh diunduh selama sesi aktif. Android memeriksa ulang file saat kembali ke chat. Centang di web menandakan permintaan unduhan. Cek penyelesaiannya di browser. Browser memakai folder unduhan sendiri dan mungkin meminta izin untuk unduhan beruntun.
7. Pembuat ruang bisa mengatur batas per file 1–5120 MiB (5 GiB, default 100 MiB) dan mengangkat atau menurunkan admin. Kunci chat agar hanya admin yang bisa mengirim pesan, atau bisukan peserta tertentu. Mengeluarkan peserta memblokir IP saat ini hingga ruang ditutup. IP bersama bisa berdampak pada peserta lain. Pergantian IP bisa melewati blokir.
8. **Bersihkan chat** menyembunyikan riwayat sesi. Pembuat ruang juga bisa menghapus semua pesan dan file bersama untuk semua peserta. Statistik dihitung dari riwayat yang terlihat. Ruang menyimpan maksimal 100 aktivitas terakhir dan 10 GiB file. Entri terlama dihapus lebih dulu. Salinan yang sudah disimpan peserta tetap ada.

### Tunnel Cloudflare

1. Gunakan versi Notify yang mendukung Tunnel di kedua HP. Buka **Chat → Tunnel** dan pilih port kosong, misalnya `8788`. Untuk ruang yang sudah ada, pilih **Matikan server** lalu ganti mode. Riwayat tetap tersimpan.
2. Pasang Termux di HP host. Jalankan perintah berikut dan biarkan Termux aktif selama ruang dipakai.

   ```sh
   pkg install cloudflared
   cloudflared tunnel --url http://127.0.0.1:8788
   ```

3. Tempel alamat `https://…trycloudflare.com` yang muncul ke Notify. Gunakan port yang sama, lalu pilih **Mulai ruang**. Dialog undangan memeriksa apakah URL mengarah ke ruang ini sebelum menampilkan QR dan kode.
4. Di Android pilih **Chat → Tunnel → Pindai QR** atau masukkan URL dan kode. Di browser buka URL HTTPS dan masukkan kode. Setiap undangan berlaku sekali selama lima menit.
5. Untuk alamat tetap, arahkan Cloudflare Tunnel dengan domain sendiri ke alamat HTTP lokal yang sama di HP. Pertahankan header Host publik, wajibkan HTTPS dan nonaktifkan cache untuk domain tersebut. Gunakan subdomain khusus tanpa path. Login interaktif Cloudflare Access belum didukung.

Pada mode Tunnel, server chat hanya mendengarkan koneksi lokal di HP host. Jalankan kembali cloudflared setelah HP menyala ulang. Jika URL Quick Tunnel berubah, matikan server, perbarui URL, aktifkan kembali dan bagikan QR baru. Data browser terikat ke domain sebelumnya. HTTPS mengenkripsi koneksi hingga Cloudflare. Cloudflare dapat membaca trafik. Bagikan undangan secara privat dan gunakan domain tepercaya. Tunnel ini hanya melayani chat. Webhook notifikasi tetap terpisah.

### Ruang permanen dan perangkat tepercaya

- **Matikan server** menyimpan ruang, anggota, dan file di HP host. Pilih **Aktifkan server** untuk melanjutkan. Setelah restart, server yang sebelumnya aktif berjalan kembali saat Android mengizinkan, HP sudah dibuka, dan LAN tersedia. Server yang sengaja dimatikan tetap mati. Setelah paksa berhenti, buka kembali Notify.
- Android mencari host yang sama ketika IP atau port berubah. Gunakan **Pindai QR** jika jaringan memblokir pencarian. Browser mungkin perlu undangan baru setelah alamat berubah atau data situs dihapus. Cabut akses lama jika slot penuh. Jaga profil browser karena tiket terenkripsi yang tersimpan memberikan akses.
- **Perangkat tepercaya** memuat perangkat online dan offline. **Cabut akses** membatalkan akses satu perangkat. **Keluarkan** juga memblokir IP saat ini. **Keluar** hanya menghapus akses perangkat sendiri. Jika keluar saat offline, permintaan bisa diteruskan ketika alamat host semula dapat dijangkau lagi.
- **Bubarkan ruang** menghapus riwayat, file ruang, dan seluruh keanggotaan secara permanen setelah admin mengonfirmasi. Layanan status memberi tahu perangkat offline ketika tersambung kembali agar akses tersimpan dihapus. Biarkan layanan ini aktif hingga perangkat tersebut kembali. Menghapus aplikasi atau data Notify di host juga menghapus ruang lokal dan kuncinya.
