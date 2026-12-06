package dev.souchastnik.x

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.souchastnik.data.Article
import dev.souchastnik.data.Articles
import dev.souchastnik.engine.EngineClient

/**
 * Строка юридического анализа над подсказками клавиатуры.
 *
 * Слева — статья и наказание, справа — тумблер. Тап по строке раскрывает
 * карточку: название статьи, краткое объяснение, наказание, источник и дата
 * актуальности справочника. Каждая карточка явно помечена как ОЦЕНКА ИИ или
 * совпадение по ключевым словам — это не установленный юридический факт.
 *
 * Строка ничего не блокирует: отправка сообщений никак не зависит от анализа.
 */
class VerdictStripView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    var onToggle: (() -> Unit)? = null

    private val row = LinearLayout(context)
    private val icon = TextView(context)
    private val label = TextView(context)
    private val toggle = TextView(context)
    private val details = TextView(context)

    private val colorMuted = Color.parseColor("#8A8A99")
    private val colorAdmin = Color.parseColor("#FFC531")
    private val colorCrime = Color.parseColor("#FF7A45")
    private val colorHeavy = Color.parseColor("#FF3B5C")
    private val colorOn = Color.parseColor("#00F0FF")

    private var current: EngineClient.State? = null
    private var expanded = false

    init {
        orientation = VERTICAL
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#0A0A12"))
            setStroke(dp(1), Color.parseColor("#3300F0FF"))
        }

        row.orientation = HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(10), dp(5), dp(6), dp(5))

        icon.text = "⚖"
        icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        icon.setTextColor(colorOn)
        icon.setPadding(0, 0, dp(8), 0)
        row.addView(icon, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        label.setSingleLine(true)
        label.ellipsize = TextUtils.TruncateAt.END
        label.typeface = Typeface.DEFAULT_BOLD
        label.setTextColor(colorMuted)
        row.addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        toggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        toggle.setPadding(dp(12), dp(2), dp(6), dp(2))
        toggle.contentDescription = "Юридический анализ: вкл/выкл"
        toggle.setOnClickListener { onToggle?.invoke() }
        row.addView(toggle, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        row.setOnClickListener { setExpanded(!expanded) }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        details.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        details.setTextColor(Color.parseColor("#D8D8E8"))
        details.setPadding(dp(12), 0, dp(12), dp(8))
        details.visibility = View.GONE
        details.setOnClickListener { setExpanded(false) }
        addView(details, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun setExpanded(v: Boolean) {
        expanded = v && detailsText() != null
        details.text = if (expanded) detailsText() else ""
        details.visibility = if (expanded) View.VISIBLE else View.GONE
    }

    fun renderOff() {
        current = null
        setExpanded(false)
        label.setTextColor(colorMuted)
        label.text = "Юр. анализ выключен"
        toggle.text = "○"
        toggle.setTextColor(colorMuted)
    }

    fun renderSensitive() {
        current = null
        setExpanded(false)
        label.setTextColor(colorMuted)
        label.text = "🔒 Защищённое поле — анализ не выполняется"
        toggle.text = "◉"
        toggle.setTextColor(colorMuted)
    }

    fun render(state: EngineClient.State) {
        current = state
        toggle.text = "◉"
        toggle.setTextColor(colorOn)
        when (state) {
            EngineClient.State.NoModel -> muted("Нет модели ИИ · импортируйте GGUF в настройках")
            EngineClient.State.LowMemory -> muted("Мало памяти · модель ИИ выгружена")
            EngineClient.State.EngineFailed -> muted("Движок ИИ не запустился на этом устройстве")
            EngineClient.State.Loading -> muted("Загрузка модели…")
            EngineClient.State.Clean -> muted("Применимых статей не найдено")
            EngineClient.State.Thinking -> muted("Анализ…")
            is EngineClient.State.Verdict -> {
                label.setTextColor(colorFor(state.article))
                label.text = "ИИ: возможно " + state.article.strip()
            }
            is EngineClient.State.DictionaryHint -> {
                val a = state.articles.first()
                label.setTextColor(colorFor(a))
                val more = if (state.articles.size > 1) " (+${state.articles.size - 1})" else ""
                label.text = "Слова-маркеры: ст. ${a.label} ${a.act} · ${a.title}$more"
            }
        }
        if (expanded) setExpanded(true)
    }

    private fun muted(text: String) {
        label.setTextColor(colorMuted)
        label.text = text
    }

    private fun colorFor(a: Article) = when (a.severity) {
        1 -> colorAdmin
        2 -> colorCrime
        else -> colorHeavy
    }

    private fun card(a: Article): String = buildString {
        append("ст. ").append(a.label).append(' ').append(a.act).append(" — ").append(a.title).append('\n')
        if (a.summary.isNotEmpty()) append(a.summary).append('\n')
        append("Наказание: ").append(a.penalty).append('\n')
        append("Источник: ").append(a.source)
        if (a.url.isNotEmpty()) append(" (").append(a.url).append(')')
        append('\n')
    }

    private fun detailsText(): String? {
        val footer = buildString {
            if (Articles.actualAsOf.isNotEmpty()) append("Справочник актуален на ").append(Articles.actualAsOf).append(". ")
            append(Articles.disclaimer.ifEmpty { "Это не юридическая консультация." })
        }
        return when (val s = current) {
            is EngineClient.State.Verdict ->
                "⚠ Оценка локальной модели ИИ (может ошибаться), а не юридический факт.\n" +
                    card(s.article) + "Время анализа: ${s.latencyMs} мс\n" + footer
            is EngineClient.State.DictionaryHint ->
                "⚠ Найдены слова-маркеры. Без модели ИИ контекст не оценивается — это лишь возможные статьи.\n" +
                    s.articles.joinToString("") { card(it) } + footer
            else -> null
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
