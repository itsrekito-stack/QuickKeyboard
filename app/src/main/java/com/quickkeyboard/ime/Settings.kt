package com.quickkeyboard.ime

import android.content.Context
import android.content.SharedPreferences

/** Deliberately stores settings only; no text input or credentials. */
object Settings {
    const val PREFS = "quickkeyboard_settings"
    const val KEY_DELAY = "correction_delay_ms"
    const val KEY_MODE = "correction_mode"
    const val KEY_PRIVATE = "private_mode"
    const val KEY_THEME = "theme"
    const val KEY_HEIGHT = "key_height_dp"
    const val KEY_GAP = "key_gap_dp"
    const val KEY_RADIUS = "key_corner_dp"
    const val KEY_HAPTICS = "haptics"
    const val KEY_LANG_HOLD = "language_long_press"
    const val KEY_LANGUAGE = "language"

    fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun delayMs(context: Context): Long =
        prefs(context).getInt(KEY_DELAY, 3000).coerceIn(500, 5000).toLong()
    fun correctionMode(context: Context): String =
        prefs(context).getString(KEY_MODE, "auto").takeIf { it in listOf("auto", "suggest", "off") } ?: "auto"
    fun privateMode(context: Context): Boolean = prefs(context).getBoolean(KEY_PRIVATE, false)
    fun theme(context: Context): String = prefs(context).getString(KEY_THEME, "system") ?: "system"
    fun keyHeight(context: Context): Int = prefs(context).getInt(KEY_HEIGHT, 52).coerceIn(38, 68)
    fun keyGap(context: Context): Int = prefs(context).getInt(KEY_GAP, 2).coerceIn(1, 5)
    fun radius(context: Context): Int = prefs(context).getInt(KEY_RADIUS, 8).coerceIn(3, 18)
    fun haptics(context: Context): Boolean = prefs(context).getBoolean(KEY_HAPTICS, true)
    fun languageLongPress(context: Context): Boolean = prefs(context).getBoolean(KEY_LANG_HOLD, true)
    fun language(context: Context): String =
        prefs(context).getString(KEY_LANGUAGE, "ru").takeIf { it in listOf("ru", "en", "pl") } ?: "ru"
}
