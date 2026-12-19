package com.neoxr.notify.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val editorBackground = Color(0xFF15171D)
private val gutter = Color(0xFF949AAD)
private val literal = Color(0xFFACDE93)
private val keyword = Color(0xFFC7A3FF)
private val property = Color(0xFF89CCFF)
private val numeric = Color(0xFFFFC17D)
private val call = Color(0xFF70DBD2)
internal val codeStyle = TextStyle(fontFamily=FontFamily.Monospace,fontSize=13.sp,lineHeight=21.sp,color=Color(0xFFE4E8F0))

// Work on the original offsets. Highlighting must never alter copied code or cursor placement.
internal fun highlight(code: String): AnnotatedString = buildAnnotatedString {
    append(code)
    var i = 0
    while (i < code.length) {
        val start = i
        val c = code[i++]
        val color = when {
            c == '"' || c == '\'' -> {
                while (i < code.length) {
                    val next = code[i++]
                    if (next == c || next == '\n') break
                    if (next == '\\' && i < code.length) i++
                }
                var suffix = i
                while (suffix < code.length && code[suffix].isWhitespace()) suffix++
                if (code.getOrNull(suffix) == ':') property else literal
            }
            c.isDigit() -> {
                while (i < code.length && (code[i].isDigit() || code[i] == '.')) i++
                numeric
            }
            c.isLetter() || c in "_$-" -> {
                while (i < code.length && (code[i].isLetterOrDigit() || code[i] in "_-")) i++
                when (code.substring(start,i)) {
                    "await","import","func","package","if","else","def","defer","return","true","false","null","nil","php" -> keyword
                    "curl","POST","GET","WEBHOOK_TOKEN" -> numeric
                    else -> when {
                        c == '-' || c == '$' || code.getOrNull(i) == ':' -> property
                        code.getOrNull(i) == '(' -> call
                        else -> null
                    }
                }
            }
            c in "{}[]()" -> property
            else -> null
        }
        if (color != null) addStyle(SpanStyle(color=color),start,i)
    }
}

internal object JsonColors: VisualTransformation {
    override fun filter(text: AnnotatedString) = TransformedText(highlight(text.text),OffsetMapping.Identity)
}

@Composable
internal fun CodeEditor(language: String, sample: String, valid: Boolean) {
    val context = LocalContext.current
    val t = LocalStrings.current
    val ext = when (language) {
        "JavaScript" -> "js"
        "Python" -> "py"
        "PHP" -> "php"
        "Go" -> "go"
        else -> "sh"
    }
    val code = remember(sample) { highlight(sample) }
    val lines = remember(sample) { (1..sample.count { it=='\n' }+1).joinToString("\n") }
    Surface(shape=MaterialTheme.shapes.medium,color=editorBackground,contentColor=codeStyle.color) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().background(Color(0xFF222630)).padding(horizontal=14.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("</>",style=codeStyle,color=call)
                Text("request.$ext",style=codeStyle,modifier=Modifier.weight(1f))
                TextButton({ copyText(context,language,sample) },enabled=valid,
                    colors=ButtonDefaults.textButtonColors(contentColor=property)) { Text(t.copy) }
            }
            Row(Modifier.heightIn(max=340.dp).verticalScroll(rememberScrollState()).padding(vertical=14.dp)) {
                Text(lines,style=codeStyle,color=gutter,softWrap=false,modifier=Modifier.padding(horizontal=12.dp))
                SelectionContainer(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                    Text(code,style=codeStyle,softWrap=false,modifier=Modifier.padding(end=18.dp))
                }
            }
        }
    }
}

@Composable
internal fun EndpointBox(url: String) {
    val context = LocalContext.current
    val t = LocalStrings.current
    Surface(color = editorBackground, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("POST", style = codeStyle, color = call)
            Spacer(Modifier.width(10.dp))
            SelectionContainer(Modifier.weight(1f).padding(vertical = 12.dp)) {
                Text(url, style = codeStyle)
            }
            IconButton(onClick = { copyText(context, "URL", url) }) {
                Icon(androidx.compose.ui.res.painterResource(com.neoxr.notify.R.drawable.line_copy),
                    t.tr("Copy endpoint", "Salin alamat tujuan"), Modifier.size(19.dp), tint = property)
            }
        }
    }
}
