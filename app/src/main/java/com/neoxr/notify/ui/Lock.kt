package com.neoxr.notify.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import com.neoxr.notify.R
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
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

internal const val DEFAULT_LOCK_SECONDS = 300
internal val lockDelays = listOf(0,30,60,300,900,1800)
internal fun validPin(value: String) = value.length == 6 && value.all { it in '0'..'9' }

internal fun autoSubmit(kind: String, value: String, setup: Boolean, fixedPin: Boolean): Boolean =
    !setup && when (kind) {
        "pin" -> fixedPin && validPin(value)
        "pattern" -> value.length in 4..9
        else -> false
    }

internal class AppLock(private val context: Context) {
    private val prefs = context.getSharedPreferences("local-lock",Context.MODE_PRIVATE)
    var mode by mutableStateOf(prefs.getString("mode","off") ?: "off")
        private set
    var delay by mutableIntStateOf(prefs.getInt("delay",DEFAULT_LOCK_SECONDS)
        .takeIf { it in lockDelays && mode != "off" } ?: DEFAULT_LOCK_SECONDS)
        private set
    var locked by mutableStateOf(mode != "off")
    val legacyPin get() = mode == "pin" && !prefs.getBoolean("sixDigits",false)
    private var left: Long? = null
    fun stopped() { left = SystemClock.elapsedRealtime() }
    fun started() {
        val elapsed = left?.let { SystemClock.elapsedRealtime() - it }
        left = null
        if (elapsed != null && elapsed >= delay * 1000L && mode != "off") locked = true
    }
    fun changeDelay(seconds: Int) {
        require(seconds in lockDelays)
        prefs.edit().putInt("delay",seconds).apply()
        delay = seconds
    }

    private fun hash(code: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(code.toCharArray(),salt,600000,256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
    }

    suspend fun configure(kind: String, code: String) {
        val editor = prefs.edit().clear()
        if (kind in setOf("pin","pattern","password")) {
            require(when (kind) {
                "pin" -> validPin(code)
                "pattern" -> code.length in 4..9 && code.toSet().size == code.length && code.all { it in '1'..'9' }
                else -> code.length in 8..128 && code.isNotBlank()
            })
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val digest = withContext(Dispatchers.Default) { hash(code,salt) }
            val encoder = Base64.getEncoder()
            editor.putString("salt",encoder.encodeToString(salt)).putString("hash",encoder.encodeToString(digest))
                .putBoolean("sixDigits", kind == "pin")
        } else require(kind in setOf("off","bio","device"))
        if (kind == "off") {
            delay = DEFAULT_LOCK_SECONDS
            locked = false
            left = null
        }
        editor.putString("mode",kind).putInt("delay",delay).apply()
        mode = kind
        com.neoxr.notify.notify.NotifyWidget.refresh(context)
    }

    suspend fun verify(code: String): Boolean {
        if (code.isEmpty() || prefs.getLong("blocked",0) > System.currentTimeMillis()) return false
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
private fun NotifyBadge() {
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp),contentAlignment = Alignment.Center) {
        Box(Modifier.size(76.dp).background(androidx.compose.ui.res.colorResource(R.color.ic_launcher_background),
            MaterialTheme.shapes.large),contentAlignment = Alignment.Center) {
            Glyph(R.drawable.ic_launcher_foreground, 76, Color.White)
        }
    }
}

@Composable
private fun PinInput(label: String, value: String, update: (String)->Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val palette = MaterialTheme.colorScheme
    Text(label,style = MaterialTheme.typography.labelLarge)
    BasicTextField(value = value,onValueChange = { next ->
        if (next.all { it in '0'..'9' }) update(next.take(6))
    },singleLine = true,modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        interactionSource = interaction,visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        textStyle = androidx.compose.ui.text.TextStyle(color = Color.Transparent),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.Transparent),
        decorationBox = { inner ->
            Box {
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    repeat(6) { n ->
                        val focus = focused && n == value.length.coerceAtMost(5)
                        Box(Modifier.weight(1f).height(50.dp)
                            .background(palette.surfaceVariant,MaterialTheme.shapes.small)
                            .border(1.dp, palette.onSurface.copy(alpha = if (focus) .22f else .06f), MaterialTheme.shapes.small),
                            contentAlignment = Alignment.Center) {
                            if (n < value.length) Box(Modifier.size(10.dp).background(palette.primary,CircleShape))
                        }
                    }
                }
                Box(Modifier.matchParentSize()) { inner() }
            }
        })
}

