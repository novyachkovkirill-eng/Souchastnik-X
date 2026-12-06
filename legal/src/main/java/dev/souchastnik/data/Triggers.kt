package dev.souchastnik.data

import android.content.Context
import org.json.JSONObject

/**
 * Словарь триггеров. Сужает список статей ДО запуска модели (перенесено из
 * оригинального «Соучастника»).
 *
 * Никогда не ставит статью сам при наличии модели: слово лишь поднимает
 * подозрение, а решает модель. Если ни один триггер не сработал — «чисто»
 * без запуска модели вообще (экономия батареи).
 *
 * Отличия Souchastnik X:
 *  - совпадение по НАЧАЛУ слова, а не по подстроке («дура» не ловит «процедура»);
 *  - у группы есть флаг strong: такие совпадения показываются и без модели,
 *    в режиме «только словарь», с явной пометкой «по ключевым словам, без ИИ».
 */
object Triggers {

    private class Group(
        val words: List<String>,
        val codes: List<String>,
        val clean: String?,
        val strong: Boolean,
    )

    /** Что сказал словарь: кандидаты, контрпримеры и «сильные» кандидаты. */
    class Match(val codes: List<String>, val clean: List<String>, val strongCodes: List<String>)

    private var groups: List<Group> = emptyList()

    @Synchronized
    fun load(ctx: Context) {
        if (groups.isNotEmpty()) return
        val json = ctx.assets.open("triggers.json").bufferedReader().use { it.readText() }
        parse(json)
    }

    fun parse(json: String) {
        val arr = JSONObject(json).getJSONArray("groups")
        val out = ArrayList<Group>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val words = o.getJSONArray("words").let { w ->
                (0 until w.length()).map {
                    val raw = w.getString(it)
                    // "=слово" — только целое слово (для коротких основ вроде «бог», «вор»).
                    if (raw.startsWith("=")) "=" + normalize(raw.substring(1)) else normalize(raw)
                }
            }
            val codes = o.getJSONArray("codes").let { c ->
                (0 until c.length()).map { c.getString(it) }
            }
            out += Group(words, codes, o.optString("clean").ifEmpty { null }, o.optBoolean("strong", false))
        }
        groups = out
    }

    fun size(): Int = groups.size

    /** Регистр, «ё» и пунктуация не должны решать, сработал триггер или нет. */
    fun normalize(s: String): String =
        s.lowercase().replace('ё', 'е')
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    private fun hit(word: String, tokens: List<String>, padded: String): Boolean = when {
        word.startsWith("=") -> word.substring(1).let { w -> if (w.contains(' ')) padded.contains(" $w ") else tokens.any { it == w } }
        word.contains(' ') -> padded.contains(" $word")
        else -> tokens.any { it.startsWith(word) }
    }

    /**
     * Кандидаты словаря: пустой список кодов означает «ни один триггер не
     * сработал», и модель запускать не надо. "none" сюда не входит.
     */
    fun match(text: String): Match {
        val t = normalize(text)
        if (t.isEmpty()) return Match(emptyList(), emptyList(), emptyList())
        val tokens = t.split(' ')
        val padded = " $t "
        val codes = LinkedHashSet<String>()
        val strong = LinkedHashSet<String>()
        val clean = ArrayList<String>()
        for (g in groups) {
            if (g.words.none { hit(it, tokens, padded) }) continue
            g.clean?.let { clean += it }
            codes += g.codes
            if (g.strong) strong += g.codes
        }
        return Match(codes.toList(), clean, strong.toList())
    }
}
