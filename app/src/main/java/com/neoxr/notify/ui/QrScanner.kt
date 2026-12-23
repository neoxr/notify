package com.neoxr.notify.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.hardware.camera2.*
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.*

internal fun decodeQr(bitmap:Bitmap):String {
    val pixels=IntArray(bitmap.width*bitmap.height)
    bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
    val source=RGBLuminanceSource(bitmap.width,bitmap.height,pixels)
    return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
}

// Capture only the visible square. No frames are persisted or sent off the phone.
@Composable
internal fun QrScanner(close:()->Unit,found:(String)->Unit) {
    val c=LocalContext.current
    val t=LocalStrings.current
    var permission by remember { mutableStateOf(c.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) }
    var failed by remember { mutableStateOf(false) }
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permission=it }
    LaunchedEffect(Unit) { if(!permission) ask.launch(Manifest.permission.CAMERA) }
    var view by remember { mutableStateOf<TextureView?>(null) }
    val receive by rememberUpdatedState(found)
    FrostedAlertDialog(onDismissRequest=close,title={Text(t.tr("Scan QR","Pindai QR"))},text={
        Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
            if(!permission || failed) {
                Text(t.tr("Allow camera access in Android or choose an image instead.",
                    "Izinkan kamera di Android atau pilih gambar QR dari galeri."))
            } else {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.large)) {
                    AndroidView(factory={ TextureView(it).also { v -> view=v } },modifier=Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().padding(22.dp).border(2.dp,androidx.compose.ui.graphics.Color.White.copy(.82f),MaterialTheme.shapes.medium))
                }
                Text(t.tr("Center the QR code inside the frame.","Posisikan kode QR di tengah bingkai."),style=MaterialTheme.typography.bodyMedium)
            }
        }
    },confirmButton={ TextButton(close) {Text(t.cancelColor)} })
    val preview=view ?: return
    if(!permission || failed) return
    LifecycleResumeEffect(preview) {
        val camera=CameraPreview(preview){failed=true}
        preview.surfaceTextureListener=camera
        preview.surfaceTexture?.let {camera.onSurfaceTextureAvailable(it,preview.width,preview.height)}
        val loop=CoroutineScope(Dispatchers.Main).launch {
            while(isActive) {
                delay(350)
                if(!preview.isAvailable) continue
                val frame=preview.getBitmap(640,640) ?: continue
                val value=withContext(Dispatchers.Default) {
                    try { runCatching {decodeQr(frame)}.getOrNull() } finally { frame.recycle() }
                }
                if(value!=null) { receive(value); break }
            }
        }
        onPauseOrDispose {
            loop.cancel()
            preview.surfaceTextureListener=null
            camera.stop()
        }
    }
}

private class CameraPreview(val view:TextureView,val failed:()->Unit):TextureView.SurfaceTextureListener {
    private val main=Handler(Looper.getMainLooper())
    private var device:CameraDevice?=null
    private var surface:Surface?=null
    private var session:CameraCaptureSession?=null

    fun stop() {
        session?.close()
        device?.close()
        surface?.release()
        session=null
        device=null
        surface=null
    }
    private fun fail(target:Surface) {
        if(target===surface) {stop();failed()}
    }

    @Suppress("DEPRECATION")
    override fun onSurfaceTextureAvailable(texture:SurfaceTexture,w:Int,h:Int) {
        val c=view.context
        if(c.checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) return failed()
        try {
            val manager=c.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id=manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING)==CameraCharacteristics.LENS_FACING_BACK
            } ?: manager.cameraIdList.first()
            val info=manager.getCameraCharacteristics(id)
            val sizes=requireNotNull(info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)).getOutputSizes(SurfaceTexture::class.java)
            val size=sizes.minBy { kotlin.math.abs(it.width-1280)+kotlin.math.abs(it.height-960) }
            texture.setDefaultBufferSize(size.width,size.height)
            val rotation=view.display?.rotation ?: 0
            val angle=((info.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90)-rotation*90+360)%360
            val ratio=size.width.toFloat()/size.height
            view.setTransform(Matrix().apply {
                setScale(if(angle%180==0) ratio else 1f,if(angle%180!=0) ratio else 1f,w/2f,h/2f)
                postRotate(-rotation*90f,w/2f,h/2f)
            })
            val target=Surface(texture)
            surface=target
            manager.openCamera(id,object:CameraDevice.StateCallback() {
                override fun onOpened(camera:CameraDevice) {
                    if(target!==surface) {camera.close();return}
                    device=camera
                    try {
                        val request=camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(target)
                            if(info.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)==true)
                                set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        }.build()
                        camera.createCaptureSession(listOf(target),object:CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s:CameraCaptureSession) {
                                if(target!==surface){s.close();return}
                                session=s
                                try { s.setRepeatingRequest(request,null,main) } catch(_:Exception){fail(target)}
                            }
                            override fun onConfigureFailed(s:CameraCaptureSession) {s.close();fail(target)}
                        },main)
                    } catch(_:Exception){fail(target)}
                }
                override fun onDisconnected(camera:CameraDevice){camera.close();fail(target)}
                override fun onError(camera:CameraDevice,error:Int){camera.close();fail(target)}
            },main)
        } catch(_:Exception){stop();failed()}
    }
    override fun onSurfaceTextureDestroyed(texture:SurfaceTexture):Boolean {stop();return true}
    override fun onSurfaceTextureSizeChanged(texture:SurfaceTexture,w:Int,h:Int) {}
    override fun onSurfaceTextureUpdated(texture:SurfaceTexture) {}
}
