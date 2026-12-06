package dev.souchastnik.engine

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import dev.souchastnik.data.Article
import dev.souchastnik.data.Articles
import dev.souchastnik.data.Triggers
import dev.souchastnik.x.LegalPrefs

/**
 * Клиент движка внутри процесса клавиатуры (на основе EngineClient оригинального
 * «Соучастника»). Отвечает за:
 *  - ленивый бинд к :engine и загрузку модели в фоне (никогда на UI-потоке);
 *  - защиту от параллельных загрузок (флаг [loading] + замок в сервисе);
 *  - отмену устаревших запросов (requestId + cancel());
 *  - выгрузку модели и отвязку от :engine после [LegalPrefs.idleMillis]
 *    простоя (по умолчанию 90 с) — процесс :engine после этого может умереть;
 *  - режим «только словарь», когда модели нет.
 *
 * Текст НИГДЕ не логируется и не сохраняется.
 */
class EngineClient(private val ctx: Context) {

    companion object {
        private const val TAG = "souchastnik-client"

        /** Короче — не бывает состава. */
        const val MIN_CHARS = 8

        /** Сколько последних символов текста отдаём модели (окно контекста 1024 токена). */
        const val MAX_CHARS = 600
    }

    sealed interface State {
        object NoModel : State
        object LowMemory : State
        object EngineFailed : State
        object Loading : State
        object Clean : State
        object Thinking : State
        /** Вердикт модели (byModel = true) — это ОЦЕНКА ИИ, не юридический факт. */
        data class Verdict(val article: Article, val latencyMs: Long) : State
        /** Совпадение по словарю без модели: только «сильные» триггеры. */
        data class DictionaryHint(val articles: List<Article>) : State
    }

    var onState: ((State) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var engine: IEngine? = null
    private var bound = false
    private var nextId = 1L
    private var lastSent: String? = null

    @Volatile
    private var loading = false

    /** Текст, пришедший до окончания загрузки модели. */
    private var pending: String? = null

    /** Последний известный результат загрузки (кэш, чтобы не биндиться впустую). */
    private var lastLoadCode = -1

    private val idleUnload = Runnable {
        Log.i(TAG, "простой — выгружаем модель и отвязываемся от :engine")
        release()
    }

    private val callback = object : IEngineCallback.Stub() {
        override fun onVerdict(requestId: Long, code: String?, latencyMs: Long) {
            if (requestId != nextId - 1) return // пока считали, человек напечатал ещё
            main.post {
                val state = when {
                    code == null || code == Articles.NONE -> State.Clean
                    else -> Articles[code]?.let { State.Verdict(it, latencyMs) } ?: State.Clean
                }
                emit(state)
            }
        }

        override fun onError(requestId: Long, message: String?) {
            if (message == "not_loaded") main.post {
                if (loading) {
                    pending = lastSent
                    lastSent = null
                    emit(State.Loading)
                } else {
                    // Модель выгрузили (onTrimMemory) — перезагрузим при следующем тексте.
                    lastSent = null
                    reload()
                }
            }
            // "aborted" — норма: человек продолжил печатать.
        }
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val e = IEngine.Stub.asInterface(binder)
            engine = e
            startLoad(e)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            // :engine убили по памяти. Клавиатура жива.
            engine = null
            loading = false
            main.post { emit(State.LowMemory) }
        }
    }

    private fun emit(s: State) {
        onState?.invoke(s)
    }

    private fun startLoad(e: IEngine) {
        if (loading) return // защита от параллельных загрузок
        loading = true
        emit(State.Loading)
        val threads = LegalPrefs.maxThreads(ctx)
        Thread({
            val code = try {
                e.load(threads)
            } catch (t: Throwable) {
                Log.e(TAG, "load упал", t)
                EngineService.LOAD_INIT_FAILED
            }
            main.post {
                loading = false
                lastLoadCode = code
                if (code != EngineService.LOAD_OK) {
                    val p = pending
                    pending = null
                    when (code) {
                        EngineService.LOAD_NO_MODEL -> if (p != null) dictionaryOnly(p) else emit(State.NoModel)
                        EngineService.LOAD_LOW_MEMORY -> if (p != null) dictionaryOnly(p, State.LowMemory) else emit(State.LowMemory)
                        else -> emit(State.EngineFailed)
                    }
                    // Без модели держать :engine незачем.
                    unbind()
                    return@post
                }
                val p = pending
                pending = null
                if (p != null && engine === e) send(e, p) else emit(State.Clean)
            }
        }, "souchastnik-load").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    private fun bind() {
        if (bound) return
        Articles.load(ctx)
        bound = ctx.bindService(
            Intent(ctx, EngineService::class.java),
            conn,
            Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT,
        )
        if (!bound) emit(State.EngineFailed)
    }

    private fun unbind() {
        if (!bound) return
        try {
            ctx.unbindService(conn)
        } catch (_: IllegalArgumentException) {
        }
        bound = false
        engine = null
    }

    private fun reload() {
        val e = engine
        if (e != null) startLoad(e) else bind()
    }

    /** Выгрузить модель и отпустить процесс :engine. */
    fun release() {
        main.removeCallbacks(idleUnload)
        try {
            engine?.unload()
        } catch (_: android.os.RemoteException) {
        }
        unbind()
        lastSent = null
        pending = null
        loading = false
        lastLoadCode = -1
    }

    private fun touchIdle() {
        main.removeCallbacks(idleUnload)
        main.postDelayed(idleUnload, LegalPrefs.idleMillis(ctx))
    }

    /** Новое нажатие: текущая генерация устарела. Дёшево (oneway binder). */
    fun cancelRunning() {
        try {
            engine?.cancel()
        } catch (_: android.os.RemoteException) {
        }
    }

    /**
     * Текст после паузы в наборе (дебаунс делает вызывающая сторона).
     * Запускает модель только если текст изменился.
     */
    fun analyze(raw: String) {
        val text = raw.trim().takeLast(MAX_CHARS)
        if (text == lastSent) return
        touchIdle()

        if (text.length < MIN_CHARS) {
            lastSent = null
            emit(State.Clean)
            return
        }

        // Модели нет — не биндимся каждый раз: работаем словарём.
        if (lastLoadCode == EngineService.LOAD_NO_MODEL && ModelStore.resolve(ctx) == null) {
            lastSent = text
            dictionaryOnly(text)
            return
        }

        val e = engine
        if (e == null || loading) {
            pending = text
            if (!bound) bind()
            return
        }
        send(e, text)
    }

    private fun dictionaryOnly(text: String, fallback: State = State.NoModel) {
        if (!LegalPrefs.dictionaryFallback(ctx)) {
            emit(fallback)
            return
        }
        Triggers.load(ctx)
        val hit = Triggers.match(text)
        val arts = hit.strongCodes.mapNotNull { Articles[it] }
        emit(if (arts.isEmpty()) State.Clean else State.DictionaryHint(arts))
    }

    private fun send(e: IEngine, text: String) {
        lastSent = text
        emit(State.Thinking)
        try {
            e.analyze(text, nextId++, callback)
        } catch (t: Throwable) {
            Log.e(TAG, "analyze упал", t)
        }
    }

    /** Сбросить «последний текст», например при смене поля ввода. */
    fun resetText() {
        lastSent = null
        pending = null
        cancelRunning()
    }
}
