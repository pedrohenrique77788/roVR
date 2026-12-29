package com.rovr.mods

import org.json.JSONObject
import java.io.File
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Tema já validado. Campos nulos mantêm o visual original. */
data class ModTheme(val accent: Int? = null, val background: Int? = null, val image: Any? = null)

/**
 * Transforma arquivos declarativos dos mods em valores que o app decide como usar.
 * Nada de um mod é executado nem inflado como layout.
 */
class ModLoader(
    private val storage: ModStorage,
    private val recovery: ModRecoveryManager,
    private val logger: ModLogger,
    private val decodeImage: (File) -> Any,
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
                    part.image ?: theme.image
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
        val file = storage.resolve(id, "themes/theme.json")
        if (!file.exists()) return ModTheme() // mod sem tema é válido
        if (file.length() > 64 * 1024) throw ModException("theme.json grande demais")
        val json = JSONObject(file.readText())

        val background = color(json, "backgroundColor")
        // Os textos do app são brancos: fundo claro deixaria a tela ilegível
        if (background != null && brightness(background) > 110)
            throw ModException("backgroundColor claro demais para o texto do app")

        val path = json.optString("backgroundImage")
        val image = if (path.isEmpty()) null else {
            val source = storage.resolve(id, path)
            if (!source.isFile) throw ModException("Imagem não encontrada: ${path.take(80)}")
            decodeImage(source)
        }
        val accent = color(json, "accentColor")
        // Os ícones sobre o destaque também são brancos
        if (accent != null && brightness(accent) > 230)
            throw ModException("accentColor claro demais para os ícones do app")
        return ModTheme(accent, background, image)
    }

    private fun color(json: JSONObject, key: String): Int? {
        if (!json.has(key)) return null
        val text = json.getString(key)
        if (!Regex("#[0-9A-Fa-f]{6}").matches(text)) throw ModException("$key deve ter o formato #RRGGBB")
        return (0xFF000000L or text.substring(1).toLong(16)).toInt()
    }

    private fun brightness(color: Int) =
        (299 * (color shr 16 and 255) + 587 * (color shr 8 and 255) + 114 * (color and 255)) / 1000
}
