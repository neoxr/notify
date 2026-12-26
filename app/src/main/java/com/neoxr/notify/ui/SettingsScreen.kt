package com.neoxr.notify.ui

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.neoxr.notify.data.AppSettings
import com.neoxr.notify.data.SettingsRepository
import com.neoxr.notify.notify.NotificationHelper

private data class NotificationPreset(
    val id: String,
    val label: String,
    val importance: Int,
    val sound: Boolean,
    val vibrate: Boolean,
    val icon: String,
    val ledHex: String
)

private val presets = listOf(
    NotificationPreset("default", "Default", 4, true, true, "bell", "#FFFFFF"),
    NotificationPreset("chat", "Chat", 4, true, true, "chat", "#22C55E"),
    NotificationPreset("urgent", "Urgent", 5, true, true, "alert", "#EF4444"),
    NotificationPreset("silent", "Silent", 2, false, false, "check", "#64748B"),
    NotificationPreset("minimal", "Minimal", 3, false, false, "star", "#8B5CF6")
)

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun SettingsScreen(settings: AppSettings, repo: SettingsRepository) {
    val context = LocalContext.current
    val t = LocalStrings.current
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val sections = linkedMapOf("general" to t.notificationPanel, "alerts" to t.tr("Rules & quiet hours","Aturan dan jam senyap"),
        "speech" to "Text to Speech", "appearance" to t.appearance,
        "security" to t.tr("Security & privacy","Keamanan dan privasi"),
        "storage" to t.tr("History & storage","Riwayat dan penyimpanan"),
        "backup" to t.tabBackup,
        "stats" to t.tr("Statistics","Statistik"), "tools" to t.tr("Developer tools","Alat pengembang"), "about" to t.about)
    androidx.activity.compose.BackHandler(page.isNotEmpty()) { page = "" }
    androidx.compose.animation.AnimatedContent(page, transitionSpec = { pageSlide(targetState.isNotEmpty()) },
        label = "settings") { current ->
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            if (current.isEmpty()) Text(t.tabSettings, style = MaterialTheme.typography.headlineMedium)
            else BackButton(t.tabSettings) { page = "" }
        }
        if (current.isEmpty()) {
            sections.forEach { (key,label) ->
                item {
                    androidx.compose.material3.Surface(onClick = { page = key }, shape = MaterialTheme.shapes.large) {
                        Row(Modifier.fillMaxWidth().padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(label,Modifier.weight(1f),style = MaterialTheme.typography.titleMedium)
                            Glyph(com.neoxr.notify.R.drawable.line_next,18)
                        }
                    }
                }
            }
        }
        if (current == "general") item {
        Panel(t.notificationPanel) {
            Text(
                text = t.preset,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { preset ->
                    FilterChip(
                        selected = settings.preset == preset.id,
                        onClick = {
                            repo.update {
                                it.copy(
                                    preset = preset.id,
                                    importance = preset.importance,
                                    sound = preset.sound,
                                    vibrate = preset.vibrate,
                                    icon = preset.icon,
                                    ledColor = preset.ledHex
                                )
                            }
                        },
                        label = { Text(t.presetLabel(preset.id)) }
                    )
                }
            }

            OutlinedTextField(
                shape = MaterialTheme.shapes.small,
                colors = notifyFieldColors(),
                value = settings.titleTemplate,
                onValueChange = { value ->
                    repo.update { it.copy(titleTemplate = value, preset = "custom") }
                },
                label = { Text(t.titleTemplate) },
                supportingText = { Text(t.titleTemplateHint) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                shape = MaterialTheme.shapes.small,
                colors = notifyFieldColors(),
                value = settings.bodyTemplate,
                onValueChange = { value ->
                    repo.update { it.copy(bodyTemplate = value, preset = "custom") }
                },
                label = { Text(t.bodyTemplate) },
                supportingText = {
                    Text(t.bodyTemplateHint)
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = t.importance,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = t.importanceLabel(settings.importance),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = settings.importance.coerceIn(2, 5).toFloat(),
                    onValueChange = { value ->
                        repo.update {
                            it.copy(importance = value.toInt().coerceIn(2, 5), preset = "custom")
                        }
                    },
                    valueRange = 2f..5f,
                    steps = 2
                )
            }

            SwitchRow(
                title = t.sound,
                checked = settings.sound,
                onCheckedChange = { value ->
                    repo.update { it.copy(sound = value, preset = "custom") }
                }
            )
            if (settings.sound) SoundPicker(settings, repo)
            SwitchRow(
                title = t.vibration,
                checked = settings.vibrate,
                onCheckedChange = { value ->
                    repo.update { it.copy(vibrate = value, preset = "custom") }
                }
            )
            SwitchRow(
                title = t.showRawInNotification,
                subtitle = t.showRawHint,
                checked = settings.showRaw,
                onCheckedChange = { value ->
                    repo.update { it.copy(showRaw = value, preset = "custom") }
                }
            )

            ColorPicker(t.notificationColorLed, settings.ledColor, ledOptions) { value ->
                repo.update { it.copy(ledColor = value, preset = "custom") }
            }

            Text(
                text = t.icon,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NotificationHelper.iconKeys.forEach { key ->
                    FilterChip(
                        selected = settings.icon == key,
                        onClick = {
                            repo.update { it.copy(icon = key, preset = "custom") }
                        },
                        label = { Text(t.iconLabel(key)) }
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(t.openSystemNotificationSettings)
            }
        }
        }

        if (current == "appearance") item {
        Panel(t.appearance) {
            Text(
                text = t.theme,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            val themes = listOf("system" to t.themeSystem, "dark_blur" to "Dark Blur",
                "light_blur" to "Light Blur", "light" to t.themeLight, "dark" to t.themeDark, "amoled" to "AMOLED")
            val selectedTheme=resolveTheme(settings.themeMode,androidx.compose.foundation.isSystemInDarkTheme())
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                themes.forEach { (id, label) ->
                    FilterChip(
                        selected = selectedTheme.id == id,
                        onClick = { repo.update { it.copy(themeMode = id) } },
                        label = { Text(label) }
                    )
                }
            }
            Text(t.fontChoice, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to t.appFont, true to t.androidFont).forEach { (system, label) ->
                    FilterChip(selected = settings.systemFont == system,
                        onClick = { repo.update { it.copy(systemFont = system) } },
                        label = { Text(label) })
                }
            }
            Text(
                text = t.languageLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val languages = listOf("system" to t.tr("System","Sistem"), "en" to t.languageEnglish, "id" to t.languageIndonesian, "ja" to "日本語", "ko" to "한국어")
                languages.forEach { (id, label) ->
                    FilterChip(
                        selected = settings.language == id,
                        onClick = { repo.update { it.copy(language = id) } },
                        label = { Text(label) }
                    )
                }
            }
            Personalize(settings,repo)
            AccentPicker(settings.accent) { value -> repo.update { it.copy(accent = value) } }
        }
        }

        if (current == "stats") item { Statistics() }
        if (current == "about") item { AboutPanel() }
        if (current == "alerts") item { AlertControls(settings,repo) }
        if (current == "speech") item { VoiceControls(settings,repo) }
        if (current == "security") item { SecurityControls(settings,repo) }
        if (current == "storage") {
            item { StorageControls(settings,repo) }
            item { androidx.compose.foundation.layout.Box(Modifier.padding(top=8.dp)){DownloadFolder()} }
        }
        if (current == "backup") item { BackupPanel(settings, repo) }
        if (current == "tools") item { DeveloperTools(settings) }
    }
    }
}

