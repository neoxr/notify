package com.neoxr.notify.ui

import android.Manifest.permission.*
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.neoxr.notify.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class Recent(val uri:Uri,val video:Boolean,val id:Long)

private fun recentMedia(c:Context):List<Recent> {
    val result=mutableListOf<Recent>()
    val media=MediaStore.Files.FileColumns.MEDIA_TYPE
    val image=MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
    val video=MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
    val order=MediaStore.MediaColumns.DATE_ADDED+" DESC, _id DESC"
    c.contentResolver.query(MediaStore.Files.getContentUri("external"),arrayOf("_id",media),
        "$media IN ($image,$video) AND _size>0",null,order)?.use {cursor->
        while(result.size<36 && cursor.moveToNext()){
            val movie=cursor.getInt(1)==video
            val id=cursor.getLong(0)
            val base=if(movie)MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            result+=Recent(ContentUris.withAppendedId(base,id),movie,id)
        }
    }
    return result
}

@Suppress("DEPRECATION")
private fun thumbnail(c:Context,item:Recent):Bitmap? {
    val resolver=c.contentResolver
    return when {
        Build.VERSION.SDK_INT>=29->resolver.loadThumbnail(item.uri,android.util.Size(240,240),null)
        item.video->MediaStore.Video.Thumbnails.getThumbnail(resolver,item.id,MediaStore.Video.Thumbnails.MICRO_KIND,null)
        else->MediaStore.Images.Thumbnails.getThumbnail(resolver,item.id,MediaStore.Images.Thumbnails.MICRO_KIND,null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun RecentMediaSheet(dismiss:()->Unit,browse:()->Unit,choose:(List<Uri>)->Unit){
    val t=LocalStrings.current
    val context=LocalContext.current
    val permissions=remember {when {
        Build.VERSION.SDK_INT>=34->arrayOf(READ_MEDIA_IMAGES,READ_MEDIA_VIDEO,READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT>=33->arrayOf(READ_MEDIA_IMAGES,READ_MEDIA_VIDEO)
        else->arrayOf(READ_EXTERNAL_STORAGE)
    }}
    fun granted()=permissions.any {context.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED}
    var allowed by remember {mutableStateOf(granted())}
    val access=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){allowed=granted()}
    val selected=remember {mutableStateListOf<Uri>()}
    var recent by remember(allowed){mutableStateOf<List<Recent>?>(null)}
    LaunchedEffect(allowed){
        if(allowed)recent=withContext(Dispatchers.IO){runCatching {recentMedia(context)}.getOrDefault(emptyList())}
    }
    ModalBottomSheet(onDismissRequest=dismiss){
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp).padding(bottom=18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(t.tr("Recent media","Media terbaru"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                TextButton(onClick=browse){Text(t.tr("Gallery","Galeri"))}
            }
            when{
                !allowed->{
                    Text(t.tr("Allow access to show recent photos and videos here, or choose from Gallery.",
                        "Izinkan akses agar foto dan video terbaru tampil di sini, atau pilih dari Galeri."))
                    OutlinedButton({access.launch(permissions)}){Text(t.tr("Allow access","Izinkan akses"))}
                }
                recent==null->CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                recent.isNullOrEmpty()->Text(t.tr("No recent media","Belum ada media terbaru"))
                else->LazyVerticalGrid(GridCells.Fixed(3),Modifier.heightIn(max=350.dp),
                    verticalArrangement=Arrangement.spacedBy(4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    items(recent.orEmpty(),key={it.uri.toString()}){item->
                        var bitmap by remember(item){mutableStateOf<Bitmap?>(null)}
                        LaunchedEffect(item){
                            bitmap=withContext(Dispatchers.IO){runCatching {thumbnail(context,item)}.getOrNull()}
                        }
                        val index=selected.indexOf(item.uri)
                        Box(Modifier.aspectRatio(1f).clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .toggleable(value=index>=0){if(index<0)selected.add(item.uri) else selected.remove(item.uri)}){
                            bitmap?.let {Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}
                            if(item.video || bitmap==null)Icon(painterResource(if(item.video)R.drawable.chat_play else R.drawable.chat_image),
                                if(item.video)"Video" else t.tr("Photo","Foto"),Modifier.align(Alignment.Center).background(Color.Black.copy(.4f),CircleShape).padding(5.dp),tint=Color.White)
                            if(index>=0)Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(26.dp)
                                .background(MaterialTheme.colorScheme.tertiary,CircleShape),contentAlignment=Alignment.Center){
                                Text((index+1).toString(),color=MaterialTheme.colorScheme.onTertiary,style=MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            if(selected.isNotEmpty())Button({choose(selected.toList())},Modifier.fillMaxWidth()){
                Text(t.tr("Continue","Lanjut")+" · "+selected.size)
            }
        }
    }
}
