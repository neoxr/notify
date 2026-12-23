package com.neoxr.notify.ui

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.io.File
import com.neoxr.notify.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal data class Release(val version: String, val url: String, val certificate: String?, val digest: String? = null)

internal fun parseRelease(json: JSONObject, repo: String): Release? {
    if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
    val tag = json.getString("tag_name")
    if (!tag.matches(Regex("v[0-9]{1,9}(\\.[0-9]{1,9}){2,3}"))) return null
    val url = "https://github.com/$repo/releases/download/$tag/Notify-$tag.apk"
    val assets = json.getJSONArray("assets")
    val index = (0 until assets.length()).firstOrNull {
            assets.getJSONObject(it).optString("browser_download_url").equals(url, ignoreCase = true)
        } ?: return null
    val hash = assets.getJSONObject(index).optString("digest").takeIf { it.isNotEmpty() && it != "null" }
    if (hash != null && !hash.matches(Regex("sha256:[a-fA-F0-9]{64}"))) return null
    val cert = Regex("(?i)Signing certificate: ([0-9a-f]{64})\\b").find(json.optString("body"))
    return Release(tag.drop(1), url, cert?.groupValues?.get(1), hash?.substringAfter(':'))
}

internal fun newerVersion(candidate: String, installed: String): Boolean {
    val next = candidate.split('.').map { it.toInt() }
    val current = installed.split('.').map { it.toInt() }
    for (i in 0 until maxOf(next.size, current.size)) {
        val diff = next.getOrElse(i) { 0 } - current.getOrElse(i) { 0 }
        if (diff != 0) return diff > 0
    }
    return false
}

private fun latestRelease(): Release? {
    val repo = BuildConfig.UPDATE_REPO
    val conn = URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as HttpsURLConnection
    return try {
        conn.connectTimeout = 10000
        conn.readTimeout = 10000
        conn.instanceFollowRedirects = false
        conn.useCaches = false
        conn.setRequestProperty("User-Agent", "Notify-Android")
        if (conn.responseCode == 404) return null
        check(conn.responseCode == 200)
        parseRelease(JSONObject(conn.inputStream.bufferedReader().use { it.readText() }), repo)
    } finally {
        conn.disconnect()
    }
}

internal fun allowedDownload(url: URL): Boolean =
    url.protocol == "https" && url.userInfo == null && url.port in listOf(-1, 443) &&
        url.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

private const val MAX_APK = 96L * 1024 * 1024

private fun download(release: Release, target: File, progress: (Float) -> Unit) {
    var url = URL(release.url)
    repeat(5) {
        require(allowedDownload(url))
        val conn = url.openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.setRequestProperty("User-Agent", "Notify-Android")
            when (conn.responseCode) {
                301, 302, 303, 307, 308 -> url = URL(url, requireNotNull(conn.getHeaderField("Location")))
                200 -> {
                    val total = conn.contentLengthLong
                    require(total <= MAX_APK)
                    var count = 0L
                    conn.inputStream.use { input ->
                        target.outputStream().use { output ->
                            val buffer = ByteArray(65536)
                            while (true) {
                                val n = input.read(buffer)
                                if (n == -1) break
                                count += n
                                require(count <= MAX_APK)
                                output.write(buffer, 0, n)
                                if (total > 0) progress(count.toFloat() / total)
                            }
                        }
                    }
                    require(count > 0 && (total < 0 || total == count))
                    return
                }
                else -> error("Download failed")
            }
        } finally { conn.disconnect() }
    }
    error("Too many redirects")
}

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

@Suppress("DEPRECATION")
private fun verified(context: Context, file: File, release: Release): Boolean {
    if (!file.isFile || file.length() !in 1..MAX_APK) return false
    release.digest?.let { expected ->
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val bytes = ByteArray(65536)
            while (true) {
                val size = input.read(bytes)
                if (size == -1) break
                digest.update(bytes, 0, size)
            }
        }
        if (!digest.digest().hex().equals(expected, true)) return false
    }
    val pm = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val apk = pm.getPackageArchiveInfo(file.path, flags) ?: return false
    val installed = pm.getPackageInfo(context.packageName, flags)
    fun android.content.pm.PackageInfo.signer() = if (Build.VERSION.SDK_INT >= 28)
        signingInfo?.apkContentsSigners?.singleOrNull() else signatures?.singleOrNull()
    fun android.content.pm.PackageInfo.code() = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
    val signer = installed.signer() ?: return false
    if (release.certificate != null && !MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())
            .hex().equals(release.certificate, true)) return false
    return apk.packageName == context.packageName && apk.versionName == release.version &&
        apk.code() > installed.code() && apk.signer() == signer
}

