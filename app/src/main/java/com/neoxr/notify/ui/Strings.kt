package com.neoxr.notify.ui

import androidx.compose.runtime.compositionLocalOf

class AppStrings(val language: String) {
    private val id = language == "id"
    fun tr(en: String, indo: String):String {
        if(id)return indo
        if(language!="ja" && language!="ko")return en
        val ja=language=="ja"
        translations[en]?.let {return if(ja)it.first else it.second}
        val suffix=when {
            en.endsWith(" joined") -> " joined" to if(ja)" が参加しました" else " 님이 참여했습니다"
            en.endsWith(" left") -> " left" to if(ja)" が退出しました" else " 님이 나갔습니다"
            en.endsWith(" is typing") -> " is typing" to if(ja)" が入力中" else " 님이 입력 중"
            en.endsWith(" in room") -> " in room" to if(ja)" 人が参加中" else "명 참여 중"
            en.endsWith(" saved") -> " saved" to if(ja)" 件保存" else "개 저장됨"
            else -> return en
        }
        return en.removeSuffix(suffix.first)+suffix.second
    }
    private fun s(en: String, indo: String) = tr(en,indo)

    val appTitle = "Notify"
    val tabBackup = s("Backup", "Cadangan")
    val downloading = s("Downloading and verifying APK", "Mengunduh dan memeriksa APK")
    val installUpdate = s("Install update", "Pasang pembaruan")
    val installPermission = s("Allow installs from Notify, then return here.", "Izinkan pemasangan dari Notify, lalu kembali ke sini.")
    val installFailed = s("Cannot open the Android installer.", "Pemasang Android tidak dapat dibuka.")
    val invalidApk = s("Download or APK verification failed. Try again.", "Unduhan atau verifikasi APK gagal. Coba lagi.")
    val updateHint = s("Check GitHub for a stable release and choose when to download it.",
        "Periksa rilis stabil di GitHub dan pilih kapan ingin mengunduhnya.")
    val backup = s("Encrypted backup", "Cadangan terenkripsi")
    val backupHint = s("Settings are included. Choose optional data below. Audio files, lock codes and device credentials stay on this device.",
        "Pengaturan disertakan. Pilih data tambahan di bawah. File audio, kode kunci dan kredensial perangkat tetap di HP ini.")
    val exportConfig = s("Export configuration", "Ekspor konfigurasi")
    val importConfig = s("Import configuration", "Impor konfigurasi")
    val password = s("Password", "Kata sandi")
    val repeatPassword = s("Repeat password", "Ulangi kata sandi")
    val passHint = s("Use at least 8 characters. A lost password cannot be recovered.", "Minimal 8 karakter. Sandi yang hilang tidak bisa dipulihkan.")
    val passMismatch = s("Passwords do not match", "Kata sandi tidak sama")
    val savedBackup = s("Encrypted backup saved", "Cadangan terenkripsi disimpan")
    val backupFailed = s("Cannot save backup", "Cadangan gagal disimpan")
    val decryptFailed = s("Wrong password or invalid backup", "Sandi salah atau cadangan tidak valid")
    val replaceConfig = s("Replace settings?", "Timpa pengaturan?")
    val restoreHint = s("Check the Worker URL. Re-select local audio if needed.", "Periksa URL Worker. Pilih kembali audio lokal jika perlu.")
    val restoreBusy = s("Stop the LAN server and disconnect FCM before switching projects or Workers.", "Hentikan server LAN dan putuskan FCM sebelum mengganti proyek atau Worker.")
    val restoreFailed = s("Could not restore settings", "Gagal memulihkan pengaturan")
    val restored = s("Configuration restored", "Konfigurasi dipulihkan")
    val reconnect = s("Restored. Connect FCM using REGISTER_TOKEN.", "Berhasil dipulihkan. Hubungkan FCM dengan REGISTER_TOKEN.")
    val unchanged = s("Keep current", "Tetap seperti sekarang")
    val tabHome = s("Home", "Beranda")
    val tabHistory = s("History", "Riwayat")
    val tabBot = s("Notify Bot", "Notify Bot")
    val tabSettings = s("Settings", "Pengaturan")
    val serverActive = s("Server active", "Server aktif")
    val serverStopped = s("Server stopped", "Server berhenti")
    val copied = s("Copied", "Tersalin")
    val share = s("Share", "Bagikan")

