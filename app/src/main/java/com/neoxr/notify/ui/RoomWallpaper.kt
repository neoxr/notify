package com.neoxr.notify.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal val LocalGlass=staticCompositionLocalOf {false}
internal fun glassEdge()=BorderStroke(1.dp,Brush.linearGradient(listOf(Color.White.copy(.48f),Color.Gray.copy(.12f),Color.White.copy(.24f))))

@Composable internal fun GlassBackground(){
    val ink=MaterialTheme.colorScheme.onBackground
    Canvas(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).blur(36.dp)){
        val r=size.minDimension
        drawCircle(Brush.radialGradient(listOf(ink.copy(.23f),Color.Transparent),
            Offset(size.width*.18f,size.height*.16f),r*.84f),r*.84f,Offset(size.width*.18f,size.height*.16f))
        drawCircle(Brush.radialGradient(listOf(ink.copy(.18f),Color.Transparent),
            Offset(size.width*.95f,size.height*.73f),r*.8f),r*.8f,Offset(size.width*.95f,size.height*.73f))
    }
}

private fun prefs(c:Context)=c.getSharedPreferences("chat-wallpaper",Context.MODE_PRIVATE)
private fun current(c:Context)=prefs(c).getString("uri",null)?.let(Uri::parse)
private suspend fun decode(c:Context,uri:Uri):Bitmap?=withContext(Dispatchers.IO){
    runCatching {
        if(Build.VERSION.SDK_INT>=28){
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver,uri)){decoder,info,_->
                decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                val scale=1600f/maxOf(info.size.width,info.size.height)
                if(scale<1)decoder.setTargetSize((info.size.width*scale).toInt().coerceAtLeast(1),(info.size.height*scale).toInt().coerceAtLeast(1))
            }
        }else{
            val options=BitmapFactory.Options().apply {inJustDecodeBounds=true}
            c.contentResolver.openInputStream(uri)?.use {BitmapFactory.decodeStream(it,null,options)}
            while(maxOf(options.outWidth,options.outHeight)/options.inSampleSize.coerceAtLeast(1)>1600)
                options.inSampleSize=options.inSampleSize.coerceAtLeast(1)*2
            options.inJustDecodeBounds=false
            c.contentResolver.openInputStream(uri)?.use {BitmapFactory.decodeStream(it,null,options)}
        }
    }.getOrNull()
}

private fun saveWallpaper(c:Context,bitmap:Bitmap,target:Uri?):Uri{
    val resolver=c.contentResolver
    val uri=if(Build.VERSION.SDK_INT>=29){
        requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME,"Notify-Wallpaper-"+System.currentTimeMillis()+".jpg")
            put(MediaStore.MediaColumns.MIME_TYPE,"image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/Notify")
            put(MediaStore.MediaColumns.IS_PENDING,1)
        }))
    }else requireNotNull(target)
    try{
        requireNotNull(resolver.openOutputStream(uri,"wt")).use {check(bitmap.compress(Bitmap.CompressFormat.JPEG,92,it))}
        if(Build.VERSION.SDK_INT>=29){
            check(resolver.update(uri,ContentValues().apply {put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)>0)
        }else resolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        prefs(c).edit().putString("uri",uri.toString()).apply()
        return uri
    }catch(e:Exception){
        if(Build.VERSION.SDK_INT>=29)runCatching {resolver.delete(uri,null,null)}
        throw e
    }
}

@Composable internal fun RoomWallpaper(modifier:Modifier,default:@Composable ()->Unit){
    val c=LocalContext.current
    val uri=remember {current(c)}
    var bitmap by remember {mutableStateOf<Bitmap?>(null)}
    LaunchedEffect(uri){if(uri!=null)bitmap=decode(c,uri)}
    val image=bitmap
    if(image==null)default()
    else Box(modifier){
        Image(image.asImageBitmap(),null,Modifier.fillMaxSize().then(if(LocalGlass.current)Modifier.blur(10.dp) else Modifier),contentScale=ContentScale.Crop)
        Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.background.copy(.57f)))
    }
}

@Composable internal fun WallpaperSetting(){
    val t=LocalStrings.current
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    var saved by remember {mutableStateOf(current(c))}
    var preview by remember {mutableStateOf<Bitmap?>(null)}
    var choosing by remember {mutableStateOf(false)}
    var busy by remember {mutableStateOf(false)}
    var failed by remember {mutableStateOf(false)}
    fun show(uri:Uri,new:Boolean){
        busy=true
        scope.launch {
            choosing=new
            preview=decode(c,uri)
            failed=preview==null
            busy=false
        }
    }
    fun save(uri:Uri?){
        val image=preview ?: return
        busy=true
        scope.launch {
            try{
                saved=withContext(Dispatchers.IO){saveWallpaper(c,image,uri)}
                preview=null
                failed=false
            }catch(_:Exception){failed=true;preview=null}
            finally{busy=false}
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()){if(it!=null)show(it,true)}
    val destination=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")){if(it!=null)save(it)}
    Text(t.tr("Chat wallpaper","Wallpaper chat"),style=MaterialTheme.typography.titleSmall)
    Text(if(Build.VERSION.SDK_INT>=29)"Download / Notify" else t.tr("Choose Downloads when saving","Pilih Download saat menyimpan"),
        style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
        FilledTonalButton({picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))},enabled=!busy){
            Text(t.tr("Choose image","Pilih gambar"))
        }
        saved?.let {uri->
            TextButton({show(uri,false)},enabled=!busy){Text(t.tr("Preview","Pratinjau"))}
            TextButton({prefs(c).edit().remove("uri").apply();saved=null;failed=false},enabled=!busy){Text(t.tr("Reset","Reset"))}
        }
    }
    if(failed)Text(t.tr("Wallpaper unavailable","Wallpaper tidak tersedia"),color=MaterialTheme.colorScheme.error)
    preview?.let {image->
        AlertDialog(onDismissRequest={if(!busy)preview=null},title={Text(t.tr("Preview","Pratinjau"))},text={
            Box(Modifier.fillMaxWidth().heightIn(max=350.dp).aspectRatio(.8f).clip(MaterialTheme.shapes.medium)){
                Image(image.asImageBitmap(),null,Modifier.matchParentSize().then(if(LocalGlass.current)Modifier.blur(10.dp) else Modifier),contentScale=ContentScale.Crop)
                Column(Modifier.matchParentSize().background(MaterialTheme.colorScheme.background.copy(.57f)).padding(12.dp),verticalArrangement=Arrangement.Center){
                    Surface(shape=RoundedCornerShape(10.dp)){Text("LAN Chat",Modifier.padding(12.dp))}
                    Spacer(Modifier.height(8.dp))
                    Surface(Modifier.align(Alignment.End),shape=RoundedCornerShape(10.dp),color=MaterialTheme.colorScheme.tertiary){
                        Text("Notify",Modifier.padding(12.dp))
                    }
                }
            }
        },confirmButton={
            Button({
                if(!choosing)preview=null
                else if(Build.VERSION.SDK_INT>=29)save(null)
                else destination.launch("Notify-Wallpaper.jpg")
            },enabled=!busy){Text(if(choosing)t.tr("Save","Simpan") else t.tr("Done","Selesai"))}
        },dismissButton={if(choosing)TextButton({preview=null},enabled=!busy){Text(t.cancelColor)}})
    }
}
