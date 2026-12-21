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

    private fun str(context: Context, key: String, default: String): String =
        runCatching { prefs(context).getString(key, default) ?: default }.getOrDefault(default)
    private fun int(context: Context, key: String, default: Int): Int =
        runCatching { prefs(context).getInt(key, default) }.getOrDefault(default)
    private fun bool(context: Context, key: String, default: Boolean): Boolean =
        runCatching { prefs(context).getBoolean(key, default) }.getOrDefault(default)

    fun delayMs(context: Context): Long =
        int(context, KEY_DELAY, 3000).coerceIn(500, 5000).toLong()
    fun correctionMode(context: Context): String =
        str(context, KEY_MODE, "auto").takeIf { it in listOf("auto", "suggest", "off") } ?: "auto"
    fun privateMode(context: Context): Boolean = bool(context, KEY_PRIVATE, false)
    fun theme(context: Context): String = str(context, KEY_THEME, "system")
    fun keyHeight(context: Context): Int = int(context, KEY_HEIGHT, 52).coerceIn(38, 68)
    fun keyGap(context: Context): Int = int(context, KEY_GAP, 2).coerceIn(1, 5)
    fun radius(context: Context): Int = int(context, KEY_RADIUS, 8).coerceIn(3, 18)
    fun haptics(context: Context): Boolean = bool(context, KEY_HAPTICS, true)
    fun languageLongPress(context: Context): Boolean = bool(context, KEY_LANG_HOLD, true)
    fun language(context: Context): String =
        str(context, KEY_LANGUAGE, "ru").takeIf { it in listOf("ru", "en", "pl") } ?: "ru"
}