    // Home
    val server = tr("Server","Server")
    val running = s("Running", "Berjalan")
    val stopped = s("Stopped", "Berhenti")
    val enableServerHint = s(
        "Enable the server so this device can receive webhooks from the network.",
        "Aktifkan server agar perangkat ini bisa menerima webhook dari jaringan."
    )
    val endpoint = "Endpoint"
    val noLanHint = s(
        "No LAN address. Connect the device to the same Wi-Fi as the webhook sender, or fill in public URL below.",
        "Tidak ada alamat LAN. Hubungkan perangkat ke Wi-Fi yang sama dengan pengirim webhook, atau isi URL publik di bawah."
    )
    val customPublicUrl = s("Custom / public URL", "URL custom / publik")
    val localUrl = s("Local URL", "URL lokal")
    val tokenActiveHint = s(
        "Token active. Send via X-Webhook-Token header, Authorization: Bearer, or ?token=...",
        "Token aktif. Kirim lewat header X-Webhook-Token, Authorization: Bearer, atau ?token=..."
    )
    val shareEndpoint = s("Share endpoint", "Bagikan endpoint")
    val sendTestNotification = s("Send test notification", "Kirim notifikasi tes")
    val notificationPermissionRequired = s("Notification permission is required", "Izin notifikasi diperlukan")
    val testNotificationTitle = s("Test notification", "Notifikasi tes")
    val testNotificationMessage = s("If you can read this, Notify is working.", "Jika kamu bisa membaca ini, Notify berfungsi.")
    val testNotificationSource = s("manual test", "tes manual")
    val enableNotificationsToSee = s("Enable notifications to see it", "Aktifkan notifikasi untuk melihatnya")
    val sampleRequest = s("Sample request", "Contoh request")
    val copyCurl = s("Copy curl", "Salin curl")
    val webRequestHint = s(
        "From the web, fetch/POST to the endpoint above. CORS is allowed.",
        "Dari web, lakukan fetch/POST ke endpoint di atas. CORS sudah diizinkan."
    )
    val fontChoice = s("Font", "Font")
    val appFont = s("App default", "Bawaan aplikasi")
    val androidFont = s("System font", "Font sistem")
    val selectedAlert = s("Selected notification", "Notifikasi terpilih")
    val missingAlert = s("This notification is no longer in history.", "Notifikasi ini sudah tidak ada di riwayat.")
    val emptyActivity = s("Your latest notification will appear here.", "Notifikasi terbaru akan muncul di sini.")
    fun savedCount(count: Int) = s("$count saved", "$count tersimpan")
    val activity = s("Activity", "Aktivitas")
    val received = s("Received", "Diterima")
    val last = s("Last", "Terakhir")
    val copy = s("Copy", "Salin")

