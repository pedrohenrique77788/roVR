package com.rovr.mods

import org.json.JSONObject
import java.io.File
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Tema já validado. Campos nulos ou vazios mantêm o visual original. */
data class ModTheme(
    val accent: Int? = null,
    val background: Int? = null,
    val image: Any? = null,
    val panel: Int? = null,
    val heart: Int? = null,
    val bar: List<Int> = emptyList(),
    val icons: Map<String, Any> = emptyMap(),
    val sounds: Map<String, Any> = emptyMap(),
    val font: Any? = null,
    val layout: ModLayoutSpec = ModLayoutSpec()
)

/**
 * Transforma arquivos declarativos dos mods em valores que o app decide como usar.
 * Nada de um mod é executado nem inflado como layout.
 */
class ModLoader(
    private val storage: ModStorage,
    private val recovery: ModRecoveryManager,
    private val logger: ModLogger,
    private val decode: (File) -> Any,
    private val timeoutMs: Long = 5000
) {
    @Synchronized
    fun load(): ModTheme {
        var theme = ModTheme()
        if (recovery.safeMode) return theme
        for (id in recovery.enabledIds()) {
            if (!storage.modDir(id).isDirectory) {
                recovery.forget(id)
                continue
            }
            recovery.beginLoad(id)
            var success = false
            try {
                val part = withTimeout { read(id) }
                // Em caso de conflito, vale o mod ativado por último
                theme = ModTheme(
                    part.accent ?: theme.accent,
                    part.background ?: theme.background,
                    part.image ?: theme.image,
                    part.panel ?: theme.panel,
                    part.heart ?: theme.heart,
                    part.bar.ifEmpty { theme.bar },
                    theme.icons + part.icons,
                    theme.sounds + part.sounds,
                    part.font ?: theme.font,
                    part.layout.mergeOver(theme.layout)
                )
                success = true
            } catch (e: Throwable) {
                val cause = if (e is ExecutionException) e.cause ?: e else e
                val reason = when (cause) {
                    is TimeoutException -> "Demorou demais para carregar"
                    is OutOfMemoryError -> "Usou memória demais"
                    else -> cause.message ?: cause.javaClass.simpleName
                }
                logger.log("Erro ao carregar $id: $cause")
                recovery.reportFailure(id, reason)
            } finally {
                recovery.endLoad(success)
            }
        }
        return theme
    }

    private fun <T> withTimeout(block: () -> T): T {
        val task = FutureTask { block() }
        Thread(task, "rovr-mod").apply { isDaemon = true }.start()
        return try {
            task.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            task.cancel(true)
            throw e
        }
    }

    private fun read(id: String): ModTheme {
        storage.readManifest(id)
        val icons = named(id, "icons", ICONS, setOf("png"), 256L * 1024)
        val sounds = named(id, "sounds", SOUNDS, setOf("ogg", "mp3", "wav", "m4a"), 1024L * 1024)

        val fonts = files(id, "fonts").filter { it.extension.lowercase() == "ttf" }
        if (fonts.size > 1) throw ModException("Use só um arquivo .ttf em fonts/")
        val font = fonts.firstOrNull()?.let {
            FontStore.checkTtf(it)
            decode(it)
        }
        val assets = ModTheme(icons = icons, sounds = sounds, font = font, layout = readLayout(id))

        val file = storage.resolve(id, "themes/theme.json")
        if (!file.exists()) return assets // mod sem theme.json é válido
        if (file.length() > 64 * 1024) throw ModException("theme.json grande demais")
        val json = JSONObject(file.readText())

        val path = json.optString("backgroundImage")
        val image = if (path.isEmpty()) null else {
            val source = storage.resolve(id, path)
            if (!source.isFile) throw ModException("Imagem não encontrada: ${path.take(80)}")
            decode(source)
        }
        return assets.copy(
            // Textos e ícones do app são brancos: cores claras demais os esconderiam
            accent = color(json, "accentColor", 230),
            background = color(json, "backgroundColor", 110),
            panel = color(json, "panelColor", 110),
            heart = color(json, "heartColor", 255),
            bar = barColors(json),
            image = image
        )
    }

    private fun readLayout(id: String): ModLayoutSpec {
        val file = storage.resolve(id, ModLayoutSpec.FILE)
        if (!file.exists()) return ModLayoutSpec()
        if (!file.isFile) throw ModException("layout.json inválido")
        if (file.length() > 64 * 1024) throw ModException("layout.json grande demais")
        return ModLayoutSpec.parse(file.readText())
    }

    private fun files(id: String, folder: String): List<File> =
        storage.resolve(id, folder).listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }

    /** Arquivos cujo nome diz onde entram; nome desconhecido é erro, para pegar digitação errada. */
    private fun named(id: String, folder: String, names: Set<String>, types: Set<String>, max: Long): Map<String, Any> {
        val result = HashMap<String, Any>()
        for (file in files(id, folder)) {
            val name = file.nameWithoutExtension
            if (name !in names || file.extension.lowercase() !in types)
                throw ModException("Arquivo não reconhecido: $folder/${file.name}")
            if (file.length() > max) throw ModException("Arquivo grande demais: $folder/${file.name}")
            result[name] = decode(file)
        }
        return result
    }

    private fun barColors(json: JSONObject): List<Int> {
        if (!json.has("seekBarColors")) return emptyList()
        val array = json.getJSONArray("seekBarColors")
        if (array.length() !in 1..7) throw ModException("seekBarColors deve ter de 1 a 7 cores")
        return List(array.length()) { parse(array.getString(it), "seekBarColors") }
    }

    private fun color(json: JSONObject, key: String, maxBrightness: Int): Int? {
        if (!json.has(key)) return null
        val color = parse(json.getString(key), key)
        val brightness = (299 * (color shr 16 and 255) + 587 * (color shr 8 and 255) + 114 * (color and 255)) / 1000
        if (brightness > maxBrightness) throw ModException("$key claro demais para o app")
        return color
    }

    private fun parse(text: String, key: String): Int {
        if (!Regex("#[0-9A-Fa-f]{6}").matches(text)) throw ModException("$key deve ter o formato #RRGGBB")
        return (0xFF000000L or text.substring(1).toLong(16)).toInt()
    }

    companion object {
        val ICONS = setOf("home", "search", "library", "favorites", "play", "pause", "next", "prev",
            "heart", "heart_filled", "shuffle", "repeat", "queue", "timer")
        val SOUNDS = setOf("tap", "play", "pause", "next", "prev", "like")
    }
}
