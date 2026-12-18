package com.neoxr.notify.ui

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import com.neoxr.notify.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal data class Release(val version: String, val url: String, val certificate: String?)

internal fun parseRelease(json: JSONObject, repo: String): Release? {
    if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
    val tag = json.getString("tag_name")
    if (!tag.matches(Regex("v[0-9]{1,9}(\\.[0-9]{1,9}){2,3}"))) return null
    val url = "https://github.com/$repo/releases/download/$tag/Notify-$tag.apk"
    val assets = json.getJSONArray("assets")
    if ((0 until assets.length()).none {
            assets.getJSONObject(it).optString("browser_download_url").equals(url, ignoreCase = true)
        }) return null
    val cert = Regex("(?i)Signing certificate: ([0-9a-f]{64})\\b").find(json.optString("body"))
    return Release(tag.drop(1), url, cert?.groupValues?.get(1))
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

@Suppress("DEPRECATION")
private fun installedCertificate(context: Context): String {
    val pm = context.packageManager
    val signature = if (Build.VERSION.SDK_INT >= 28) {
        pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            .signingInfo!!.apkContentsSigners.single()
    } else {
        pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures!!.single()
    }
    return MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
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

@Composable
internal fun UpdateCheck() {
    val t = LocalStrings.current
    val context = LocalContext.current.applicationContext
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var update by remember { mutableStateOf<Release?>(null) }
    OutlinedButton(onClick = {
        checking = true
        status = ""
        update = null
        scope.launch {
            try {
                val release = withContext(Dispatchers.IO) { latestRelease() }
                when {
                    release == null -> status = t.updateMissing
                    !newerVersion(release.version, BuildConfig.VERSION_NAME) -> status = t.updateCurrent
                    release.certificate != null && !release.certificate.equals(installedCertificate(context), true) ->
                        status = t.updateMismatch
                    else -> update = release
                }
            } catch (_: Exception) {
                status = t.updateFailed
            } finally {
                checking = false
            }
        }
    }, enabled = !checking, modifier = Modifier.fillMaxWidth()) { Text(t.checkUpdate) }
    if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
    update?.let { release ->
        Button({
            runCatching { uri.openUri(release.url) }.onFailure { status = t.updateFailed }
        }, Modifier.fillMaxWidth()) { Text("${t.downloadUpdate} · v${release.version}") }
    }
}
