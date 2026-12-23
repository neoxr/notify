package com.neoxr.notify.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neoxr.notify.server.RoomClient
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlinx.coroutines.*
import org.json.JSONObject

private fun thumbnail(c:Context,uri:Uri):String {
    val opt=BitmapFactory.Options().apply {inSampleSize=1;inJustDecodeBounds=true}
    fun decode()=c.contentResolver.openInputStream(uri)?.use {BitmapFactory.decodeStream(it,null,opt)}
    decode()
    require(opt.outWidth>0 && opt.outHeight>0)
    while(maxOf(opt.outWidth,opt.outHeight)/opt.inSampleSize>768)opt.inSampleSize*=2
    opt.inJustDecodeBounds=false
    val bitmap=requireNotNull(decode())
    val n=minOf(bitmap.width,bitmap.height)
    val square=Bitmap.createBitmap(bitmap,(bitmap.width-n)/2,(bitmap.height-n)/2,n,n)
    val photo=Bitmap.createScaledBitmap(square,96,96,true)
    val out=ByteArrayOutputStream()
    check(photo.compress(Bitmap.CompressFormat.JPEG,72,out))
    return "data:image/jpeg;base64,"+Base64.getEncoder().encodeToString(out.toByteArray())
}

@Composable internal fun ChatAvatar(person:JSONObject,size:Int,photo:String=person.optString("avatar")){
    val image=remember(photo){
        runCatching {
            val bytes=Base64.getDecoder().decode(photo.substringAfter(','))
            val opt=BitmapFactory.Options().apply {inSampleSize=1;inJustDecodeBounds=true}
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,opt)
            require(opt.outWidth in 1..128 && opt.outHeight in 1..128)
            BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    Box(Modifier.size(size.dp).border(1.dp,MaterialTheme.colorScheme.onSurface.copy(alpha=.12f),CircleShape).padding(2.dp)
        .clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),contentAlignment=Alignment.Center){
        if(image!=null)Image(image,null,Modifier.fillMaxSize())
        else Text(person.optString("name").take(1).uppercase(),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable internal fun ProfileHeader(person:JSONObject,open:()->Unit){
    Row(Modifier.fillMaxWidth().padding(10.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .clickable(onClick=open).padding(12.dp),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            Text(person.getString("name"),maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
            Text(LocalStrings.current.tr("Edit profile","Edit profil"),style=MaterialTheme.typography.bodySmall)
        }
        ChatAvatar(person,46)
    }
}

@Composable internal fun ProfileEditor(person:JSONObject,client:RoomClient,close:()->Unit){
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    val t=LocalStrings.current
    var name by remember {mutableStateOf(person.getString("name"))}
    val original=remember {person.optString("avatar")}
    var photo by remember {mutableStateOf(original)}
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf(false)}
    fun task(block:suspend ()->Unit){
        busy=true
        error=false
        scope.launch {
            try {block()} catch(e:CancellationException){throw e}
            catch(_:Exception){error=true} finally {busy=false}
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()){uri->
        if(uri!=null)task {photo=withContext(Dispatchers.IO){thumbnail(c,uri)}}
    }
    fun save(dest:Uri?=null)=task {
        withContext(Dispatchers.IO){
            if(photo!=original && photo.isNotEmpty()){
                val file=dest ?: requireNotNull(folderFile(c,"Chat-${client.id}-${System.currentTimeMillis()}.jpg","image/jpeg"))
                requireNotNull(c.contentResolver.openOutputStream(file)).use {it.write(Base64.getDecoder().decode(photo.substringAfter(',')))}
            }
            client.updateProfile(name.trim(),photo)
        }
        close()
    }
    val create=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")){if(it!=null)save(it)}
    AlertDialog(onDismissRequest={if(!busy)close()},title={Text(t.tr("Edit profile","Edit profil"))},text={
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                ChatAvatar(person,68,photo)
                TextButton({picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))},enabled=!busy){Text(t.tr("Choose photo","Pilih foto"))}
                if(photo.isNotEmpty())TextButton({photo=""},enabled=!busy){Text(t.tr("Remove","Hapus"))}
            }
            OutlinedTextField(name,{name=it.take(32)},singleLine=true,enabled=!busy,label={Text(t.tr("Display name","Nama tampilan"))})
            if(error)Text(t.tr("Check the photo, download folder and unique name.","Periksa foto, folder unduhan, dan nama unik."),color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={Button({
        if(photo!=original && photo.isNotEmpty() && tree(c)==null)create.launch("Chat-profile.jpg") else save()
    },enabled=!busy && name.isNotBlank()){Text(t.tr("Save","Simpan"))}},dismissButton={TextButton(close,enabled=!busy){Text(t.cancelColor)}})
}