internal val LocalUpdates = staticCompositionLocalOf<UpdateModel> { error("Missing updater") }

internal class UpdateModel(app: Application) : AndroidViewModel(app) {
    private val context get() = getApplication<Application>()
    val apk get() = File(context.cacheDir, "updates/Notify.apk")
    var checking by mutableStateOf(false)
        private set
    var downloading by mutableStateOf(false)
        private set
    val busy get() = checking || downloading
    var result by mutableStateOf<Release?>(null)
        private set

    fun dismiss() { result = null }
    var progress by mutableStateOf(0f)
    var status by mutableStateOf("")
    var ready by mutableStateOf<Release?>(null)
    var install by mutableStateOf(false)

    fun checkUpdate(t: AppStrings) {
        if (busy || result != null) return
        checking = true
        status = ""
        ready = null
        progress = 0f
        viewModelScope.launch {
            try {
                result = withContext(Dispatchers.IO) { latestRelease() }
                if (result == null) status = t.updateMissing
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                status = t.updateFailed
            } finally { checking = false }
        }
    }

    fun confirmDownload(t: AppStrings) {
        val release = result ?: return
        if (busy || !newerVersion(release.version, BuildConfig.VERSION_NAME)) return
        result = null
        downloading = true
        viewModelScope.launch {
            try {
                status = "${t.downloading} · v${release.version}"
                withContext(Dispatchers.IO) {
                    val dir = requireNotNull(apk.parentFile)
                    dir.mkdirs()
                    if (!verified(context, apk, release)) {
                        val temp = File.createTempFile("pending", ".apk", dir)
                        try {
                            download(release, temp) { progress = it }
                            require(verified(context, temp, release))
                            check(temp.renameTo(apk))
                        } finally { temp.delete() }
                    }
                }
                ready = release
                status = ""
                install = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                status = t.invalidApk
            } finally { downloading = false }
        }
    }
}

@Composable
internal fun InstallerHost() {
    val model = LocalUpdates.current
    val context = LocalContext.current
    val t = LocalStrings.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.packageManager.canRequestPackageInstalls()) model.install = true
        else model.status = t.installPermission
    }
    LifecycleResumeEffect(model.install) {
        if (model.install) {
            model.install = false
            try {
                if (!model.apk.isFile) {
                    model.ready = null
                    model.status = t.invalidApk
                } else if (!context.packageManager.canRequestPackageInstalls()) {
                    model.status = t.installPermission
                    permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")))
                } else {
                    model.status = ""
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", model.apk)
                    context.startActivity(Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
            } catch (_: Exception) { model.status = t.installFailed }
        }
        onPauseOrDispose { }
    }
}

@Composable
internal fun UpdateCheck() {
    val t = LocalStrings.current
    val model = LocalUpdates.current
    Text(t.updateHint, style = MaterialTheme.typography.bodySmall)
    OutlinedButton({ model.checkUpdate(t) }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) {
        if (model.checking) {
            CircularProgressIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.onSurface, strokeWidth = 2.dp)
        } else Text(t.checkUpdate)
    }
    model.result?.let { release ->
        val current = BuildConfig.VERSION_NAME
        val available = newerVersion(release.version, current)
        FrostedAlertDialog(
            onDismissRequest = model::dismiss,
            title = { Text(if (available) t.tr("Update available", "Pembaruan tersedia") else t.updateCurrent) },
            text = {
                Text(if (available) t.tr("Notify v${release.version} is available. Installed version: v$current.",
                    "Notify v${release.version} tersedia. Versi terpasang: v$current.")
                    else "Notify v$current")
            },
            confirmButton = {
                if (available) Button({ model.confirmDownload(t) }) { Text(t.tr("Download", "Unduh")) }
                else Button(model::dismiss) { Text(t.tr("OK", "Oke")) }
            },
            dismissButton = {
                if (available) TextButton(model::dismiss) { Text(t.tr("Later", "Nanti saja")) }
            }
        )
    }
    if (model.downloading) {
        if (model.progress > 0f) LinearProgressIndicator({ model.progress }, Modifier.fillMaxWidth())
        else LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (model.status.isNotEmpty()) Text(model.status, style = MaterialTheme.typography.bodySmall)
    model.ready?.let { release ->
        Button({ model.install = true }, Modifier.fillMaxWidth()) {
            Text("${t.installUpdate} · v${release.version}")
        }
    }
}
