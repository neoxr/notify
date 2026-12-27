package com.neoxr.notify.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.net.URI

private val chatUrl=Regex("""(?i)(?<![\w@])(?:https?://|www\.)[^\s<>"']+""")
// Keep inline bubbles safely below Android 8 (API 26) OpenGL HWUI texture/path height limits.
private const val PREVIEW_CHARS=350
private const val MAX_INLINE_CHARS=1800
private const val MAX_INLINE_LINES=40
private const val CHUNK_CHARS=800
private const val CHUNK_LINES=18

internal fun chatLinks(text:String)=chatUrl.findAll(text).mapNotNull {match->
    val label=match.value.trimEnd('.',',','!', '?',':',';',']','}', '。','、','！','？').let {
        if(it.endsWith(')') && it.count {c->c==')'}>it.count {c->c=='('})it.dropLast(1) else it
    }
    val url=if(label.startsWith("www.",true))"https://$label" else label
    val uri=runCatching {URI(url)}.getOrNull() ?: return@mapNotNull null
    if(uri.host.isNullOrBlank() || uri.userInfo!=null)return@mapNotNull null
    Triple(match.range.first,match.range.first+label.length,url)
}

internal fun shouldOpenFullText(text:String,maxChars:Int=MAX_INLINE_CHARS,maxLines:Int=MAX_INLINE_LINES):Boolean{
    if(text.length>maxChars)return true
    var lines=0
    for(ch in text){
        if(ch=='\n'){
            lines++
            if(lines>maxLines)return true
        }
    }
    return false
}

internal fun splitChatChunks(text:String,maxChars:Int=CHUNK_CHARS,maxLines:Int=CHUNK_LINES):List<String>{
    if(text.length<=maxChars && text.count {it=='\n'}<=maxLines)return listOf(text)
    val chunks=ArrayList<String>()
    var start=0
    var lineCount=0
    var lastNewline=-1
    var lastSpace=-1
    var i=0
    while(i<text.length){
        val ch=text[i]
        if(ch=='\n'){
            lineCount++
            lastNewline=i
        }else if(ch.isWhitespace()){
            lastSpace=i
        }
        val length=i-start+1
        if(length>=maxChars || lineCount>=maxLines){
            var end=when{
                lastNewline>start -> lastNewline+1
                lastSpace>start -> lastSpace+1
                else -> i+1
            }
            if(end<text.length && end>start && text[end-1].isHighSurrogate())end--
            chunks.add(text.substring(start,end).let {if(it.endsWith('\n'))it.dropLast(1) else it})
            start=end
            lineCount=0
            lastNewline=-1
            lastSpace=-1
            i=start
            continue
        }
        i++
    }
    if(start<text.length){
        chunks.add(text.substring(start))
    }
    return chunks.filter {it.isNotEmpty()}.ifEmpty {listOf(text)}
}

private fun buildLinkedText(text:String,handler:UriHandler)=buildAnnotatedString {
    append(text)
    chatLinks(text).forEach {(start,end,url)->
        val style=TextLinkStyles(style=SpanStyle(textDecoration=TextDecoration.Underline))
        addLink(LinkAnnotation.Url(url,style){runCatching {handler.openUri(url)}},start,end)
    }
}

@Composable internal fun ChatText(text:String,modifier:Modifier=Modifier){
    var expanded by remember(text){mutableStateOf(false)}
    var showFull by remember(text){mutableStateOf(false)}
    val useModal=remember(text){shouldOpenFullText(text)}
    val needsPreview=remember(text,useModal){text.length>PREVIEW_CHARS || useModal}
    val t=LocalStrings.current
    if(needsPreview && !expanded){
        Column(modifier){
            val preview=if(text.length>PREVIEW_CHARS)text.take(PREVIEW_CHARS).dropLastWhile {it.isHighSurrogate()}+"…"
            else text.lineSequence().take(12).joinToString("\n")+"…"
            Text(preview)
            val ink=LocalContentColor.current
            Surface(onClick={if(useModal)showFull=true else expanded=true},shape=CircleShape,
                color=ink.copy(alpha=.13f),contentColor=ink){
                Text(t.tr("Read more","Baca selengkapnya"),Modifier.padding(horizontal=11.dp,vertical=5.dp),
                    style=MaterialTheme.typography.labelSmall)
            }
        }
        if(showFull){
            FullChatTextDialog(text){showFull=false}
        }
        return
    }
    val handler=LocalUriHandler.current
    val chunks=remember(text){splitChatChunks(text)}
    if(chunks.size==1){
        val annotated=remember(text,handler){buildLinkedText(text,handler)}
        Text(annotated,modifier)
    }else{
        Column(modifier){
            chunks.forEach {chunk->
                val annotated=remember(chunk,handler){buildLinkedText(chunk,handler)}
                Text(annotated)
            }
        }
    }
}

