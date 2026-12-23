package com.neoxr.notify.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neoxr.notify.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun prefs(c:Context)=c.getSharedPreferences("downloads",Context.MODE_PRIVATE)
internal fun tree(c:Context)=prefs(c).getString("folder",null)?.let(Uri::parse)
internal fun folderFile(c:Context,name:String,mime:String):Uri?{
    val folder=tree(c) ?: return null
    val parent=DocumentsContract.buildDocumentUriUsingTree(folder,DocumentsContract.getTreeDocumentId(folder))
    return requireNotNull(DocumentsContract.createDocument(c.contentResolver,parent,mime,name))
}
internal fun setTree(c:Context,uri:Uri?){
    val flags=Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    if(uri!=null)c.contentResolver.takePersistableUriPermission(uri,flags)
    tree(c)?.takeIf {it!=uri}?.let{runCatching {c.contentResolver.releasePersistableUriPermission(it,flags)}}
    prefs(c).edit().putString("folder",uri?.toString()).apply()
    if(uri==null)com.neoxr.notify.server.LanSession.rooms.forEach {it.automatic.value=emptySet()}
}
internal data class FolderLabel(val name:String,val parent:String="")

internal fun storageLabel(id:String,t:AppStrings):FolderLabel {
    val volume=if(id.substringBefore(':')=="primary")t.tr("Internal storage","Penyimpanan internal")
        else t.tr("External storage","Penyimpanan eksternal")
    val parts=id.substringAfter(':',"").split('/').filter {it.isNotBlank()}
    if(parts.isEmpty())return FolderLabel(volume)
    return FolderLabel(parts.last(),(listOf(volume)+parts.dropLast(1)).joinToString("  ›  "))
}

@Composable private fun SelectedFolder(uri:Uri){
    val c=LocalContext.current
    val t=LocalStrings.current
    var label by remember(uri,t.language){mutableStateOf<FolderLabel?>(null)}
    LaunchedEffect(uri,t.language){
        val id=DocumentsContract.getTreeDocumentId(uri)
        label=if(uri.authority=="com.android.externalstorage.documents")storageLabel(id,t)
        else withContext(Dispatchers.IO){
            val name=runCatching {
                val doc=DocumentsContract.buildDocumentUriUsingTree(uri,id)
                c.contentResolver.query(doc,arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use {
                    if(it.moveToFirst())it.getString(0) else null
                }
            }.getOrNull()
            FolderLabel(name?.takeIf {it.isNotBlank()} ?: t.tr("Selected folder","Folder terpilih"))
        }
    }
    val folder=label ?: return
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Surface(shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.onSurface.copy(alpha=.06f)){
            Box(Modifier.size(42.dp),contentAlignment=Alignment.Center){
                Glyph(R.drawable.line_download_folder,22,MaterialTheme.colorScheme.onSurface)
            }
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
            Text(folder.name,style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
            if(folder.parent.isNotEmpty())Text(folder.parent,style=MaterialTheme.typography.bodySmall,
                color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable internal fun DownloadFolder(){
    val c=LocalContext.current
    val t=LocalStrings.current
    var folder by remember {mutableStateOf(tree(c))}
    var error by remember {mutableStateOf(false)}
    fun set(uri:Uri?){
        error=runCatching {setTree(c,uri);folder=uri}.isFailure
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){if(it!=null)set(it)}
    Panel(t.tr("Download folder","Folder unduhan")){
        Text(t.tr("Notification images and LAN files","Gambar notifikasi dan file LAN"))
        folder?.let {key(it){SelectedFolder(it)}}
        Button({picker.launch(folder)}){Text(t.tr("Choose folder","Pilih folder"))}
        if(folder!=null) TextButton({set(null)}){Text(t.tr("Use default","Pakai default"))}
        if(error) Text(t.tr("Folder access denied","Akses folder ditolak"),color=MaterialTheme.colorScheme.error)
    }
}
