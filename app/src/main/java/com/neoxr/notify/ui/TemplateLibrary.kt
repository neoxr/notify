package com.neoxr.notify.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.neoxr.notify.data.LocalVault
import org.json.JSONObject
import java.io.File

@Composable internal fun TemplateLibrary(payload:String,valid:Boolean,load:(String)->Unit) {
    val t=LocalStrings.current
    val c=LocalContext.current
    val file=remember { File(c.noBackupFilesDir,"templates.v1") }
    var open by remember { mutableStateOf(false) }
    TextButton({open=!open}) { Text(t.tr("Payload templates","Templat payload")) }
    if (!open) return
    var entries by remember { mutableStateOf(runCatching { if(file.exists()) JSONObject(LocalVault.read(file)) else JSONObject() }.getOrNull()) }
    val data=entries
    if (data==null) { Text(t.tr("Cannot open templates","Templat tidak bisa dibuka")); return }
    var name by remember { mutableStateOf("") }
    fun save(remove:Boolean) {
        val next=JSONObject(data.toString())
        if (remove) next.remove(name.trim()) else next.put(name.trim(),payload)
        runCatching { LocalVault.write(file,next.toString()) }.onSuccess { entries=next; name="" }
            .onFailure { android.widget.Toast.makeText(c,t.backupFailed,android.widget.Toast.LENGTH_SHORT).show() }
    }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        data.keys().forEach { key -> TextButton({name=key;load(data.getString(key))}) { Text(key) } }
    }
    Field(t.tr("Template name","Nama templat"),name) { name=it.take(40) }
    Row {
        val existing=data.has(name.trim())
        TextButton({save(false)},enabled=valid && name.isNotBlank() && (existing || data.length()<20)) {
            Text(if (existing) t.tr("Replace","Timpa") else t.tr("Save","Simpan"))
        }
        if(existing) TextButton({save(true)}) { Text(t.delete) }
    }
}
