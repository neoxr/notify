package com.neoxr.notify.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatAudioTest {
    @Test fun elapsedTimeAndLongTracks(){
        assertEquals("0:00",audioTime(0))
        assertEquals("0:09",audioTime(9999))
        assertEquals("12:34",audioTime(754000))
        assertEquals("1:01:02",audioTime(3662000))
    }
}
