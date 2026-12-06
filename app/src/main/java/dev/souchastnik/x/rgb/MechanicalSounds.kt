package dev.souchastnik.x.rgb

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.common.Constants
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Звуки механической клавиатуры. Готовых аудиофайлов в APK нет: каждый набор
 * синтезируется при первом включении (затухающий шум + тон корпуса), сохраняется
 * как WAV в cacheDir и играет через SoundPool — это короткие (≈60–110 мс) сэмплы
 * с минимальной задержкой. Всё локально, без сети.
 */
object MechanicalSounds {

    private const val RATE = 22050

    private enum class Kind { NORMAL, SPACE, ENTER, DELETE }

    private var ctx: Context? = null
    private var pool: SoundPool? = null
    private var loadedPack: RgbEffects.SoundPack? = null
    private val ids = HashMap<Kind, Int>()
    private val ready = HashSet<Int>()

    fun init(c: Context) {
        ctx = c
    }

    private fun ensurePool(): SoundPool {
        pool?.let { return it }
        val p = SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
        p.setOnLoadCompleteListener { _, id, status -> if (status == 0) synchronized(ready) { ready.add(id) } }
        pool = p
        return p
    }

    private fun loadPack(pack: RgbEffects.SoundPack) {
        val c = ctx ?: return
        if (pack == RgbEffects.SoundPack.SYSTEM) return
        if (loadedPack == pack && ids.isNotEmpty()) return
        val p = ensurePool()
        for (id in ids.values) p.unload(id)
        ids.clear()
        synchronized(ready) { ready.clear() }
        val dir = File(c.cacheDir, "mech-sounds").apply { mkdirs() }
        for (k in Kind.entries) {
            val f = File(dir, "${pack.name.lowercase()}_${k.name.lowercase()}_v1.wav")
            if (!f.exists() || f.length() < 100) f.writeBytes(wav(synth(pack, k)))
            ids[k] = p.load(f.absolutePath, 1)
        }
        loadedPack = pack
    }

    /** @return true, если звук проиграл набор; false — играть системный. */
    fun play(code: Int, volume: Float): Boolean {
        val pack = RgbEffects.soundPack
        if (pack == RgbEffects.SoundPack.SYSTEM) return false
        loadPack(pack)
        val kind = when (code) {
            Constants.CODE_SPACE -> Kind.SPACE
            Constants.CODE_ENTER -> Kind.ENTER
            KeyCode.DELETE -> Kind.DELETE
            else -> Kind.NORMAL
        }
        val id = ids[kind] ?: return false
        val ok = synchronized(ready) { id in ready }
        if (!ok) return true // сэмпл ещё грузится — пропускаем звук, но не дублируем системным
        val v = (RgbEffects.soundVolume * (if (volume in 0f..1f) 0.5f + volume * 0.5f else 1f)).coerceIn(0f, 1f)
        pool?.play(id, v, v, 1, 0, 1f)
        return true
    }

    /** Проиграть пример при выборе набора в настройках. */
    fun preview(pack: RgbEffects.SoundPack) {
        if (pack == RgbEffects.SoundPack.SYSTEM) return
        Thread({
            loadPack(pack)
            Thread.sleep(250)
            play('a'.code, 1f)
        }, "mech-preview").start()
    }

    // ---- синтез ----

    private class Params(
        val clickMs: Float, val clickHz: Float, val noise: Float, val noiseDecay: Float,
        val thunkHz: Float, val thunk: Float, val thunkDecay: Float, val lengthMs: Int,
        val double: Boolean = false,
    )

