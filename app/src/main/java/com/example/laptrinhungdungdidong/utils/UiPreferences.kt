package com.example.laptrinhungdungdidong.utils

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatActivity
import com.example.laptrinhungdungdidong.R

object UiPreferences {
    private const val PREFS_NAME = "engbetter_ui_prefs"
    private const val KEY_FONT_FAMILY = "font_family"
    private const val KEY_FONT_SIZE = "font_size"
    private const val KEY_STUDY_DIRECTION = "study_direction"
    private const val KEY_ROAMING_CAT_ENABLED = "roaming_cat_enabled"
    private const val KEY_OFFLINE_CACHE_ENABLED = "offline_cache_enabled"

    const val FONT_INTER = "INTER"
    const val FONT_MANROPE = "MANROPE"
    const val FONT_SYSTEM = "SYSTEM"

    const val SIZE_SMALL = "S"
    const val SIZE_MEDIUM = "M"
    const val SIZE_LARGE = "L"

    const val DIRECTION_EN_VI = "EN_VI"
    const val DIRECTION_VI_EN = "VI_EN"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun normalizeFontFamily(raw: String?): String {
        return when (raw?.trim()?.uppercase()) {
            FONT_MANROPE -> FONT_MANROPE
            FONT_SYSTEM -> FONT_SYSTEM
            else -> FONT_INTER
        }
    }

    fun normalizeFontSize(raw: String?): String {
        return when (raw?.trim()?.uppercase()) {
            SIZE_SMALL -> SIZE_SMALL
            SIZE_LARGE -> SIZE_LARGE
            else -> SIZE_MEDIUM
        }
    }

    fun fontScaleForSize(sizeKey: String): Float {
        return when (normalizeFontSize(sizeKey)) {
            SIZE_SMALL -> 0.90f
            SIZE_LARGE -> 1.12f
            else -> 1.00f
        }
    }

    fun themeOverlayForFont(familyKey: String): Int {
        return when (normalizeFontFamily(familyKey)) {
            FONT_MANROPE -> R.style.ThemeOverlay_EngBetter_Font_Manrope
            FONT_SYSTEM -> R.style.ThemeOverlay_EngBetter_Font_System
            else -> R.style.ThemeOverlay_EngBetter_Font_Inter
        }
    }

    fun getFontFamily(context: Context): String =
        normalizeFontFamily(prefs(context).getString(KEY_FONT_FAMILY, FONT_INTER))

    fun setFontFamily(context: Context, familyKey: String) {
        prefs(context).edit().putString(KEY_FONT_FAMILY, normalizeFontFamily(familyKey)).apply()
    }

    fun getFontSize(context: Context): String =
        normalizeFontSize(prefs(context).getString(KEY_FONT_SIZE, SIZE_MEDIUM))

    fun setFontSize(context: Context, sizeKey: String) {
        prefs(context).edit().putString(KEY_FONT_SIZE, normalizeFontSize(sizeKey)).apply()
    }

    fun getFontScale(context: Context): Float = fontScaleForSize(getFontSize(context))

    fun getStudyDirection(context: Context): String {
        val raw = prefs(context).getString(KEY_STUDY_DIRECTION, DIRECTION_EN_VI)
        return if (raw == DIRECTION_VI_EN) DIRECTION_VI_EN else DIRECTION_EN_VI
    }

    fun setStudyDirection(context: Context, direction: String) {
        val value = if (direction == DIRECTION_VI_EN) DIRECTION_VI_EN else DIRECTION_EN_VI
        prefs(context).edit().putString(KEY_STUDY_DIRECTION, value).apply()
    }

    fun isCatEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ROAMING_CAT_ENABLED, true)

    fun setCatEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ROAMING_CAT_ENABLED, enabled).apply()
    }

    fun isOfflineCacheEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_OFFLINE_CACHE_ENABLED, true)

    fun setOfflineCacheEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_OFFLINE_CACHE_ENABLED, enabled).apply()
    }

    fun wrapContext(base: Context): Context {
        val config = Configuration(base.resources.configuration)
        config.fontScale = getFontScale(base)
        return base.createConfigurationContext(config)
    }

    fun applyFontOverlay(activity: AppCompatActivity) {
        activity.theme.applyStyle(themeOverlayForFont(getFontFamily(activity)), true)
    }
}
