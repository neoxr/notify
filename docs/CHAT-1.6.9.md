# LAN Chat 1.6.9

Perbarui Notify di HP pembuat ruang dan peserta, lalu muat ulang halaman web. Mulai ruang baru di jaringan tepercaya. Gunakan dua peserta untuk memeriksa perbedaan antara tampilan pengirim dan penerima.

Semua perubahan web ada di [chat.html](../app/src/main/assets/chat.html). Nama berkas Kotlin di bawah mengacu ke [server](../app/src/main/java/com/neoxr/notify/server) dan [ui](../app/src/main/java/com/neoxr/notify/ui). Contoh uji otomatis tersedia di [ChatFeaturesTest.kt](../app/src/test/java/com/neoxr/notify/server/ChatFeaturesTest.kt).

## 1. Ekstensi audio

Statistik sebelumnya hanya membaca bagian nama setelah titik terakhir. Nama dari penyedia Android bisa tanpa ekstensi. Batas panjang nama juga bisa memotong ekstensi. `AttachmentTypes.kt`, `RoomClient.kt`, `LanRoom.kt` dan `ChatPanels.kt` mempertahankan akhiran asli, mengenali alias MIME audio, dan menggunakan MIME jika nama kurang lengkap.

Kirim MP3, M4A, OGG, OPUS dan WAV. Buka statistik di dua perangkat. Periksa jumlah, ukuran, dan jenis masing-masing. Coba nama panjang serta nama tanpa akhiran dengan MIME audio. Untuk format yang memakai wadah sama, misalnya OPUS dan OGG, nama asli paling akurat. Jika nama dan MIME sama-sama tidak memberi informasi, jenis bisa tetap tidak diketahui.

## 2. Progres dan coba lagi

Baris transfer sebelumnya langsung dihapus setelah proses berakhir, termasuk saat gagal. `RoomClient.kt` dan `LanChat.kt` sekarang melacak ukuran yang sudah diterima server per file. Status gagal menyimpan pilihan file dan opsi pengiriman untuk dicoba kembali.

Kirim tiga file besar. Batalkan file kedua dan pastikan hanya dua yang muncul di penerima. Simulasikan gangguan hingga satu gagal, pulihkan koneksi, lalu tekan **Coba lagi**. Periksa persentase, ukuran terkirim, ukuran total, serta caption. Jika penyedia belum memberikan ukuran, Android menampilkan tahap persiapan terlebih dahulu.

## 3. Navigasi album web

Preview sebelumnya hanya mengenali swipe. Buka album tiga media campuran. Gunakan tombol di layar, panah keyboard, lalu swipe. Panah sebelumnya harus nonaktif pada item pertama dan panah berikutnya nonaktif pada item terakhir. Tutup preview dan periksa urutan album.

## 4. Kolom pesan web

Tinggi textarea bisa tersimpan saat ruang masih tersembunyi. Pengukuran sekarang menunggu lebar yang valid dan diulang saat ukuran atau font berubah. Buka lewat QR dan kode biasa, lalu ubah lebar jendela dari 320 ke 1440 piksel. Periksa placeholder sebelum mengetik dan sesudah menghapus teks beberapa baris.

## 5. Pilih banyak pesan

Operasi sebelumnya hanya tersedia per pesan atau seluruh riwayat. `LanChat.kt`, `RoomClient.kt` dan `LanRoom.kt` menambahkan pilihan per pesan dan memvalidasi seluruh kelompok sebelum perubahan diterapkan.

Buka **⋮ → Pilih**. Coba pilih semua, batalkan, lalu pilih dua pesan termasuk satu anggota album. Coba batalkan dialog dan buka kembali. Penghapusan standar hanya menyembunyikan pesan untuk sesi sendiri. Penghapusan untuk semua hanya tersedia bagi admin atau pemilik seluruh pesan yang dipilih. Peristiwa bergabung dan keluar tidak ikut dipilih.

## 6. Pemutar audio

Dulu setiap bubble memiliki pemutar sendiri dan melepasnya saat keluar dari layar atau saat aplikasi dijeda. `RoomAudio.kt`, `ChatService.kt`, `LanSession.kt`, `ChatAudio.kt`, `ChatMedia.kt`, `MainActivity.kt` dan `AndroidManifest.xml` memindahkan pemutaran ke sesi ruang dengan dukungan layanan media Android. Web menyinkronkan mini player dengan audio aktif.

Putar audio panjang. Gulir jauh, terima pesan, buka tab aplikasi lain, lalu tekan Home. Kembali dan periksa progres. Coba jeda, putar kembali, ganti lagu, dan tutup. Hanya satu audio boleh terdengar. Keluar dari ruang mengakhiri pemutaran. Pada web, pertahankan tab ruang tetap terbuka. Browser dan sistem operasi dapat menangguhkan tab latar belakang.

## 7. Jenis file di statistik

Daftar vertikal membuat dialog makin panjang. `ChatPanels.kt` dan web memakai satu baris kartu horizontal. Kirim setidaknya empat tipe, lalu geser kartu dengan sentuhan. Di web gunakan drag mouse, roda mouse, dan trackpad. Bagian lain dialog harus tetap di tempat.

## 8–9. Posisi baca dan tombol ke bawah

Pemeriksaan lama memakai indeks item terakhir atau ambang jarak yang besar. `LanChat.kt` dan web kini memeriksa posisi sebelum menampilkan pesan baru. Buka bagian paling bawah lalu terima pesan. Setelah itu gulir beberapa layar ke atas dan minta peserta mengirim dua pesan. Posisi baca harus tetap, badge menunjukkan dua, dan tombol panah membawa tampilan kembali ke pesan terbaru. Badge hilang di bawah.

## 10–11. Kutipan dan pesan asli

Dulu kutipan hanya berupa teks dan hilang saat sumbernya dihapus. `LanChat.kt` dan web memakai ID pesan untuk menemukan teks, lampiran, atau item album. Balas pesan sendiri dan orang lain, termasuk foto, video, audio dan dokumen. Periksa nama, cuplikan, thumbnail atau ikon dengan nama file. Ketuk kutipan yang sumbernya jauh di atas. Pesan asli harus muncul dan disorot sebentar.

Hapus pesan sumber lalu ketuk lagi. Teks **Pesan telah dihapus** harus muncul tanpa memindahkan posisi. Ruang menyimpan paling banyak 100 entri, termasuk peristiwa sistem. Pesan yang belum tergambar masih bisa dituju selama ada dalam riwayat sesi. Pesan tersembunyi, terhapus atau di luar batas riwayat tidak diambil kembali.

## Mode hanya baca

Di `LanChat.kt` dan web, status kini muncul bersama ikon gembok di area input. Tulis draf lalu minta admin membisukan peserta atau mengunci ruang. Pastikan area input peserta berubah menjadi **Hanya baca**. Setelah izin dipulihkan, draf kembali.

Label tambahan dan ikon Android ada di `Translations.kt`, `chat_locked.xml`, `chat_note.xml` dan `chat_latest.xml`. Nomor versi ada di `app/build.gradle.kts`.
