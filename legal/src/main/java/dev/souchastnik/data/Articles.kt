package dev.souchastnik.data

import android.content.Context
import org.json.JSONObject

/**
 * Справочник статей УК РФ и КоАП РФ — единственный источник правды для строки
 * анализа и для таблицы кандидатов в промпте «судьи».
 *
 * Перенесено из оригинального «Соучастника» с расширением: у каждой статьи есть
 * краткое объяснение, источник (кодекс и ссылка на официальный текст) и дата
 * актуальности справочника. Сроки и штрафы берутся ТОЛЬКО отсюда, а не из
 * генерации: модель 0.8B не должна сочинять наказания.
 *
 * Оригинальный articles.json автор «Соучастника» в репозиторий не выкладывал
 * (assets/ в .gitignore), поэтому база в Souchastnik X составлена заново
 * по текстам кодексов. См. assets/articles.json, поле actual_as_of.
 */
data class Article(
    val code: String,
    val act: String,
    val title: String,
    val summary: String,
    val penalty: String,
    val severity: Int,
    val source: String,
    val url: String,
) {
    /** "ст. 5.61 КоАП РФ · Оскорбление · штраф 3–5 тыс. ₽" */
    /** Код → вид для человека: "20.1-3" → "20.1 ч. 3". */
    val label: String get() = code.replace("-", " ч. ")

    fun strip(): String = "ст. $label $act · $title · $penalty"
}

object Articles {

    const val NONE = "none"

    private var list: List<Article> = emptyList()
    private var byCode: Map<String, Article> = emptyMap()

    /** Дата, по состоянию на которую сверена база (из articles.json). */
    var actualAsOf: String = ""
        private set

    /** Общее предупреждение (из articles.json). */
    var disclaimer: String = ""
        private set

    /** Куда в judge.txt подставляется таблица статей-кандидатов. */
    private const val TABLE_MARK = "@@TABLE@@"

    private var judgeTemplate: String = ""

    @Synchronized
    fun load(ctx: Context) {
        if (list.isNotEmpty()) return
        val json = ctx.assets.open("articles.json").bufferedReader().use { it.readText() }
        parse(json)
        Examples.load(ctx)
        judgeTemplate = ctx.assets.open("judge.txt").bufferedReader().use { it.readText() }
    }

    /** Разбор JSON вынесен отдельно — его гоняют юнит-тесты. */
    fun parse(json: String) {
        val root = JSONObject(json)
        actualAsOf = root.optString("actual_as_of")
        disclaimer = root.optString("disclaimer")
        val acts = root.optJSONObject("acts")
        val arr = root.getJSONArray("articles")
        val items = ArrayList<Article>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val act = o.getString("act")
            val actInfo = acts?.optJSONObject(act)
            items += Article(
                code = o.getString("code"),
                act = act,
                title = o.getString("title"),
                summary = o.optString("summary"),
                penalty = o.getString("penalty"),
                severity = o.getInt("severity"),
                source = o.optString("source").ifEmpty {
                    (actInfo?.optString("name") ?: act) + ", ст. " + o.getString("code").replace("-", " ч. ")
                },
                url = o.optString("url").ifEmpty { actInfo?.optString("url") ?: "" },
            )
        }
        list = items
        byCode = items.associateBy { it.code }
    }

    operator fun get(code: String): Article? = byCode[code]

    fun all(): List<Article> = list

    fun size(): Int = list.size

    /**
     * Системное сообщение судьи: инструкции плюс таблица ТОЛЬКО тех статей,
     * которые подняли триггеры (при выборе из нескольких кандидатов модель
     * почти не путает близкие составы), плюс примеры, если они есть.
     */
    fun judgeSystem(codes: List<String>, groupClean: List<String>): String {
        val table = codes.asSequence()
            .mapNotNull { byCode[it] }
            .joinToString(separator = "\n") { "${it.code} ${it.act} — ${it.title}" }
        return judgeTemplate.replace(TABLE_MARK, table) +
            Examples.judgeBlock(codes, groupClean)
    }
}
