package dev.souchastnik.x.rgb

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.core.content.edit
import java.util.WeakHashMap

/**
 * RGB-слой Souchastnik X: настройки эффектов и общее состояние для
 * [RgbOverlayView]. Все настройки — в собственном файле SharedPreferences,
 * чтобы не пересекаться с настройками HeliBoard.
 *
 * Экономия батареи: если анимации выключены (в настройках, в режиме энергосбережения
 * или системным масштабом анимации 0), оверлей рисует только статичные неоновые
 * рамки и ни одного кадра в цикле не запрашивает.
 */
object RgbEffects {

    const val FILE = "souchastnik_rgb"

    /** Фоновый эффект рамок клавиш. */
    enum class Base(val title: String) {
        OFF("Выкл."),
        NEON_BORDERS("Неоновые рамки"),
        RGB_WAVE("RGB Wave"),
        RAINBOW_FLOW("Rainbow Flow"),
        NEON_PULSE("Neon Pulse"),
    }

    /** Эффект на нажатие. */
    enum class Touch(val title: String) {
        OFF("Выкл."),
        KEY_GLOW("Key Glow"),
        ELECTRIC_TOUCH("Electric Touch"),
    }

    /** Звуковой набор механической клавиатуры. */
    enum class SoundPack(val title: String) {
        SYSTEM("Системный звук"),
        BLUE("Blue switch — резкий клик"),
        RED("Red switch — мягкий «тук»"),
        BROWN("Brown switch — тактильный"),
        TYPEWRITER("Печатная машинка"),
    }

    private const val K_BASE = "base"
    private const val K_TOUCH = "touch"
    private const val K_BRIGHTNESS = "brightness"
    private const val K_INTENSITY = "intensity"
    private const val K_SPEED = "speed"
    private const val K_ANIM = "animations"
    private const val K_BOLD = "bold_keys"
    private const val K_COLOR = "neon_color"
    private const val K_COLOR_FROM_THEME = "color_from_theme"
    private const val K_SOUND = "sound_pack"
    private const val K_SOUND_VOLUME = "sound_volume"

    private var appCtx: Context? = null
    private var prefs: SharedPreferences? = null
    private var powerSave = false
    private var systemAnimOff = false

    @Volatile var base = Base.NEON_BORDERS; private set
    @Volatile var touch = Touch.KEY_GLOW; private set
    /** 0..1 */ @Volatile var brightness = 0.9f; private set
    /** 0..1 */ @Volatile var intensity = 0.6f; private set
    /** 0.25..3 */ @Volatile var speed = 1f; private set
    @Volatile var animationsPref = true; private set
    @Volatile var boldKeys = true; private set
    @Volatile var colorFromTheme = true; private set
    @Volatile var customColor = Color.parseColor("#00F0FF"); private set
    @Volatile var soundPack = SoundPack.SYSTEM; private set
    @Volatile var soundVolume = 0.6f; private set

    private val overlays = java.util.Collections.newSetFromMap(WeakHashMap<RgbOverlayView, Boolean>())

    /** Есть ли смысл гонять кадры: учитывает и настройку, и систему. */
    val animationsActive: Boolean get() = animationsPref && !powerSave && !systemAnimOff

    fun init(ctx: Context) {
        val c = ctx.applicationContext
        if (appCtx != null) return
        appCtx = c
        prefs = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        reload()
        refreshSystemState()
        MechanicalSounds.init(c)
    }

    fun prefs(ctx: Context): SharedPreferences = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun reload() {
        val p = prefs ?: return
        base = runCatching { Base.valueOf(p.getString(K_BASE, null) ?: Base.NEON_BORDERS.name) }.getOrDefault(Base.NEON_BORDERS)
        touch = runCatching { Touch.valueOf(p.getString(K_TOUCH, null) ?: Touch.KEY_GLOW.name) }.getOrDefault(Touch.KEY_GLOW)
        brightness = p.getInt(K_BRIGHTNESS, 90) / 100f
        intensity = p.getInt(K_INTENSITY, 60) / 100f
        speed = p.getInt(K_SPEED, 100) / 100f
        animationsPref = p.getBoolean(K_ANIM, true)
        boldKeys = p.getBoolean(K_BOLD, true)
        colorFromTheme = p.getBoolean(K_COLOR_FROM_THEME, true)
        customColor = p.getInt(K_COLOR, Color.parseColor("#00F0FF"))
        soundPack = runCatching { SoundPack.valueOf(p.getString(K_SOUND, null) ?: SoundPack.SYSTEM.name) }.getOrDefault(SoundPack.SYSTEM)
        soundVolume = p.getInt(K_SOUND_VOLUME, 60) / 100f
    }

