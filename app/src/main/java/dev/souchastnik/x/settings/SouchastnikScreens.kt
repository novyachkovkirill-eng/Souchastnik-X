package dev.souchastnik.x.settings

import android.graphics.Color as AColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.souchastnik.data.Articles
import dev.souchastnik.data.Triggers
import dev.souchastnik.engine.ModelStore
import dev.souchastnik.x.LegalPrefs
import dev.souchastnik.x.rgb.RgbEffects
import helium314.keyboard.settings.SearchSettingsScreen
import org.json.JSONObject

// ---------- общие строки настроек ----------

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
    )
}

@Composable
private fun SwitchRow(title: String, description: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(title: String, valueText: String, value: Int, min: Int, max: Int, onDone: (Int) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(valueText.replace("%v", v.toInt().toString()), style = MaterialTheme.typography.bodyMedium)
        }
        Slider(
            value = v,
            onValueChange = { v = it },
            valueRange = min.toFloat()..max.toFloat(),
            onValueChangeFinished = { onDone(v.toInt()) },
        )
    }
}

@Composable
private fun <T> ChoiceRow(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        for ((value, label) in options) {
            Row(
                Modifier.fillMaxWidth()
                    .selectable(selected = value == selected, role = Role.RadioButton, onClick = { onSelect(value) })
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = value == selected, onClick = null)
                Text(label, modifier = Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

// ---------- юридический анализ ----------

@Composable
fun LegalSettingsScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    SearchSettingsScreen(onClickBack = onClickBack, title = "Юридический анализ", settings = emptyList()) {
        var enabled by remember { mutableStateOf(LegalPrefs.isEnabled(ctx)) }
        var strip by remember { mutableStateOf(LegalPrefs.showStrip(ctx)) }
        var fallback by remember { mutableStateOf(LegalPrefs.dictionaryFallback(ctx)) }
        var modelInfo by remember { mutableStateOf(ModelStore.describe(ctx)) }
        var importStatus by remember { mutableStateOf("") }
        var testText by remember { mutableStateOf("") }

        runCatching { Articles.load(ctx); Triggers.load(ctx) }

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                importStatus = "Копирование…"
                Thread({
                    val err = ModelStore.import(ctx, uri) { bytes -> importStatus = "Копирование… ${bytes / (1024 * 1024)} МБ" }
                    importStatus = err ?: "Готово"
                    modelInfo = ModelStore.describe(ctx)
                }, "model-import").start()
            }
        }

        Column(Modifier.verticalScroll(rememberScrollState())) {
            SectionTitle("Анализ набираемого текста")
            SwitchRow(
                "Юридический анализ",
                "Локальная проверка текста на возможные статьи УК РФ и КоАП РФ. Ничего не блокирует и не отправляется.",
                enabled,
            ) { enabled = it; LegalPrefs.setEnabled(ctx, it) }
            SwitchRow("Показывать строку над подсказками", null, strip) { strip = it; LegalPrefs.setShowStrip(ctx, it) }
            SwitchRow(
                "Слова-маркеры без модели",
                "Если модель ИИ не загружена, показывать только явные совпадения по словарю (с пометкой, что это не оценка ИИ).",
                fallback,
            ) { fallback = it; LegalPrefs.setDictionaryFallback(ctx, it) }
            Note("Поля паролей, PIN, e-mail, адресов, чисел и телефонов, а также поля «инкогнито» не анализируются никогда.")

            SectionTitle("Модель ИИ (Qwen3.5-0.8B, llama.cpp)")
            Note("Состояние: $modelInfo")
            Note(
                "Приложение не имеет доступа в интернет, поэтому модель не скачивается само. Скачайте на телефон " +
                    "файл Qwen3.5-0.8B-Q4_0.gguf (huggingface.co/unsloth/Qwen3.5-0.8B-GGUF) и импортируйте его здесь. " +
                    "Файл остаётся только на устройстве.",
            )
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Импортировать GGUF") }
                OutlinedButton(onClick = { ModelStore.deleteImported(ctx); modelInfo = ModelStore.describe(ctx) }) { Text("Удалить") }
            }
            if (importStatus.isNotEmpty()) Note(importStatus)

            SectionTitle("Память и производительность")
            var threads by remember { mutableStateOf(LegalPrefs.maxThreads(ctx)) }
            SliderRow("Потоки CPU для модели", "%v", threads, 1, 4) { threads = it; LegalPrefs.setMaxThreads(ctx, it) }
            var idle by remember { mutableStateOf((LegalPrefs.idleMillis(ctx) / 1000).toInt()) }
            SliderRow("Выгрузка модели после простоя", "%v с", idle, 15, 600) { idle = it; LegalPrefs.setIdleSeconds(ctx, it) }
            var debounce by remember { mutableStateOf(LegalPrefs.debounceMs(ctx).toInt()) }
            SliderRow("Задержка ввода перед анализом", "%v мс", debounce, 300, 3000) { debounce = it; LegalPrefs.setDebounceMs(ctx, it) }
            Note("Модель загружается в фоне в отдельном процессе при первом наборе, выгружается после простоя и при нехватке памяти системы.")

            SectionTitle("Проверка словаря")
            OutlinedTextField(
                value = testText,
                onValueChange = { testText = it },
                label = { Text("Введите фразу для проверки") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            val hit = if (testText.isBlank()) null else runCatching { Triggers.match(testText) }.getOrNull()
            if (hit != null) {
                val codes = hit.codes.mapNotNull { Articles[it] }
                Note(
                    if (codes.isEmpty()) "Триггеров нет — модель не запускалась бы."
                    else "Кандидаты для модели:\n" + codes.joinToString("\n") { "• " + it.strip() },
                )
            }

            SectionTitle("Справочник")
            Note(
                "Статей в базе: ${Articles.size()}. Актуален на ${Articles.actualAsOf}. ${Articles.disclaimer}\n" +
                    "Результат — оценка ИИ или совпадение по словам, а не установленный юридический факт.",
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---------- RGB-оформление ----------

private val PALETTE = listOf("#00F0FF", "#FF2D95", "#9D4DFF", "#39FF14", "#FFB000", "#FF3B30", "#FFFFFF")

@Composable
fun RgbSettingsScreen(onClickBack: () -> Unit, onClickColors: () -> Unit) {
    val ctx = LocalContext.current
    RgbEffects.init(ctx)
    SearchSettingsScreen(onClickBack = onClickBack, title = "RGB-оформление", settings = emptyList()) {
        var base by remember { mutableStateOf(RgbEffects.base) }
        var touch by remember { mutableStateOf(RgbEffects.touch) }
        var bold by remember { mutableStateOf(RgbEffects.boldKeys) }
        var anim by remember { mutableStateOf(RgbEffects.animationsPref) }
        var fromTheme by remember { mutableStateOf(RgbEffects.colorFromTheme) }
        var custom by remember { mutableStateOf(RgbEffects.customColor) }
        var sound by remember { mutableStateOf(RgbEffects.soundPack) }
        var transferStatus by remember { mutableStateOf("") }

        val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) {
                transferStatus = runCatching {
                    ctx.contentResolver.openOutputStream(uri)!!.use { it.write(exportJson().toByteArray()) }
                    "Настройки эффектов сохранены"
                }.getOrElse { "Ошибка экспорта: ${it.message}" }
            }
        }
        val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                transferStatus = runCatching {
                    val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                    importJson(text)
                    base = RgbEffects.base; touch = RgbEffects.touch; bold = RgbEffects.boldKeys
                    anim = RgbEffects.animationsPref; fromTheme = RgbEffects.colorFromTheme
                    custom = RgbEffects.customColor; sound = RgbEffects.soundPack
                    "Настройки эффектов загружены"
                }.getOrElse { "Ошибка импорта: ${it.message}" }
            }
        }

        Column(Modifier.verticalScroll(rememberScrollState())) {
            SectionTitle("Темы")
            Note("Готовые темы (Cyber Cyan, Neon Pink, Ultraviolet, Rainbow) выбираются в «Внешний вид → Цвета». Редактор цветов, импорт и экспорт тем — там же.")
            OutlinedButton(onClick = onClickColors, modifier = Modifier.padding(horizontal = 16.dp)) { Text("Открыть «Внешний вид»") }

            SectionTitle("Клавиши")
            SwitchRow("Жирные символы", "Буквы на клавишах рисуются жирным шрифтом.", bold) { bold = it; RgbEffects.setBoldKeys(it) }
            Note("Высота клавиш и размер букв: «Внешний вид → Высота клавиатуры / Масштаб шрифта».")

            SectionTitle("Эффекты")
            ChoiceRow("Рамки клавиш", RgbEffects.Base.entries.map { it to it.title }, base) { base = it; RgbEffects.setBase(it) }
            ChoiceRow("Эффект нажатия", RgbEffects.Touch.entries.map { it to it.title }, touch) { touch = it; RgbEffects.setTouch(it) }
            var brightness by remember { mutableStateOf(Math.round(RgbEffects.brightness * 100)) }
            SliderRow("Яркость", "%v%", brightness, 10, 100) { brightness = it; RgbEffects.setBrightness(it) }
            var intensity by remember { mutableStateOf(Math.round(RgbEffects.intensity * 100)) }
            SliderRow("Интенсивность", "%v%", intensity, 0, 100) { intensity = it; RgbEffects.setIntensity(it) }
            var speed by remember { mutableStateOf(Math.round(RgbEffects.speed * 100)) }
            SliderRow("Скорость анимации", "%v%", speed, 25, 300) { speed = it; RgbEffects.setSpeed(it) }
            SwitchRow(
                "Анимации",
                "Выключите для экономии батареи: останутся статичные неоновые рамки. Анимации также отключаются в режиме энергосбережения.",
                anim,
            ) { anim = it; RgbEffects.setAnimations(it) }

            SectionTitle("Цвет неона")
            SwitchRow("Цвет по теме", "Cyber Cyan — голубой, Neon Pink — розовый, Ultraviolet — фиолетовый.", fromTheme) {
                fromTheme = it; RgbEffects.setColorFromTheme(it)
            }
            if (!fromTheme) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (hex in PALETTE) {
                        val c = AColor.parseColor(hex)
                        Spacer(
                            Modifier.size(34.dp).clip(CircleShape).background(Color(c))
                                .border(if (c == custom) 3.dp else 1.dp, if (c == custom) MaterialTheme.colorScheme.onSurface else Color.Gray, CircleShape)
                                .clickable { custom = c; RgbEffects.setCustomColor(c) },
                        )
                    }
                }
            }

            SectionTitle("Звуки клавиш")
            ChoiceRow("Звуковой набор", RgbEffects.SoundPack.entries.map { it to it.title }, sound) { sound = it; RgbEffects.setSoundPack(it) }
            var vol by remember { mutableStateOf(Math.round(RgbEffects.soundVolume * 100)) }
            SliderRow("Громкость набора", "%v%", vol, 0, 100) { vol = it; RgbEffects.setSoundVolume(it) }
            Note("Наборы синтезируются на устройстве. Звук включается в «Настройки → Звук при нажатии клавиш».")

            SectionTitle("Перенос настроек эффектов")
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { exporter.launch("souchastnik-x-rgb.json") }) { Text("Экспорт") }
                OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Импорт") }
            }
            if (transferStatus.isNotEmpty()) Note(transferStatus)
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun exportJson(): String = JSONObject().apply {
    put("format", "souchastnik-x-rgb")
    put("version", 1)
    put("base", RgbEffects.base.name)
    put("touch", RgbEffects.touch.name)
    put("brightness", Math.round(RgbEffects.brightness * 100))
    put("intensity", Math.round(RgbEffects.intensity * 100))
    put("speed", Math.round(RgbEffects.speed * 100))
    put("animations", RgbEffects.animationsPref)
    put("bold_keys", RgbEffects.boldKeys)
    put("color_from_theme", RgbEffects.colorFromTheme)
    put("neon_color", String.format("#%06X", RgbEffects.customColor and 0xFFFFFF))
    put("sound_pack", RgbEffects.soundPack.name)
    put("sound_volume", Math.round(RgbEffects.soundVolume * 100))
}.toString(2)