    private fun params(pack: RgbEffects.SoundPack, k: Kind): Params {
        val base = when (pack) {
            // Blue: резкий высокий клик + щелчок возврата
            RgbEffects.SoundPack.BLUE -> Params(6f, 3600f, 0.9f, 90f, 190f, 0.35f, 55f, 95, double = true)
            // Red: линейный, глухой «тук» без клика
            RgbEffects.SoundPack.RED -> Params(3f, 1400f, 0.25f, 140f, 150f, 0.9f, 38f, 85)
            // Brown: тактильный — мягкий клик + тук
            RgbEffects.SoundPack.BROWN -> Params(4.5f, 2400f, 0.55f, 110f, 170f, 0.65f, 44f, 90)
            // Печатная машинка: звонкий удар + металлический призвук
            else -> Params(8f, 2100f, 0.8f, 70f, 120f, 0.7f, 30f, 110, double = true)
        }
        return when (k) {
            Kind.SPACE -> Params(base.clickMs * 1.3f, base.clickHz * 0.55f, base.noise * 0.8f, base.noiseDecay * 0.8f,
                base.thunkHz * 0.65f, base.thunk * 1.2f, base.thunkDecay * 1.3f, base.lengthMs + 25, base.double)
            Kind.ENTER -> Params(base.clickMs * 1.2f, base.clickHz * 0.75f, base.noise, base.noiseDecay * 0.85f,
                base.thunkHz * 0.8f, base.thunk * 1.15f, base.thunkDecay * 1.2f, base.lengthMs + 20, base.double)
            Kind.DELETE -> Params(base.clickMs, base.clickHz * 0.85f, base.noise * 0.9f, base.noiseDecay,
                base.thunkHz * 0.9f, base.thunk, base.thunkDecay, base.lengthMs, base.double)
            Kind.NORMAL -> base
        }
    }

    private fun synth(pack: RgbEffects.SoundPack, kind: Kind): ShortArray {
        val p = params(pack, kind)
        val n = RATE * p.lengthMs / 1000
        val out = FloatArray(n)
        val rnd = Random(pack.ordinal * 31 + kind.ordinal)
        var lp = 0f // простой ФНЧ для «глухости»
        for (i in 0 until n) {
            val t = i / RATE.toFloat()
            val ms = t * 1000f
            // 1) щелчок: шум + звонкий тон, быстро затухает
            val clickEnv = if (ms < p.clickMs * 6) exp(-t * 1000f / p.clickMs * 1.4f) else 0f
            val white = rnd.nextFloat() * 2f - 1f
            val noise = white * exp(-t * p.noiseDecay) * p.noise * 0.7f
            val tone = sin(2 * PI.toFloat() * p.clickHz * t) * clickEnv * 0.6f
            // 2) корпус: низкий тон с быстрым затуханием («тук»)
            val thunk = sin(2 * PI.toFloat() * p.thunkHz * t) * exp(-t * p.thunkDecay * 6f) * p.thunk
            var s = noise + tone + thunk
            // 3) возврат переключателя: второй мини-щелчок
            if (p.double && ms in 38f..46f) s += white * 0.35f * exp(-(ms - 38f) * 0.5f)
            lp += 0.55f * (s - lp)
            out[i] = if (pack == RgbEffects.SoundPack.RED || pack == RgbEffects.SoundPack.BROWN) lp * 0.9f + s * 0.1f else s
        }
        // нормализация и плавный выход, чтобы не щёлкало на границе
        var peak = 0.0001f
        for (v in out) if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v)
        val fade = RATE / 200
        return ShortArray(n) { i ->
            val g = if (i > n - fade) (n - i) / fade.toFloat() else 1f
            (out[i] / peak * 0.85f * g * 32767f).toInt().toShort()
        }
    }

    private fun wav(pcm: ShortArray): ByteArray {
        val data = pcm.size * 2
        val b = ByteArrayOutputStream(44 + data)
        fun le32(v: Int) { b.write(v and 255); b.write((v shr 8) and 255); b.write((v shr 16) and 255); b.write((v shr 24) and 255) }
        fun le16(v: Int) { b.write(v and 255); b.write((v shr 8) and 255) }
        b.write("RIFF".toByteArray()); le32(36 + data); b.write("WAVE".toByteArray())
        b.write("fmt ".toByteArray()); le32(16); le16(1); le16(1); le32(RATE); le32(RATE * 2); le16(2); le16(16)
        b.write("data".toByteArray()); le32(data)
        for (s in pcm) le16(s.toInt())
        return b.toByteArray()
    }
}
