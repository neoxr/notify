package com.neoxr.notify.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.*

internal class AppLock(private val context: Context) {
    private val prefs = context.getSharedPreferences("local-lock",Context.MODE_PRIVATE)
    var mode by mutableStateOf(prefs.getString("mode","off") ?: "off")
        private set
    var delay by mutableIntStateOf(prefs.getInt("delay",0))
        private set
    var locked by mutableStateOf(mode != "off")
    private var left: Long? = null
    fun stopped() { left = SystemClock.elapsedRealtime() }
    fun started() {
        val elapsed = left?.let { SystemClock.elapsedRealtime() - it }
        left = null
        if (elapsed != null && elapsed >= delay * 1000L && mode != "off") locked = true
    }

    private fun hash(code: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(code.toCharArray(),salt,600000,256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
    }
    suspend fun configure(kind: String, code: String, seconds: Int) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val digest = withContext(Dispatchers.Default) { hash(code,salt) }
        val encoder = Base64.getEncoder()
        prefs.edit().clear().putString("mode",kind).putInt("delay",seconds)
            .putString("salt",encoder.encodeToString(salt)).putString("hash",encoder.encodeToString(digest)).apply()
        mode = kind
        delay = seconds
        com.neoxr.notify.notify.NotifyWidget.refresh(context)
    }
    suspend fun verify(code: String): Boolean {
        if (prefs.getLong("blocked",0) > System.currentTimeMillis()) return false
        val decoder = Base64.getDecoder()
        val salt = decoder.decode(prefs.getString("salt",""))
        val expected = decoder.decode(prefs.getString("hash",""))
        val valid = withContext(Dispatchers.Default) { MessageDigest.isEqual(expected,hash(code,salt)) }
        val count = if (valid) 0 else prefs.getInt("attempts",0)+1
        prefs.edit().putInt("attempts",count).putLong("blocked",if (count >= 5) System.currentTimeMillis()+30000 else 0).apply()
        return valid
    }
}

internal val LocalLock = staticCompositionLocalOf<AppLock> { error("Lock unavailable") }

@Composable
private fun Code(kind: String, label: String, value: String, update: (String) -> Unit) {
    if (kind == "pattern") {
        Text(label)
        Column(Modifier.fillMaxWidth(),horizontalAlignment = Alignment.CenterHorizontally) {
            repeat(3) { row ->
                Row { repeat(3) { col ->
                    val n = (row*3+col+1).toString()
                    TextButton({ if (!value.contains(n)) update(value+n) }, Modifier.size(54.dp)) {
                        Text(if (value.contains(n)) "●" else "○",style = MaterialTheme.typography.titleLarge)
                    }
                } }
            }
            TextButton({ update("") }) { Text(LocalStrings.current.tr("Reset","Ulangi")) }
        }
    } else {
        OutlinedTextField(value,{ if (it.length <= 128 && (kind != "pin" || it.all(Char::isDigit))) update(it) },
            Modifier.fillMaxWidth(),singleLine = true,label = { Text(label) },
            keyboardOptions = KeyboardOptions(keyboardType = if (kind=="pin") KeyboardType.NumberPassword else KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),colors = notifyFieldColors())
    }
}

@Suppress("DEPRECATION")
@Composable
internal fun LockControls(setup: Boolean) {
    val lock = LocalLock.current
    val c = LocalContext.current
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val modes = linkedMapOf("off" to t.tr("None","Tanpa kunci"),"pin" to "PIN","password" to t.password,
        "pattern" to t.tr("Pattern","Pola"),"device" to t.tr("Device credential","Kunci perangkat"))
    if (Build.VERSION.SDK_INT >= 28) modes["bio"] = t.tr("Biometric","Biometrik")
    var kind by remember { mutableStateOf(lock.mode) }
    var seconds by remember { mutableIntStateOf(lock.delay) }
    var first by remember(kind) { mutableStateOf("") }
    var confirm by remember(kind) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val label = t.tr("App lock","Kunci aplikasi")
    fun error() { Toast.makeText(c,t.tr("Authentication failed or unavailable. After 5 failures wait 30 seconds.",
        "Autentikasi gagal atau tidak tersedia. Setelah 5 percobaan tunggu 30 detik."),Toast.LENGTH_LONG).show() }
    fun accept() {
        if (setup) {
            busy = true
            scope.launch {
                lock.configure(kind,first,seconds)
                first = ""; confirm = ""; busy = false
                Toast.makeText(c,t.tr("Saved","Disimpan"),Toast.LENGTH_SHORT).show()
            }
        } else lock.locked = false
    }
    val credential = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) accept() else error()
    }
    fun device() {
        val intent = c.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(label,"Notify")
        if (intent != null) credential.launch(intent) else error()
    }
    val secret = kind in setOf("pin","pattern","password")
    if (setup) {
        Text(t.tr("Current","Saat ini") + " · " + modes[lock.mode])
        Chips(modes.values.toList(),modes[kind].orEmpty()) { name -> kind = modes.entries.first { it.value == name }.key }
        if (kind != "off") {
            Text(t.tr("Lock after leaving Notify","Kunci setelah meninggalkan Notify"))
            val choices = listOf(t.tr("Immediately","Langsung"),"30 s","1 min","5 min","15 min","30 min")
            val values = listOf(0,30,60,300,900,1800)
            Chips(choices,choices[values.indexOf(seconds)]) { seconds = values[choices.indexOf(it)] }
        }
    }
    if (secret) {
        if (setup) Text(t.tr("PIN: 6+ digits. Password: 8+ characters. Pattern: tap 4+ distinct dots in order. Forgotten codes cannot be recovered.",
            "PIN minimal 6 angka, sandi 8 karakter, pola ketuk 4 titik berbeda secara berurutan. Kode yang lupa tidak dapat dipulihkan."))
        Code(kind,modes[kind].orEmpty(),first) { first = it }
        if (setup) Code(kind,t.tr("Repeat","Ulangi"),confirm) { confirm = it }
    }
    val minimum = when(kind) { "pin" -> 6; "pattern" -> 4; else -> 8 }
    Button({
        when {
            kind == "device" -> device()
            kind == "bio" && Build.VERSION.SDK_INT >= 28 -> {
                val builder = BiometricPrompt.Builder(c).setTitle(label)
                    .setNegativeButton(t.cancelColor,c.mainExecutor) { _, _ -> }
                builder.build().authenticate(CancellationSignal(),c.mainExecutor,object: BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { accept() }
                    override fun onAuthenticationError(code: Int, message: CharSequence?) { error() }
                })
            }
            setup -> accept()
            else -> {
                busy = true
                scope.launch {
                    if (lock.verify(first)) accept() else error()
                    first = ""; busy = false
                }
            }
        }
    },Modifier.fillMaxWidth(),enabled = !busy && (!secret || (first.isNotBlank() && (!setup || (first.length >= minimum && first == confirm))))) {
        Text(if (setup) t.tr("Save lock","Simpan kunci") else t.tr("Unlock","Buka kunci"))
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (!setup && kind == "bio") OutlinedButton({ device() }) { Text(modes.getValue("device")) }
}

@Composable
internal fun LockedScreen() {
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp,Alignment.CenterVertically)) {
        Text("Notify",style = MaterialTheme.typography.headlineMedium)
        LockControls(false)
    }
}
