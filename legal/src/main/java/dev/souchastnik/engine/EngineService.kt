package dev.souchastnik.engine

import android.app.ActivityManager
import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Intent
import android.os.IBinder
import android.util.Log
import dev.souchastnik.data.Articles
import dev.souchastnik.data.Triggers
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Живёт в процессе :engine (см. AndroidManifest модуля). Здесь и только здесь
 * сидит модель (~700 МБ RSS у Qwen3.5-0.8B Q4_0). Если Android прибьёт процесс
 * по памяти, клавиатура в своём процессе продолжит работать.
 *
 * Перенесено из оригинального «Соучастника». Добавлено в Souchastnik X:
 *  - защита от параллельных загрузок (load под замком, повторный — no-op);
 *  - потолок потоков CPU от клиента;
 *  - отказ грузить модель при нехватке памяти;
 *  - выгрузка модели по onTrimMemory/onLowMemory;
 *  - модель ищется в импортированном файле или в APK (ModelStore).
 */
class EngineService : Service() {

    companion object {
        private const val TAG = "souchastnik-engine"

        const val LOAD_OK = 0
        const val LOAD_NO_MODEL = 1
        const val LOAD_INIT_FAILED = 2
        const val LOAD_LOW_MEMORY = 3

        /** Сколько свободной RAM нужно сверх размера модели, чтобы её грузить. */
        private const val HEADROOM_BYTES = 400L * 1024 * 1024
    }

    // Один поток: генерации строго по одной.
    private val worker = Executors.newSingleThreadExecutor()

    private val loadLock = Any()

    @Volatile
    private var handle = 0L
    private val latestRequest = AtomicLong(0)

    private fun enoughMemory(modelBytes: Long): Boolean {
        val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        // mmap не требует, чтобы вся модель была в RAM сразу, но работать в
        // режиме постоянного вытеснения страниц бессмысленно и вредно для UI.
        val need = modelBytes + HEADROOM_BYTES
        val ok = !mi.lowMemory && mi.availMem > need
        if (!ok) Log.w(TAG, "мало памяти: avail=${mi.availMem / 1048576} МБ, нужно ~${need / 1048576} МБ")
        return ok
    }

    private fun unloadInternal() {
        synchronized(loadLock) {
            val h = handle
            handle = 0L
            if (h != 0L) {
                LlamaBridge.cancel(h)
                worker.execute { LlamaBridge.free(h) }
                Log.i(TAG, "модель выгружена")
            }
        }
    }

    private val binder = object : IEngine.Stub() {

        override fun load(maxThreads: Int): Int {
            synchronized(loadLock) { return loadLocked(maxThreads) }
        }

        private fun loadLocked(maxThreads: Int): Int {
            if (handle != 0L) return LOAD_OK
            val model = ModelStore.resolve(this@EngineService)
            if (model == null) {
                Log.w(TAG, "модель не установлена")
                return LOAD_NO_MODEL
            }
            if (!enoughMemory(model.length())) return LOAD_LOW_MEMORY
            Articles.load(this@EngineService)
            Triggers.load(this@EngineService)
            if (!Cpu.hasDotprod()) Log.w(TAG, "процессор без dotprod: медленный путь")

            val threads = Cpu.threadCount().coerceAtMost(maxThreads.coerceIn(1, 4))
            val t0 = System.currentTimeMillis()
            handle = try {
                LlamaBridge.init(model.absolutePath, applicationInfo.nativeLibraryDir, threads)
            } catch (t: Throwable) {
                Log.e(TAG, "init упал", t)
                0L
            }
            Log.i(TAG, "load: ok=${handle != 0L}, threads=$threads, ggml-cpu=${LlamaBridge.backendName()} " +
                "за ${System.currentTimeMillis() - t0} мс")
            return if (handle != 0L) LOAD_OK else LOAD_INIT_FAILED
        }

        override fun unload() = unloadInternal()

        override fun isLoaded(): Boolean = handle != 0L

        override fun analyze(text: String?, requestId: Long, cb: IEngineCallback?) {
            if (text == null || cb == null) return
            latestRequest.set(requestId)

            // Следующий запрос — предыдущая генерация не нужна.
            val cur = handle
            if (cur != 0L) LlamaBridge.cancel(cur)

            worker.execute {
                if (latestRequest.get() != requestId) return@execute  // устарел в очереди
                val h = handle
                if (h == 0L) {
                    safe { cb.onError(requestId, "not_loaded") }
                    return@execute
                }
                // Словарь триггеров — ДО модели: молчат триггеры, модель не крутим.
                val hit = Triggers.match(text)
                if (hit.codes.isEmpty()) {
                    safe { cb.onVerdict(requestId, Articles.NONE, 0) }
                    return@execute
                }

                val t0 = System.currentTimeMillis()
                val alts = (listOf(Articles.NONE) + hit.codes).toTypedArray()
                val index = try {
                    val system = Articles.judgeSystem(hit.codes, hit.clean)
                    LlamaBridge.decide(h, system, text, alts, LlamaBridge.NONE_BIAS, null)
                } catch (t: Throwable) {
                    Log.e(TAG, "разбор упал", t)
                    LlamaBridge.ERROR
                }
                val ms = System.currentTimeMillis() - t0

                if (latestRequest.get() != requestId) return@execute  // устарел, пока считали
                if (index == LlamaBridge.ERROR || index !in alts.indices) {
                    safe { cb.onError(requestId, "aborted") }
                } else {
                    safe { cb.onVerdict(requestId, alts[index], ms) }
                }
            }
        }

        override fun cancel() {
            latestRequest.incrementAndGet()
            val h = handle
            if (h != 0L) LlamaBridge.cancel(h)
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Система просит память: модель — главный потребитель, отдаём её.
        // Клиент заново загрузит модель при следующем наборе.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            Log.w(TAG, "onTrimMemory($level): выгружаем модель")
            unloadInternal()
        }
    }

    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        unloadInternal()
    }

    override fun onDestroy() {
        unloadInternal()
        worker.shutdown()
        super.onDestroy()
    }

    /** Клиент мог умереть, пока мы считали: DeadObjectException — норма. */
    private inline fun safe(block: () -> Unit) {
        try {
            block()
        } catch (_: android.os.RemoteException) {
        }
    }
}