    /** Читает энергосбережение и системный масштаб анимации. Вызывать при показе клавиатуры. */
    fun refreshSystemState() {
        val c = appCtx ?: return
        powerSave = (c.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
        systemAnimOff = try {
            AndroidSettings.Global.getFloat(c.contentResolver, AndroidSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (_: Exception) {
            false
        }
    }

    // ---- запись настроек ----
    private inline fun edit(block: SharedPreferences.Editor.() -> Unit) {
        prefs?.edit(action = block)
        reload()
        notifyChanged()
    }

    fun setBase(v: Base) = edit { putString(K_BASE, v.name) }
    fun setTouch(v: Touch) = edit { putString(K_TOUCH, v.name) }
    fun setBrightness(percent: Int) = edit { putInt(K_BRIGHTNESS, percent.coerceIn(10, 100)) }
    fun setIntensity(percent: Int) = edit { putInt(K_INTENSITY, percent.coerceIn(0, 100)) }
    fun setSpeed(percent: Int) = edit { putInt(K_SPEED, percent.coerceIn(25, 300)) }
    fun setAnimations(v: Boolean) = edit { putBoolean(K_ANIM, v) }
    fun setBoldKeys(v: Boolean) = edit { putBoolean(K_BOLD, v) }
    fun setColorFromTheme(v: Boolean) = edit { putBoolean(K_COLOR_FROM_THEME, v) }
    fun setCustomColor(v: Int) = edit { putInt(K_COLOR, v) }
    fun setSoundPack(v: SoundPack) {
        edit { putString(K_SOUND, v.name) }
        MechanicalSounds.preview(v)
    }
    fun setSoundVolume(percent: Int) = edit { putInt(K_SOUND_VOLUME, percent.coerceIn(0, 100)) }

    // ---- оверлеи ----
    fun register(v: RgbOverlayView) { overlays.add(v) }
    fun unregister(v: RgbOverlayView) { overlays.remove(v) }

    private fun notifyChanged() {
        for (v in overlays.toList()) v.onSettingsChanged()
    }

    /** Вызывается из KeyboardView.setKeyboard: раскладка сменилась, перерисовать рамки. */
    @JvmStatic
    fun onKeyboardChanged() {
        if (overlays.isEmpty()) return
        for (v in overlays.toList()) v.onKeyboardChanged()
    }

    /** Вызывается из LatinIME при нажатии клавиши. */
    @JvmStatic
    fun onKeyPress(code: Int) {
        if (touch == Touch.OFF || !animationsActive) return
        for (v in overlays.toList()) v.onKeyPress(code)
    }

    @JvmStatic
    fun onKeyboardShown() {
        refreshSystemState()
        for (v in overlays.toList()) v.onSettingsChanged()
    }

    // ---- цвет ----
    /** Базовый неоновый цвет для текущей темы HeliBoard. */
    fun neonColor(themeName: String?): Int {
        if (!colorFromTheme) return customColor
        return when (themeName) {
            "cyber_cyan" -> Color.parseColor("#00F0FF")
            "neon_pink" -> Color.parseColor("#FF2D95")
            "ultraviolet" -> Color.parseColor("#9D4DFF")
            "rainbow" -> Color.parseColor("#FF3B30")
            else -> customColor
        }
    }

    fun isRainbowTheme(themeName: String?) = themeName == "rainbow"

    // ---- жирный шрифт ----
    private val boldCache = HashMap<Typeface, Typeface>()

    @JvmStatic
    fun bolden(tf: Typeface): Typeface {
        if (!boldKeys || tf.isBold) return tf
        return synchronized(boldCache) {
            boldCache.getOrPut(tf) { Typeface.create(tf, Typeface.BOLD) }
        }
    }
}