    // Settings
    val port = "Port"
    val portRange = "1024 - 65535"
    val invalidPort = s("Use a port 1024-65535", "Gunakan port 1024-65535")
    val customPath = s("Custom path", "Custom path")
    val customPathHint = s(
        "Free-form, e.g. /webhook or /api/v1/hooks/abc",
        "Bebas, contoh: /webhook atau /api/v1/hooks/abc"
    )
    val customPublicUrlLabel = s("Public custom URL (optional)", "Custom URL publik (opsional)")
    val customPublicUrlHint = s(
        "For tunnel/reverse proxy, e.g. https://notify.domain.com/webhook. Used for share & curl sample.",
        "Untuk tunnel/reverse proxy, mis. https://notify.domain.com/webhook. Dipakai untuk share & contoh curl."
    )
    val tokenOptional = s("Token (optional)", "Token (opsional)")
    val tokenHint = s(
        "Send via X-Webhook-Token, Authorization: Bearer, or ?token=",
        "Kirim lewat X-Webhook-Token, Authorization: Bearer, atau ?token="
    )
    val autoStartOnBoot = s("Start automatically on boot", "Start otomatis saat boot")
    val autoStartOnBootHint = s(
        "Server restarts after device reboot",
        "Server dijalankan lagi setelah perangkat restart"
    )
    val batteryAlreadyDisabled = s("Battery optimization is already disabled", "Optimasi baterai sudah dinonaktifkan")
    val disableBatteryOptimization = s("Disable battery optimization", "Nonaktifkan optimasi baterai")
    val pushHint = s("Receive push notifications without running the local server. Requires Google Play services.", "Terima notifikasi tanpa server lokal. Memerlukan Google Play services.")
    val firebaseHint = s(
        "Use the Android client file for com.neoxr.notify. Keep the Admin SDK key on your Worker.",
        "Gunakan file klien Android untuk com.neoxr.notify. Simpan kunci Admin SDK hanya di Worker.")
    val importClient = s("Import google-services.json", "Impor google-services.json")
    val replaceClient = s("Change Firebase project", "Ganti proyek Firebase")
    val importFailed = s("Cannot import this file. Download google-services.json for com.neoxr.notify from Firebase.",
        "File tidak dapat diimpor. Unduh google-services.json untuk com.neoxr.notify dari Firebase.")
    val checkUpdate = s("Check for updates", "Cek pembaruan")
    val updateCurrent = s("You have the latest version.", "Notify sudah menggunakan versi terbaru.")
    val updateMissing = s("No stable release found.", "Belum ada rilis stabil.")
    val updateFailed = s("Could not check GitHub. Try again later.", "Gagal memeriksa GitHub. Coba lagi nanti.")
    val updateMismatch = s("This release uses a different signing key. It cannot update this installation.",
        "Kunci rilis berbeda. APK ini tidak bisa memperbarui instalasi Anda.")
    val pushRegistration = s("Registration token", "Token pendaftaran")
    val pushRegistered = s("Push registered · FCM", "Push terdaftar · FCM")
    val pushConnect = s("Register device", "Daftarkan perangkat")
    val pushDisconnect = s("Disconnect device", "Putuskan perangkat")
    val pushUnauthorized = s("Check the registration token.", "Periksa token pendaftaran.")
    val pushUrlError = s("Enter the HTTPS Worker origin without a path.", "Masukkan URL HTTPS Worker tanpa path.")
    val pushError = s("Check the Worker URL, network and Google Play services.", "Periksa URL Worker, jaringan dan Google Play services.")
    val network = s("Network", "Jaringan")
    val receiveTitle = s("Receive notifications", "Terima notifikasi")
    val networkHint = s("Send directly over the same Wi-Fi.", "Kirim langsung lewat Wi-Fi yang sama.")
    val fcmHint = s("Receive push messages over the internet.", "Terima pesan langsung lewat internet.")
    val notConnected = s("Not connected", "Belum terhubung")
    val connected = s("Connected", "Terhubung")
    val notificationPanel = s("Notification", "Notifikasi")
    val preset = tr("Preset","Preset")
    val titleTemplate = tr("Title template","Templat judul")
    val titleTemplateHint = "Placeholders: {{title}}, {{field}}, {{source}}, {{time}}"
    val bodyTemplate = tr("Body template","Templat isi")
    val bodyTemplateHint = "Placeholders: {{message}}, {{field.nested}}, {{json}}, {{raw}}"
    val importance = s("Importance", "Prioritas")
    val sound = s("Sound", "Suara")
    val vibration = s("Vibration", "Getaran")
    val showRawInNotification = s("Show raw JSON in notification", "Tampilkan raw JSON di notifikasi")
    val showRawHint = s(
        "Full payload shown when the notification is expanded",
        "Payload lengkap tampil saat notifikasi diperluas"
    )
    val notificationColorLed = s("Notification color & LED", "Warna notifikasi & LED")
    val icon = s("Icon", "Ikon")
    val openSystemNotificationSettings = s(
        "Open system notification settings",
        "Buka pengaturan notifikasi sistem"
    )
    val appearance = s("Appearance", "Tampilan")
    val theme = s("Theme", "Tema")
    val themeSystem = s("System", "Sistem")
    val themeLight = s("Light", "Terang")
    val themeDark = s("Dark", "Gelap")
    val languageLabel = s("Language", "Bahasa")
    val languageEnglish = "English"
    val languageIndonesian = "Bahasa Indonesia"
    val accentColor = s("Accent color", "Warna aksen")
    val about = s("About", "Tentang")
    val version = s("Version", "Versi")
    val credits = s("Created by Neoxr Creative with help from Codex.",
        "Dibuat oleh Neoxr Creative dengan bantuan Codex.")
    val visit = s("Visit", "Kunjungi")
    val visitFallback = s("Open https://neoxr.eu in a browser.", "Buka https://neoxr.eu di browser.")
    val customColor = s("Custom color", "Warna kustom")
    val invalidHex = s("Enter six hex digits.", "Masukkan enam digit heksadesimal.")
    val channels = listOf(s("Red", "Merah"), s("Green", "Hijau"), s("Blue", "Biru"))
    val cancelColor = s("Cancel", "Batal")
    val applyColor = s("Apply", "Terapkan")