@Composable
internal fun SwitchRow(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onTertiary,
                checkedTrackColor = MaterialTheme.colorScheme.tertiary,
                checkedBorderColor = MaterialTheme.colorScheme.tertiary,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.background,
                uncheckedBorderColor = MaterialTheme.colorScheme.outline
            )
        )
    }
}

@Composable
internal fun NetworkSettings(settings: AppSettings, repo: SettingsRepository) {
    val context = LocalContext.current
    val t = LocalStrings.current
    var portText by remember(settings.port) { mutableStateOf(settings.port.toString()) }
    val portValue = portText.toIntOrNull()
    val portValid = portValue != null && portValue in 1024..65535
    Panel(t.server) {
        OutlinedTextField(
            shape = MaterialTheme.shapes.small,
            colors = notifyFieldColors(),
            value = portText,
            onValueChange = { value ->
                val digits = value.filter { it.isDigit() }.take(5)
                portText = digits
                digits.toIntOrNull()?.let { port ->
                    if (port in 1024..65535) repo.update { it.copy(port = port) }
                }
            },
            label = { Text(t.port) },
            isError = !portValid,
            supportingText = {
                Text(if (portValid) t.portRange else t.invalidPort)
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            shape = MaterialTheme.shapes.small,
            colors = notifyFieldColors(),
            value = settings.path,
            onValueChange = { raw ->
                val prefixed = if (raw.startsWith("/")) raw else "/$raw"
                if (prefixed.matches(Regex("^/[A-Za-z0-9_./~-]*$"))) {
                    repo.update { it.copy(path = prefixed) }
                }
            },
            label = { Text(t.customPath) },
            supportingText = { Text(t.customPathHint) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            shape = MaterialTheme.shapes.small,
            colors = notifyFieldColors(),
            value = settings.publicUrl,
            onValueChange = { value -> repo.update { it.copy(publicUrl = value.trim()) } },
            label = { Text(t.customPublicUrlLabel) },
            supportingText = {
                Text(t.customPublicUrlHint)
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            shape = MaterialTheme.shapes.small,
            colors = notifyFieldColors(),
            value = settings.token,
            onValueChange = { value -> repo.update { it.copy(token = value) } },
            label = { Text(t.tokenOptional) },
            supportingText = {
                Text(t.tokenHint)
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton({
            val bytes = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            repo.update { it.copy(token = bytes.joinToString("") { byte -> "%02x".format(byte) }) }
        }) { Text(t.tr("Generate new token","Buat token baru")) }
        SwitchRow(
            title = t.tr("Keep LAN awake","Jaga koneksi LAN tetap aktif"),
            subtitle = t.tr("Uses more battery. Enable if LAN messages are delayed while the screen is off. FCM is unaffected.",
                "Lebih boros baterai. Aktifkan jika pesan LAN terlambat saat layar mati. FCM tetap berjalan."),
            checked = settings.keepLanAwake,
            onCheckedChange = { value -> repo.update { it.copy(keepLanAwake = value) } }
        )
        SwitchRow(
            title = t.autoStartOnBoot,
            subtitle = t.autoStartOnBootHint,
            checked = settings.autoStart,
            onCheckedChange = { value -> repo.update { it.copy(autoStart = value) } }
        )
        OutlinedButton(
            onClick = {
                val powerManager = context.getSystemService(PowerManager::class.java)
                val ignoring = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
                if (ignoring) {
                    Toast.makeText(
                        context,
                        t.batteryAlreadyDisabled,
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    runCatching {
                        context.startActivity(
                            Intent(
                                AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    }.onFailure {
                        runCatching {
                            context.startActivity(
                                Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            )
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(t.disableBatteryOptimization)
        }
    }
}
