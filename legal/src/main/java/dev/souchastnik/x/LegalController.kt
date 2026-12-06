package dev.souchastnik.x

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import dev.souchastnik.data.Articles
import dev.souchastnik.engine.EngineClient

/**
 * Склейка клавиатуры (LatinIME из HeliBoard) и юридического анализатора.
 *
 * Поток данных: каждое изменение текста → [onTextMaybeChanged] (дёшево: только
 * отмена устаревшей генерации и перезапуск таймера) → после паузы в наборе
 * (дебаунс, 700 мс по умолчанию) читаем текст до курсора и отдаём движку.
 * Модель НЕ запускается на каждое нажатие.
 *
 * Никогда не анализируются: поля паролей, PIN/числовые и телефонные поля,
 * поля с флагом IME_FLAG_NO_PERSONALIZED_LEARNING (инкогнито-режимы).
 * Никаких блокировок отправки: анализ только показывает строку.
 */
class LegalController(private val ctx: Context) : SharedPreferences.OnSharedPreferenceChangeListener {

    private val main = Handler(Looper.getMainLooper())
    private var strip: VerdictStripView? = null
    private var client: EngineClient? = null
    private var inputProvider: (() -> InputConnection?)? = null
    private var sensitive = false
    private var visible = false

    private val readAndAnalyze = Runnable {
        if (!active()) return@Runnable
        val ic = inputProvider?.invoke() ?: return@Runnable
        val before = try {
            ic.getTextBeforeCursor(EngineClient.MAX_CHARS, 0)
        } catch (_: Exception) {
            null
        } ?: return@Runnable
        ensureClient().analyze(before.toString())
    }

    init {
        LegalPrefs.prefs(ctx).registerOnSharedPreferenceChangeListener(this)
        try {
            Articles.load(ctx)
        } catch (_: Exception) {
        }
    }

    private fun active() = visible && !sensitive && LegalPrefs.isEnabled(ctx)

    private fun ensureClient(): EngineClient =
        client ?: EngineClient(ctx).also { c ->
            c.onState = { s -> if (active()) strip?.render(s) }
            client = c
        }

    fun attachStrip(view: VerdictStripView?, input: () -> InputConnection?) {
        strip = view
        inputProvider = input
        view?.onToggle = {
            LegalPrefs.setEnabled(ctx, !LegalPrefs.isEnabled(ctx))
        }
        refreshStrip()
    }

    private fun refreshStrip() {
        val s = strip ?: return
        s.visibility = if (LegalPrefs.showStrip(ctx)) View.VISIBLE else View.GONE
        when {
            !LegalPrefs.isEnabled(ctx) -> s.renderOff()
            sensitive -> s.renderSensitive()
            else -> s.render(EngineClient.State.Clean)
        }
    }

    fun onStartInputView(info: EditorInfo?) {
        visible = true
        sensitive = isSensitive(info)
        client?.resetText()
        main.removeCallbacks(readAndAnalyze)
        refreshStrip()
        if (active()) main.postDelayed(readAndAnalyze, LegalPrefs.debounceMs(ctx))
    }

    fun onFinishInputView() {
        visible = false
        main.removeCallbacks(readAndAnalyze)
        client?.cancelRunning()
        // Модель не выгружаем сразу: EngineClient сделает это после 90 с простоя.
    }

    /** Вызывается из onUpdateSelection: текст или курсор могли измениться. */
    fun onTextMaybeChanged() {
        if (!active()) return
        client?.cancelRunning()
        main.removeCallbacks(readAndAnalyze)
        main.postDelayed(readAndAnalyze, LegalPrefs.debounceMs(ctx))
    }

    @Suppress("DEPRECATION")
    fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) client?.release()
    }

    fun onDestroy() {
        main.removeCallbacks(readAndAnalyze)
        LegalPrefs.prefs(ctx).unregisterOnSharedPreferenceChangeListener(this)
        client?.release()
        client = null
        strip = null
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        if (key == LegalPrefs.KEY_ENABLED && !LegalPrefs.isEnabled(ctx)) {
            main.removeCallbacks(readAndAnalyze)
            client?.release()
        }
        refreshStrip()
        if (active()) {
            client?.resetText()
            main.postDelayed(readAndAnalyze, LegalPrefs.debounceMs(ctx))
        }
    }

    companion object {
        /**
         * Поля с паролями, PIN-кодами, номерами карт и телефонов, а также
         * «инкогнито»-поля не трогаем ни при каких настройках.
         */
        @JvmStatic
        fun isSensitive(info: EditorInfo?): Boolean {
            if (info == null) return false
            val type = info.inputType
            if ((info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return true
            val cls = type and InputType.TYPE_MASK_CLASS
            val variation = type and InputType.TYPE_MASK_VARIATION
            return when (cls) {
                InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> true
                InputType.TYPE_CLASS_TEXT ->
                    variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                        variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                        variation == InputType.TYPE_TEXT_VARIATION_URI
                else -> false
            }
        }
    }
}
