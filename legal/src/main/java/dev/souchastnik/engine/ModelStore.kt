package dev.souchastnik.engine

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException

/**
 * Где лежит GGUF-файл модели. Два источника, в порядке приоритета:
 *
 * 1. Импортированный пользователем файл: `filesDir/models/model.gguf`.
 *    Приложение не имеет разрешения INTERNET, поэтому скачать модель само не
 *    может — пользователь скачивает Qwen3.5-0.8B (GGUF, Q4_0) сам и выбирает
 *    файл в настройках «Юридический анализ → Импортировать модель».
 * 2. Встроенный в APK файл (вариант сборки «with-model»): лежит в
 *    nativeLibraryDir как `libmodel-qwen35-08b-q40.so` — так его можно
 *    mmap-ить без копии (см. README оригинального Соучастника).
 */
object ModelStore {

    private const val DIR = "models"
    private const val FILE = "model.gguf"

    /** GGUF начинается с магии "GGUF". */
    private val MAGIC = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte())

    fun importedFile(ctx: Context): File = File(File(ctx.filesDir, DIR), FILE)

    fun bundledFile(ctx: Context): File = File(ctx.applicationInfo.nativeLibraryDir, LlamaBridge.MODEL_LIB)

    /** Файл модели, который будет загружен, либо null. */
    fun resolve(ctx: Context): File? {
        val imported = importedFile(ctx)
        if (imported.isFile && imported.length() > 0) return imported
        val bundled = bundledFile(ctx)
        if (bundled.isFile && bundled.length() > 0) return bundled
        return null
    }

    fun describe(ctx: Context): String {
        val f = resolve(ctx) ?: return "модель не установлена"
        val mb = f.length() / (1024 * 1024)
        val where = if (f == importedFile(ctx)) "импортирована" else "встроена в APK"
        return "$where, $mb МБ"
    }

    fun isGguf(file: File): Boolean = try {
        file.inputStream().use { s ->
            val head = ByteArray(4)
            s.read(head) == 4 && head.contentEquals(MAGIC)
        }
    } catch (_: IOException) {
        false
    }

    /**
     * Копирует выбранный пользователем файл в filesDir. Долгая операция
     * (сотни МБ) — вызывать только в фоне. Проверяет магию GGUF; при ошибке
     * не оставляет полузаписанный файл.
     *
     * @return null при успехе, иначе текст ошибки для пользователя.
     */
    fun import(ctx: Context, uri: Uri, onProgress: (Long) -> Unit = {}): String? {
        val dir = File(ctx.filesDir, DIR).apply { mkdirs() }
        val tmp = File(dir, "$FILE.part")
        try {
            val input = ctx.contentResolver.openInputStream(uri) ?: return "не удалось открыть файл"
            input.use { inp ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20)
                    var total = 0L
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        onProgress(total)
                    }
                }
            }
            if (!isGguf(tmp)) {
                tmp.delete()
                return "это не GGUF-файл модели"
            }
            val target = File(dir, FILE)
            target.delete()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return "не удалось сохранить файл"
            }
            return null
        } catch (e: IOException) {
            tmp.delete()
            return "ошибка копирования: ${e.message}"
        } catch (e: SecurityException) {
            tmp.delete()
            return "нет доступа к файлу"
        }
    }

    fun deleteImported(ctx: Context): Boolean = importedFile(ctx).delete()
}
