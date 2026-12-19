package com.neoxr.notify.data

private val email = Regex("""[\w.%+\-]{1,100}@[\w.\-]{1,200}\.[a-zA-Z]{2,63}""")
private val number = Regex("""(?<!\w)\+?\d(?:[ .()\-]*\d){3,18}(?!\d)""")
private val secrets = Regex("""(?i)\b(otp|pin|password|passcode|token|bearer|sandi|kode)\b["'\s:=]+[^\s,"'}]+""")

internal fun conceal(text:String,enabled:Boolean):String {
    if (!enabled) return text
    val safe = secrets.replace(text) { it.groupValues[1]+" ••••" }
    return number.replace(email.replace(safe,"•••@•••"),"••••")
}
