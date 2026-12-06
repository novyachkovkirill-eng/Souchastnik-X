package dev.souchastnik.x.rgb

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Прозрачный слой над клавиатурой. Рисует неоновые рамки вокруг клавиш и эффекты
 * нажатия. Касания не перехватывает (clickable=false, и клавиатура лежит под ним
 * в том же FrameLayout — события всё равно идут в MainKeyboardView, т.к. слой
 * возвращает false из onTouchEvent).
 *
 * Экономия батареи:
 *  - при отключённых анимациях рисуется один статичный кадр на смену раскладки;
 *  - при анимациях кадры ограничены ~30 к/с и идут только пока клавиатура видна.
 */
class RgbOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private class Press(val rect: RectF, val start: Long, val bolts: List<FloatArray>)

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bolt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()
    private val hsv = FloatArray(3)
    private val presses = ArrayList<Press>(4)
    private val rnd = Random(7)
    private val density = resources.displayMetrics.density
    private var frameScheduled = false

    private val tick = Runnable {
        frameScheduled = false
        invalidate()
    }

    init {
        // Касания должны доходить до клавиатуры.
        isClickable = false
        isFocusable = false
        setWillNotDraw(false)
    }

    override fun onTouchEvent(event: android.view.MotionEvent?) = false

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RgbEffects.register(this)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        frameScheduled = false
        RgbEffects.unregister(this)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) {
            removeCallbacks(tick)
            frameScheduled = false
        } else invalidate()
    }

    fun onSettingsChanged() = invalidate()
    fun onKeyboardChanged() {
        presses.clear()
        invalidate()
    }

    fun onKeyPress(code: Int) {
        val kv = KeyboardSwitcher.getInstance().mainKeyboardView ?: return
        val key = kv.keyboard?.getKey(code) ?: return
        val r = keyRect(kv, key, RectF())
        if (presses.size >= 6) presses.removeAt(0)
        val bolts = if (RgbEffects.touch == RgbEffects.Touch.ELECTRIC_TOUCH) makeBolts(r) else emptyList()
        presses += Press(r, SystemClock.uptimeMillis(), bolts)
        invalidate()
    }

    private fun keyRect(kv: View, key: Key, out: RectF): RectF {
        val inset = 1.5f * density
        out.set(
            (key.drawX + kv.paddingLeft) + inset,
            (key.y + kv.paddingTop) + inset,
            (key.drawX + key.drawWidth + kv.paddingLeft) - inset,
            (key.y + key.height + kv.paddingTop) - inset,
        )
        return out
    }

    /** Несколько зигзагов от центра клавиши наружу — заготовка для Electric Touch. */
    private fun makeBolts(r: RectF): List<FloatArray> {
        val cx = r.centerX()
        val cy = r.centerY()
        val reach = max(r.width(), r.height()) * 0.9f
        return List(4) {
            val angle = rnd.nextFloat() * (2 * PI).toFloat()
            val pts = FloatArray(12)
            var x = cx
            var y = cy
            for (i in 0 until 6) {
                val step = reach / 6f
                val jitter = (rnd.nextFloat() - 0.5f) * step * 1.4f
                x += kotlin.math.cos(angle) * step - kotlin.math.sin(angle) * jitter
                y += kotlin.math.sin(angle) * step + kotlin.math.cos(angle) * jitter
                pts[i * 2] = x
                pts[i * 2 + 1] = y
            }
            pts
        }
    }

    private fun themeName(): String? {
        val p = context.prefs()
        return p.getString(Settings.PREF_THEME_COLORS, Defaults.PREF_THEME_COLORS)
    }

    private fun color(h: Float, alpha: Float): Int {
        hsv[0] = ((h % 360f) + 360f) % 360f
        hsv[1] = 1f
        hsv[2] = 1f
        val c = Color.HSVToColor(hsv)
        return Color.argb((alpha.coerceIn(0f, 1f) * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))
    }

    private fun withAlpha(c: Int, alpha: Float) =
        Color.argb((alpha.coerceIn(0f, 1f) * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))

    override fun onDraw(canvas: Canvas) {
        val kv = KeyboardSwitcher.getInstance().mainKeyboardView
        val keyboard = kv?.keyboard
        if (kv == null || keyboard == null || kv.visibility != VISIBLE || !kv.isShown) return

        val base = RgbEffects.base
        val anim = RgbEffects.animationsActive
        val now = SystemClock.uptimeMillis()
        val t = now / 1000f * RgbEffects.speed
        val bright = RgbEffects.brightness
        val intensity = RgbEffects.intensity
        val theme = themeName()
        val neon = RgbEffects.neonColor(theme)
        val rainbowTheme = RgbEffects.isRainbowTheme(theme)
        val w = max(1, kv.width).toFloat()
        val h = max(1, kv.height).toFloat()
        val widthPx = (1.2f + 2.2f * intensity) * density
        val radius = 7f * density
        var needFrames = false

        if (base != RgbEffects.Base.OFF) {
            for (key in keyboard.sortedKeys) {
                if (key.isSpacer || key.width <= 0) continue
                keyRect(kv, key, rect)
                val cx = rect.centerX() - kv.paddingLeft
                val cy = rect.centerY() - kv.paddingTop

                var c = neon
                var a = bright
                val effective = if (rainbowTheme && base == RgbEffects.Base.NEON_BORDERS) RgbEffects.Base.RAINBOW_FLOW else base
                when (effective) {
                    RgbEffects.Base.NEON_BORDERS -> {}
                    RgbEffects.Base.RGB_WAVE -> {
                        c = color(cx / w * 360f - (if (anim) t * 90f else 0f), 1f)
                        needFrames = needFrames || anim
                    }
                    RgbEffects.Base.RAINBOW_FLOW -> {
                        c = color((cx / w + cy / h * 0.6f) * 360f - (if (anim) t * 60f else 0f), 1f)
                        needFrames = needFrames || anim
                    }
                    RgbEffects.Base.NEON_PULSE -> {
                        val phase = if (anim) (sin(t * 2f * PI.toFloat() / 2.4f) + 1f) / 2f else 1f
                        a *= 0.35f + 0.65f * phase
                        needFrames = needFrames || anim
                    }
                    else -> {}
                }

                // Свечение без MaskFilter: две широкие бледные обводки под основной.
                if (intensity > 0.05f) {
                    stroke.strokeWidth = widthPx * 4.2f
                    stroke.color = withAlpha(c, a * 0.10f * (0.5f + intensity))
                    canvas.drawRoundRect(rect, radius, radius, stroke)
                    stroke.strokeWidth = widthPx * 2.4f
                    stroke.color = withAlpha(c, a * 0.18f * (0.5f + intensity))
                    canvas.drawRoundRect(rect, radius, radius, stroke)
                }
                stroke.strokeWidth = widthPx
                stroke.color = withAlpha(c, a)
                canvas.drawRoundRect(rect, radius, radius, stroke)
            }
        }

        // Эффекты нажатия.
        if (presses.isNotEmpty() && anim && RgbEffects.touch != RgbEffects.Touch.OFF) {
            val it = presses.iterator()
            while (it.hasNext()) {
                val p = it.next()
                val age = (now - p.start).toFloat()
                val life = if (RgbEffects.touch == RgbEffects.Touch.ELECTRIC_TOUCH) 380f else 260f
                if (age >= life) {
                    it.remove()
                    continue
                }
                needFrames = true
                val k = 1f - age / life
                val c = if (rainbowTheme || base == RgbEffects.Base.RGB_WAVE || base == RgbEffects.Base.RAINBOW_FLOW)
                    color(p.rect.centerX() / w * 360f - t * 90f, 1f) else neon
                when (RgbEffects.touch) {
                    RgbEffects.Touch.KEY_GLOW -> {
                        fill.color = withAlpha(c, bright * k * (0.18f + 0.30f * intensity))
                        canvas.drawRoundRect(p.rect, radius, radius, fill)
                        stroke.strokeWidth = widthPx * (1.4f + k)
                        stroke.color = withAlpha(c, bright * k)
                        canvas.drawRoundRect(p.rect, radius, radius, stroke)
                    }
                    RgbEffects.Touch.ELECTRIC_TOUCH -> {
                        fill.color = withAlpha(c, bright * k * 0.12f)
                        canvas.drawRoundRect(p.rect, radius, radius, fill)
                        for (b in p.bolts) {
                            path.reset()
                            path.moveTo(p.rect.centerX(), p.rect.centerY())
                            for (i in 0 until 6) path.lineTo(b[i * 2], b[i * 2 + 1])
                            bolt.strokeWidth = widthPx * 2.6f
                            bolt.color = withAlpha(c, bright * k * 0.25f)
                            canvas.drawPath(path, bolt)
                            bolt.strokeWidth = widthPx * 0.9f
                            bolt.color = withAlpha(Color.WHITE, bright * k)
                            canvas.drawPath(path, bolt)
                        }
                        stroke.strokeWidth = widthPx * (1.2f + k * 1.5f)
                        stroke.color = withAlpha(c, bright * k)
                        canvas.drawRoundRect(p.rect, radius, radius, stroke)
                    }
                    else -> {}
                }
            }
        }

        if (needFrames && !frameScheduled && isAttachedToWindow) {
            frameScheduled = true
            postDelayed(tick, 33L) // ~30 кадров/с
        }
    }
}
