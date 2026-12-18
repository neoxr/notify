package com.neoxr.notify.ui

import com.neoxr.notify.data.AppSettings
import com.neoxr.notify.notify.NotificationHelper
import org.junit.Assert.*
import org.junit.Test

class NotificationSettingsTest {
    @Test fun appFontIsDefaultAndSystemFontPersists() {
        assertFalse(AppSettings.fromJson("""{"language":"id"}""").systemFont)
        assertTrue(AppSettings.fromJson(AppSettings(systemFont = true).toJson()).systemFont)
    }

    @Test fun notificationPaletteIsSeparateFromAccents() {
        assertEquals(4, ledOptions.size)
        assertEquals(4, ledOptions.map { it.hex }.distinct().size)
        assertEquals(8, accentOptions.size)
        val settings = AppSettings(ledColor = "#A7325C")
        assertEquals(settings, AppSettings.fromJson(settings.toJson()))
    }

    @Test fun audioSurvivesReloadAndCreatesDistinctAndroidChannels() {
        val original = AppSettings()
        val custom = original.copy(soundUri = "content://media/audio/1", soundName = "Alert.mp3")
        assertEquals(custom, AppSettings.fromJson(custom.toJson()))
        assertNotEquals(NotificationHelper.channelId(original), NotificationHelper.channelId(custom))
        assertNotEquals(NotificationHelper.channelId(custom),
            NotificationHelper.channelId(custom.copy(soundUri = "content://media/audio/2")))
        assertEquals(NotificationHelper.channelId(original.copy(sound = false)),
            NotificationHelper.channelId(custom.copy(sound = false)))
    }

    @Test fun upgradeRemovesInboxAndPreventsUnwantedServerRestart() {
        val legacy = """{"inboxEnabled":true,"inboxToken":"removed","serverEnabled":true,"port":9876}"""
        val upgraded = AppSettings.fromJson(legacy)
        assertFalse(upgraded.serverEnabled)
        assertFalse(upgraded.toJson().contains("inbox"))
        assertEquals(9876, upgraded.port)
        assertTrue(AppSettings.fromJson("""{"serverEnabled":true}""").serverEnabled)
    }
}
