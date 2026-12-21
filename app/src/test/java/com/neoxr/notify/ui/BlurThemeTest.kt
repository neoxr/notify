package com.neoxr.notify.ui

import com.neoxr.notify.data.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class BlurThemeTest {
    @Test fun manualChoicesIgnoreThePhoneTheme(){
        for(systemDark in listOf(false,true)){
            for(mode in listOf("dark","light","amoled","dark_blur","light_blur")){
                val saved=AppSettings(themeMode=mode)
                val restored=AppSettings.fromJson(saved.toJson())
                val theme=resolveTheme(restored.themeMode,systemDark)
                assertEquals(mode,theme.id)
                assertEquals(mode in setOf("dark","amoled","dark_blur"),theme.dark)
                assertEquals(mode.endsWith("_blur"),theme.blur)
            }
            assertEquals(ResolvedTheme("system",systemDark,false),resolveTheme("system",systemDark))
        }
    }
    @Test fun oldGlassBackupsKeepSystemAppearance(){
        assertEquals(resolveTheme("dark_blur",false),resolveTheme("glass",true))
        assertEquals(resolveTheme("light_blur",true),resolveTheme("glass",false))
        assertEquals(resolveTheme("system",true),resolveTheme("unknown",true))
    }
}