private fun importJson(text: String) {
    val o = JSONObject(text)
    require(o.optString("format") == "souchastnik-x-rgb") { "это не файл настроек Souchastnik X" }
    runCatching { RgbEffects.setBase(RgbEffects.Base.valueOf(o.getString("base"))) }
    runCatching { RgbEffects.setTouch(RgbEffects.Touch.valueOf(o.getString("touch"))) }
    if (o.has("brightness")) RgbEffects.setBrightness(o.getInt("brightness"))
    if (o.has("intensity")) RgbEffects.setIntensity(o.getInt("intensity"))
    if (o.has("speed")) RgbEffects.setSpeed(o.getInt("speed"))
    if (o.has("animations")) RgbEffects.setAnimations(o.getBoolean("animations"))
    if (o.has("bold_keys")) RgbEffects.setBoldKeys(o.getBoolean("bold_keys"))
    if (o.has("color_from_theme")) RgbEffects.setColorFromTheme(o.getBoolean("color_from_theme"))
    if (o.has("neon_color")) RgbEffects.setCustomColor(AColor.parseColor(o.getString("neon_color")))
    runCatching { RgbEffects.setSoundPack(RgbEffects.SoundPack.valueOf(o.getString("sound_pack"))) }
    if (o.has("sound_volume")) RgbEffects.setSoundVolume(o.getInt("sound_volume"))
}