@Composable private fun FullChatTextDialog(text:String,onDismiss:()->Unit){
    val t=LocalStrings.current
    val handler=LocalUriHandler.current
    val clipboard=LocalClipboardManager.current
    val chunks=remember(text){splitChatChunks(text)}
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(
            modifier=Modifier.fillMaxWidth().fillMaxHeight(0.82f).padding(horizontal=16.dp),
            shape=RoundedCornerShape(18.dp),
            color=MaterialTheme.colorScheme.surface,
            contentColor=MaterialTheme.colorScheme.onSurface,
            tonalElevation=6.dp
        ){
            Column(Modifier.fillMaxWidth()){
                Row(
                    Modifier.fillMaxWidth().padding(start=18.dp,end=8.dp,top=10.dp,bottom=6.dp),
                    verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.SpaceBetween
                ){
                    Text(t.tr("Full message","Pesan lengkap"),style=MaterialTheme.typography.titleMedium)
                    Row{
                        TextButton({clipboard.setText(AnnotatedString(text))}){
                            Text(t.tr("Copy","Salin"))
                        }
                        TextButton(onClick=onDismiss){
                            Text(t.tr("Close","Tutup"))
                        }
                    }
                }
                HorizontalDivider()
                val listState=rememberLazyListState()
                val topFade by animateFloatAsState(if(listState.canScrollBackward)1f else 0f,tween(200),label="top_fade")
                val bottomFade by animateFloatAsState(if(listState.canScrollForward)1f else 0f,tween(200),label="bottom_fade")
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .graphicsLayer(compositingStrategy=CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            val fadePx=44.dp.toPx().coerceAtMost(size.height*0.28f)
                            if(fadePx>0f && topFade>0.01f){
                                drawRect(
                                    brush=Brush.verticalGradient(
                                        0.0f to Color.Black.copy(alpha=1f-topFade),
                                        0.35f to Color.Black.copy(alpha=1f-topFade*0.76f),
                                        0.72f to Color.Black.copy(alpha=1f-topFade*0.28f),
                                        1.0f to Color.Black,
                                        startY=0f,
                                        endY=fadePx
                                    ),
                                    topLeft=Offset.Zero,
                                    size=Size(size.width,fadePx),
                                    blendMode=BlendMode.DstIn
                                )
                            }
                            if(fadePx>0f && bottomFade>0.01f){
                                val startY=size.height-fadePx
                                drawRect(
                                    brush=Brush.verticalGradient(
                                        0.0f to Color.Black,
                                        0.28f to Color.Black.copy(alpha=1f-bottomFade*0.28f),
                                        0.65f to Color.Black.copy(alpha=1f-bottomFade*0.76f),
                                        1.0f to Color.Black.copy(alpha=1f-bottomFade),
                                        startY=startY,
                                        endY=size.height
                                    ),
                                    topLeft=Offset(0f,startY),
                                    size=Size(size.width,fadePx),
                                    blendMode=BlendMode.DstIn
                                )
                            }
                        }
                ){
                    LazyColumn(
                        state=listState,
                        modifier=Modifier.fillMaxSize(),
                        contentPadding=PaddingValues(horizontal=18.dp,vertical=14.dp),
                        verticalArrangement=Arrangement.spacedBy(2.dp)
                    ){
                        items(chunks){chunk->
                            val annotated=remember(chunk,handler){buildLinkedText(chunk,handler)}
                            Text(annotated,style=MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
