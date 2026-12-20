package com.neoxr.notify.ui

// Android's JSONObject accepts nonstandard input. Check the wire format before preview or send.
internal fun invalidLine(json:String):Int? {
    var at=0
    fun space() { while(at<json.length && json[at] in " \r\n\t") at++ }
    fun take(c:Char):Boolean {
        if(json.getOrNull(at)!=c) return false
        at++
        return true
    }
    fun string() {
        require(take('"'))
        while(!take('"')) {
            require(at<json.length && json[at]>=' ')
            if(take('\\')) {
                if(take('u')) repeat(4) { require(at<json.length && json[at] in "0123456789abcdefABCDEF"); at++ }
                else { require(at<json.length && json[at] in "\"\\/bfnrt"); at++ }
            } else at++
        }
    }
    fun digits() {
        val start=at
        while(at<json.length && json[at] in '0'..'9') at++
        require(at>start)
    }
    fun value(depth:Int) {
        require(depth<=64)
        space()
        when(json.getOrNull(at)) {
            '{','[' -> {
                val obj=json[at++]=='{'
                val end=if(obj) '}' else ']'
                space()
                if(take(end)) return
                do {
                    space()
                    if(obj) { string(); space(); require(take(':')) }
                    value(depth+1)
                    space()
                } while(take(','))
                require(take(end))
            }
            '"' -> string()
            't','f','n' -> {
                val word=when(json[at]) { 't' -> "true"; 'f' -> "false"; else -> "null" }
                require(json.startsWith(word,at))
                at+=word.length
            }
            else -> {
                take('-')
                if(!take('0')) digits()
                if(take('.')) digits()
                if(take('e') || take('E')) { if(!take('-')) take('+'); digits() }
            }
        }
    }
    return try {
        space()
        require(json.getOrNull(at)=='{')
        value(0)
        space()
        require(at==json.length)
        null
    } catch(_:IllegalArgumentException) { json.take(at).count {it=='\n'}+1 }
}