    // History
    val noWebhooksTitle = s("No webhooks yet", "Belum ada webhook masuk")
    val noWebhooksSubtitle = s(
        "Enable the server and send a request to the endpoint in Home → Network.",
        "Aktifkan server lalu kirim request ke endpoint di Beranda → Jaringan."
    )
    val confirmClear = s("Clear all history?", "Hapus semua riwayat?")
    val confirmDelete = s("Delete this entry?", "Hapus entri ini?")
    val irreversible = s("This cannot be undone.", "Tindakan ini tidak dapat dibatalkan.")
    val connecting = s("Registering device…", "Mendaftarkan perangkat…")
    val disconnecting = s("Disconnecting device…", "Memutuskan perangkat…")
    val chooseSound = s("Choose local audio", "Pilih audio lokal")
    val defaultSound = s("System default", "Bawaan sistem")
    val resetSound = s("Use system default", "Gunakan bawaan sistem")
    val audioError = s("Cannot open this audio file. Choose another file.", "Audio tidak dapat dibuka. Pilih file lain.")
    val clearAll = s("Clear all", "Hapus semua")
    val notNotifiedSuffix = s(" · not notified", " · tidak dinotifikasi")
    val webhookPayloadLabel = s("Webhook payload", "Payload webhook")
    val delete = s("Delete", "Hapus")

    fun notificationCount(count: Int): String = when {
        language=="ja" -> "通知 ${count} 件"
        language=="ko" -> "알림 ${count}개"
        id -> "$count notifikasi"
        count == 1 -> "1 notification"
        else -> "$count notifications"
    }

    fun fromLabel(source: String): String = when(language){"ja"->"送信元 $source";"ko"->"보낸 사람 $source";else->s("from $source","dari $source")}

    fun presetLabel(presetId: String): String = when (presetId) {
        "urgent" -> s("Urgent", "Penting")
        "silent" -> s("Silent", "Senyap")
        "minimal" -> s("Minimal", "Minimal")
        "chat" -> "Chat"
        else -> "Default"
    }

    fun iconLabel(key: String): String = when (key) {
        "bell" -> s("Bell", "Lonceng")
        "chat" -> "Chat"
        "check" -> s("Check", "Centang")
        "alert" -> s("Alert", "Peringatan")
        "star" -> s("Star", "Bintang")
        "download" -> s("Download", "Unduh")
        else -> key
    }

    fun importanceLabel(value: Int): String = when (value.coerceIn(2, 5)) {
        2 -> s("Low", "Rendah")
        3 -> "Default"
        4 -> s("High", "Tinggi")
        else -> s("Max", "Maks")
    }
}

private val EnglishStrings = AppStrings("en")
private val IndonesianStrings = AppStrings("id")

private val JapaneseStrings by lazy { AppStrings("ja") }
private val KoreanStrings by lazy { AppStrings("ko") }
fun stringsFor(language: String): AppStrings =
    when(if(language=="system") java.util.Locale.getDefault().language else language){
        "id","in" -> IndonesianStrings
        "ja" -> JapaneseStrings
        "ko" -> KoreanStrings
        else -> EnglishStrings
    }

val LocalStrings = compositionLocalOf { EnglishStrings }
