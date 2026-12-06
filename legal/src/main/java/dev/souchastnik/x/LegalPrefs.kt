package dev.souchastnik.x

import android.content.Context
import android.content.SharedPreferences

/**
 * Настройки юридического анализатора. Читаются в процессе клавиатуры и в
 * настройках (один и тот же основной процесс). Процесс :engine о них не знает:
 * клавиатура сама говорит движку load()/unload().
 */
object LegalPrefs {

    const val FILE = "souchastnik_legal"

    const val KEY_ENABLED = "legal_enabled"
    const val KEY_SHOW_STRIP = "legal_show_strip"
    const val KEY_DICTIONARY_FALLBACK = "legal_dictionary_fallback"
    const val KEY_MAX_THREADS = "legal_max_threads"
    const val KEY_IDLE_SECONDS = "legal_idle_seconds"
    const val KEY_DEBOUNCE_MS = "legal_debounce_ms"

    const val DEFAULT_IDLE_SECONDS = 90
    const val DEFAULT_DEBOUNCE_MS = 700
    /** Infinix Hot 50 Pro (Helio G100: 2×A76 + 6×A55) — два больших ядра. */
    const val DEFAULT_MAX_THREADS = 2

    fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context) = prefs(ctx).getBoolean(KEY_ENABLED, true)
    fun setEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_ENABLED, v).apply()

    fun showStrip(ctx: Context) = prefs(ctx).getBoolean(KEY_SHOW_STRIP, true)
    fun setShowStrip(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_SHOW_STRIP, v).apply()

    fun dictionaryFallback(ctx: Context) = prefs(ctx).getBoolean(KEY_DICTIONARY_FALLBACK, true)
    fun setDictionaryFallback(ctx: Context, v: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_DICTIONARY_FALLBACK, v).apply()

    fun maxThreads(ctx: Context) = prefs(ctx).getInt(KEY_MAX_THREADS, DEFAULT_MAX_THREADS).coerceIn(1, 4)
    fun setMaxThreads(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_MAX_THREADS, v.coerceIn(1, 4)).apply()

    fun idleMillis(ctx: Context) =
        prefs(ctx).getInt(KEY_IDLE_SECONDS, DEFAULT_IDLE_SECONDS).coerceIn(15, 900) * 1000L
    fun setIdleSeconds(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_IDLE_SECONDS, v.coerceIn(15, 900)).apply()

    fun debounceMs(ctx: Context) =
        prefs(ctx).getInt(KEY_DEBOUNCE_MS, DEFAULT_DEBOUNCE_MS).coerceIn(300, 3000).toLong()
    fun setDebounceMs(ctx: Context, v: Int) = prefs(ctx).edit().putInt(KEY_DEBOUNCE_MS, v.coerceIn(300, 3000)).apply()
}