@Composable
private fun PatternInput(value: String, update: (String)->Unit) {
    val palette = MaterialTheme.colorScheme
    val latestUpdate by rememberUpdatedState(update)
    var path by remember { mutableStateOf("") }
    var tip by remember { mutableStateOf<Offset?>(null) }
    val hint = LocalStrings.current.tr("Draw a pattern through at least four dots","Geser melewati minimal empat titik")
    Text(hint,style = MaterialTheme.typography.bodyMedium)
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        Canvas(Modifier.widthIn(max=248.dp).fillMaxWidth().aspectRatio(1f)
            .semantics { contentDescription = hint }
            .pointerInput(Unit) {
                val step = size.width / 3f
                fun addPoint(position: Offset) {
                    val x = (position.x / step).toInt()
                    val y = (position.y / step).toInt()
                    if (x !in 0..2 || y !in 0..2) return
                    val center = Offset((x+.5f)*step,(y+.5f)*step)
                    val dot = ('1'.code + y*3+x).toChar()
                    if ((center-position).getDistance() < step*.32f && dot !in path) path += dot
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    path = ""
                    var previous = down.position
                    tip = previous
                    addPoint(previous)
                    try {
                        while (true) {
                            val point = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            val delta = point.position - previous
                            val samples = (delta.getDistance() / (step*.15f)).toInt().coerceIn(0,48)+1
                            for (n in 1..samples) addPoint(previous + delta * (n.toFloat()/samples))
                            previous = point.position
                            tip = previous
                            point.consume()
                            if (!point.pressed) {
                                latestUpdate(path)
                                break
                            }
                        }
                    } finally { tip = null; path = "" }
                }
            }) {
            val shown = if (tip == null) value else path
            val cell = size.width/3f
            fun center(c: Char): Offset {
                val n = c-'1'
                return Offset((n%3+.5f)*cell,(n/3+.5f)*cell)
            }
            val stroke = palette.onSurface.copy(alpha = .32f)
            shown.zipWithNext { a,b -> drawLine(stroke,center(a),center(b),2.dp.toPx()) }
            if (shown.isNotEmpty()) tip?.let { drawLine(stroke,center(shown.last()),it,2.dp.toPx()) }
            for (dot in '1'..'9') {
                val active = dot in shown
                drawCircle(palette.onSurface.copy(alpha = if (active) .62f else .36f),
                    (if (active) 4.dp else 3.dp).toPx(),center(dot))
            }
        }
    }
}

