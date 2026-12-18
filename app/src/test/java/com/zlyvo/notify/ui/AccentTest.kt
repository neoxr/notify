package com.zlyvo.notify.ui

import androidx.compose.ui.graphics.Color
import com.zlyvo.notify.data.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class AccentTest {
    @Test fun eightVisibleAccentsPreserveLegacyChoices() {
        assertEquals(8, accentOptions.map { it.color }.distinct().size)
        assertEquals(8, accentOptions.size)
        assertEquals(Color(0xFF3B82F6), resolveAccent("blue"))
    }

    @Test fun customAccentSurvivesSettingsReload() {
        val original = AppSettings(accent = "#00aB07")
        val restored = AppSettings.fromJson(original.toJson())
        assertEquals(original.accent, restored.accent)
        assertEquals(Color(0xFF00AB07), resolveAccent(restored.accent))
        assertEquals(original.ledColor, restored.ledColor)
    }

    @Test fun presetsStillWorkAndInvalidValuesFallBackToLime() {
        for (option in accentOptions) assertEquals(option.color, resolveAccent(option.id))
        for (bad in listOf("#ABC", "#zzzzzz", "#11223344", "unknown", "")) {
            assertEquals(resolveAccent("lime"), resolveAccent(bad))
        }
    }

    @Test fun contrastFollowsTheSelectedColor() {
        assertEquals(Color.Black, resolveAccent("#FFFFFF").foreground())
        assertEquals(Color.White, resolveAccent("#000000").foreground())
    }
}
