package com.neoxr.notify.ui

import com.neoxr.notify.data.AppSettings
import com.neoxr.notify.push.Emoji
import com.neoxr.notify.notify.resetSpeech
import org.junit.Test
import org.junit.Assert.*

class PolishTest {
    @Test fun oneEmojiOnly() {
        listOf("☁","🇮🇩","💻","👨‍👩‍👧‍👦","👩🏽‍💻","👍🏾","1️⃣","❤️").forEach { assertTrue(it,Emoji.valid(it)) }
        listOf("","x","1","abc","🍎🍏","👋 text"," 👍","🚀🚀","\u200d","🏿").forEach { assertFalse(it,Emoji.valid(it)) }
    }

    @Test fun pinAndDefaults() {
        assertTrue(validPin("012345"))
        listOf("12345","1234567","１２３４５６","123ab6","").forEach { assertFalse(validPin(it)) }
        assertEquals(300, DEFAULT_LOCK_SECONDS)
        assertEquals("soft",AppSettings().shape)
        assertEquals("round",AppSettings.fromJson("""{"shape":"round","dynamic":true}""").shape)
    }

    @Test fun submitOnlyCompleteUnlockGestures() {
        assertTrue(autoSubmit("pin","012345",false,true))
        assertTrue(autoSubmit("pattern","123654",false,true))
        assertFalse(autoSubmit("pin","12345",false,true))
        assertFalse(autoSubmit("pin","123456",false,false))
        assertFalse(autoSubmit("pin","123456",true,true))
        assertFalse(autoSubmit("pattern","123",false,true))
        assertFalse(autoSubmit("pattern","1234",true,true))
        assertFalse(autoSubmit("password","password",false,true))
    }

    @Test fun lanAwakeIsOptIn() {
        assertFalse(AppSettings.fromJson("{}").keepLanAwake)
        assertTrue(AppSettings.fromJson(AppSettings(keepLanAwake=true).toJson()).keepLanAwake)
    }

    @Test fun resetSpeechLeavesOtherOptionsIntact() {
        val initial = AppSettings(systemFont=true, language="id", retention=3, token="example")
        val edited = initial.copy(tts=true,voice="Voice",pitch=130,volume=12,headset=true,speechLang="id",
            speed=80,speakTitle=false,speakBody=false)
        assertEquals(initial, edited.resetSpeech())
    }

    @Test fun syntaxPreservesCopyAndPaste() {
        for (language in listOf("cURL","JavaScript","Python","PHP","Go")) {
            val sample = sampleRequest(language,"https://example.org","""{"title":"let's test 🚀","number":42}""")
            val result = highlight(sample)
            assertEquals(sample,result.text)
            assertTrue(result.spanStyles.map { it.item.color }.distinct().size >= 2)
        }
        assertEquals(16000,highlight("\"".repeat(16000)).length)
    }
}