@Composable
private fun Code(kind: String, label: String, value: String, fixedPin: Boolean, onDone: (() -> Unit)? = null, update: (String) -> Unit) {
    when {
        kind == "pin" && fixedPin -> PinInput(label,value,update)
        kind == "pattern" -> PatternInput(value,update)
        else -> OutlinedTextField(value,{ if (it.length <= 128 && (kind != "pin" || it.all(Char::isDigit))) update(it) },
            Modifier.fillMaxWidth(),singleLine = true,label = { Text(label) },
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() ?: defaultKeyboardAction(ImeAction.Done) }),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = if (kind=="pin") KeyboardType.NumberPassword else KeyboardType.Password),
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
    var kind by remember(lock.mode) { mutableStateOf(lock.mode) }
    var repeating by remember(kind) { mutableStateOf(false) }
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
                try {
                    lock.configure(kind, first)
                    first = ""; confirm = ""; repeating = false
                    Toast.makeText(c,t.tr("Saved","Disimpan"),Toast.LENGTH_SHORT).show()
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { error() }
                finally { busy = false }
            }
        } else lock.locked = false
    }
    fun verify(code: String) {
        if (busy || setup || !lock.locked) return
        busy = true
        scope.launch {
            try {
                if (lock.verify(code)) accept() else error()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error() }
            finally { first = ""; busy = false }
        }
    }
    val credential = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) accept() else error()
    }
    val keyguard = c.getSystemService(KeyguardManager::class.java)
    val recovery = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && !setup && lock.locked &&
            lock.mode == kind && kind in listOf("pin","password","pattern") && keyguard.isDeviceSecure) {
            busy = true
            scope.launch {
                try {
                    lock.configure("device", "")
                    lock.locked = false
                    Toast.makeText(c,t.tr("Device lock enabled. Set a new code in Security & privacy.",
                        "Kunci perangkat aktif. Atur kode baru di Keamanan dan privasi."),Toast.LENGTH_LONG).show()
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { error() }
                finally { busy = false }
            }
        }
    }
    fun device(recover: Boolean = false) {
        if (!keyguard.isDeviceSecure) {
            Toast.makeText(c,t.tr("No secure screen lock is available.","Kunci layar perangkat tidak tersedia."),Toast.LENGTH_LONG).show()
            return
        }
        val detail = if (recover) t.tr("Replace the Notify app lock with this device’s screen lock.",
            "Ganti kunci Notify dengan kunci layar perangkat ini.") else "Notify"
        try {
            val intent = keyguard.createConfirmDeviceCredentialIntent(label,detail)
            if (intent == null) error() else if (recover) recovery.launch(intent) else credential.launch(intent)
        } catch (_: android.content.ActivityNotFoundException) { error() }
    }
    val secret = kind in setOf("pin","pattern","password")
    if (!setup) NotifyBadge()
    val fixed = setup || !lock.legacyPin
    if (setup) {
        Text(t.tr("Current","Saat ini") + " · " + modes[lock.mode],style=MaterialTheme.typography.titleMedium)
        Chips(modes.values.toList(),modes[kind].orEmpty()) { name ->
            if (!busy) kind = modes.entries.first { it.value == name }.key
        }
        if (kind != "off" || lock.mode != "off") {
            Text(t.tr("Lock after leaving Notify","Kunci setelah meninggalkan Notify"))
            val choices = listOf(t.tr("Immediately","Langsung"),"30 s","1 min","5 min","15 min","30 min")
            Chips(choices,choices[lockDelays.indexOf(lock.delay)]) { lock.changeDelay(lockDelays[choices.indexOf(it)]) }
            Text(t.tr("Delay changes are saved immediately.","Perubahan waktu langsung disimpan."),
                style = MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        Text(t.tr("Unlock Notify","Buka Notify"),style=MaterialTheme.typography.headlineSmall)
    }
    if (secret) {
        if (setup && kind != "pattern") Text(if (kind=="pin") t.tr("Enter exactly six digits.","Masukkan tepat enam angka.")
            else t.tr("Use at least eight characters.","Gunakan minimal delapan karakter."))
        if (kind == "pattern" && setup) {
            Text(if (repeating) t.tr("Repeat pattern","Ulangi pola") else modes.getValue(kind))
            key(repeating) {
                PatternInput(if (repeating) confirm else first) {
                    if (repeating) confirm = it else first = it
                }
            }
            if (repeating) TextButton({ first=""; confirm=""; repeating=false }) { Text(t.tr("Start over","Mulai ulang")) }
        } else {
            // Older PINs have no stored length. Submit those with the keyboard Done action.
            val done: (() -> Unit)? = if (!setup && kind == "pin" && !fixed) {
                { if (first.length >= 6) verify(first) }
            } else null
            Code(kind,modes[kind].orEmpty(),first,fixed,done) { value ->
                if (!busy) {
                    first = value
                    if (autoSubmit(kind,value,setup,fixed)) verify(value)
                }
            }
            if (done != null) Text(t.tr("Press Done on the keyboard after entering the PIN.",
                "Tekan Selesai pada keyboard setelah memasukkan PIN."))
            if (setup) Code(kind,t.tr("Repeat","Ulangi"),confirm,true) { confirm = it }
        }
        if (setup && confirm.isNotEmpty() && confirm != first) Text(t.tr("Does not match","Tidak cocok"),
            color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
    }
    val valid = when (kind) {
        "pin" -> if (fixed) validPin(first) else first.length >= 6
        "pattern" -> first.length >= 4
        "password" -> first.length >= 8 && first.isNotBlank()
        else -> true
    }
    val nextPattern = setup && kind == "pattern" && !repeating
    if (setup || !secret || kind == "password") Button({
        when {
            nextPattern -> repeating = true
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
            else -> verify(first)
        }
    },Modifier.fillMaxWidth(),enabled = !busy && valid && (!setup || !secret || nextPattern || first == confirm)) {
        Text(when {
            nextPattern -> t.tr("Continue","Lanjut")
            !setup -> t.tr("Unlock","Buka kunci")
            kind == "off" -> t.tr("Disable lock","Nonaktifkan kunci")
            else -> t.tr("Save lock","Simpan kunci")
        })
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (!setup && secret) {
        val forgot = when (kind) {
            "pin" -> t.tr("Forgot PIN?","Lupa PIN?")
            "pattern" -> t.tr("Forgot pattern?","Lupa pola?")
            else -> t.tr("Forgot password?","Lupa sandi?")
        }
        TextButton({ device(recover = true) },Modifier.fillMaxWidth(),enabled = !busy) {
            Text(forgot)
        }
        Text(t.tr("Verify your screen lock to switch Notify to device credentials.",
            "Verifikasi kunci layar untuk mengganti kunci Notify dengan kunci perangkat."),
            style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (!setup && kind == "bio") OutlinedButton({ device() }) { Text(modes.getValue("device")) }
}

@Composable
internal fun LockedScreen() {
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp,Alignment.CenterVertically)) {
        LockControls(false)
    }
}
