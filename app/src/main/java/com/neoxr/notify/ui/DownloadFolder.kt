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
    if(uri==null)com.neoxr.notify.server.LanSession.automatic.value=emptySet()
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
        folder?.let {Text(DocumentsContract.getTreeDocumentId(it))}
        Button({picker.launch(folder)}){Text(t.tr("Choose folder","Pilih folder"))}
        if(folder!=null) TextButton({set(null)}){Text(t.tr("Use default","Pakai default"))}
        if(error) Text(t.tr("Folder access denied","Akses folder ditolak"),color=MaterialTheme.colorScheme.error)
    }
}
