package com.neoxr.notify.ui

import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.assertEquals

class QuoteTest {
    @Test fun attachmentWithBlankText(){
        val row=JSONObject().put("text","").put("caption","").put("file","song.opus").put("type","audio/opus")
        assertEquals("song.opus",quotePreview(row))
        assertEquals("report.pdf",quotePreview(row.put("type","application/pdf").put("file","report.pdf")))
        assertEquals("Photo",quotePreview(row.put("type","image/jpeg").put("caption","Photo")))
    }
}
