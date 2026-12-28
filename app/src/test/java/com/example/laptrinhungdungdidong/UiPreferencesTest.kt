package com.example.laptrinhungdungdidong

import com.example.laptrinhungdungdidong.utils.UiPreferences
import org.junit.Assert.assertEquals
import org.junit.Test

class UiPreferencesTest {

    @Test
    fun fontScaleForSize_mapsSmallMediumLargeAndDefaults() {
        assertEquals(0.90f, UiPreferences.fontScaleForSize("S"), 0.001f)
        assertEquals(1.00f, UiPreferences.fontScaleForSize("M"), 0.001f)
        assertEquals(1.12f, UiPreferences.fontScaleForSize("L"), 0.001f)
        assertEquals(1.00f, UiPreferences.fontScaleForSize("UNKNOWN"), 0.001f)
        assertEquals(1.12f, UiPreferences.fontScaleForSize("l"), 0.001f)
    }

    @Test
    fun normalizeFontFamily_acceptsKnownValuesAndFallsBackToInter() {
        assertEquals(UiPreferences.FONT_INTER, UiPreferences.normalizeFontFamily(null))
        assertEquals(UiPreferences.FONT_INTER, UiPreferences.normalizeFontFamily("comic"))
        assertEquals(UiPreferences.FONT_MANROPE, UiPreferences.normalizeFontFamily("manrope"))
        assertEquals(UiPreferences.FONT_SYSTEM, UiPreferences.normalizeFontFamily(" SYSTEM "))
    }

    @Test
    fun normalizeFontSize_acceptsKnownValuesAndFallsBackToMedium() {
        assertEquals(UiPreferences.SIZE_SMALL, UiPreferences.normalizeFontSize("s"))
        assertEquals(UiPreferences.SIZE_MEDIUM, UiPreferences.normalizeFontSize(null))
        assertEquals(UiPreferences.SIZE_MEDIUM, UiPreferences.normalizeFontSize("XL"))
        assertEquals(UiPreferences.SIZE_LARGE, UiPreferences.normalizeFontSize(" L "))
    }

    @Test
    fun themeOverlayForFont_returnsMatchingStyleResource() {
        assertEquals(
            R.style.ThemeOverlay_EngBetter_Font_Inter,
            UiPreferences.themeOverlayForFont("INTER")
        )
        assertEquals(
            R.style.ThemeOverlay_EngBetter_Font_Manrope,
            UiPreferences.themeOverlayForFont("MANROPE")
        )
        assertEquals(
            R.style.ThemeOverlay_EngBetter_Font_System,
            UiPreferences.themeOverlayForFont("SYSTEM")
        )
        assertEquals(
            R.style.ThemeOverlay_EngBetter_Font_Inter,
            UiPreferences.themeOverlayForFont("other")
        )
    }
}
