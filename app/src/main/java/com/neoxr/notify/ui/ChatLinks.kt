package com.neoxr.notify.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import java.net.URI

private val chatUrl=Regex("""(?i)(?<![\w@])(?:https?://|www\.)[^\s<>"']+""")

internal fun chatLinks(text:String)=chatUrl.findAll(text).mapNotNull {match->
    val label=match.value.trimEnd('.',',','!', '?',':',';',']','}', '。','、','！','？').let {
        if(it.endsWith(')') && it.count {c->c==')'}>it.count {c->c=='('})it.dropLast(1) else it
    }
    val url=if(label.startsWith("www.",true))"https://$label" else label
    val uri=runCatching {URI(url)}.getOrNull() ?: return@mapNotNull null
    if(uri.host.isNullOrBlank() || uri.userInfo!=null)return@mapNotNull null
    Triple(match.range.first,match.range.first+label.length,url)
}

@Composable internal fun ChatText(text:String,modifier:Modifier=Modifier){
    val expanded=remember(text){androidx.compose.runtime.mutableStateOf(false)}
    if(text.length>350 && !expanded.value){
        androidx.compose.foundation.layout.Column(modifier){
            Text(text.take(350).dropLastWhile {it.isHighSurrogate()}+"…")
            val ink=androidx.compose.material3.LocalContentColor.current
            androidx.compose.material3.Surface(onClick={expanded.value=true},shape=androidx.compose.foundation.shape.CircleShape,
                color=ink.copy(alpha=.13f),contentColor=ink){
                Text(LocalStrings.current.tr("Read more","Baca selengkapnya"),Modifier.padding(horizontal=11.dp,vertical=5.dp),
                    style=androidx.compose.material3.MaterialTheme.typography.labelSmall)
            }
        }
        return
    }
    val handler=LocalUriHandler.current
    val annotated=remember(text,handler){
        buildAnnotatedString {
            append(text)
            chatLinks(text).forEach {(start,end,url)->
                val style=TextLinkStyles(style=SpanStyle(textDecoration=TextDecoration.Underline))
                addLink(LinkAnnotation.Url(url,style){runCatching {handler.openUri(url)}},start,end)
            }
        }
    }
    Text(annotated,modifier)
}
