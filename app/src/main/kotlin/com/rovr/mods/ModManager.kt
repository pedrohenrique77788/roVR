package com.rovr.mods

import java.io.File
import java.io.InputStream

data class InstalledMod(
    val id: String,
    val manifest: ModManifest?, // nulo se o manifesto instalado estiver corrompido
    val enabled: Boolean,
    val disabledReason: String?
)

/** Ponto de entrada da infraestrutura de mods. Sem dependências do Android, para ser testável. */
class ModManager(
    root: File,
    decodeImage: (File) -> Any,
    limits: ModLimits = ModLimits(),
    timeoutMs: Long = 5000
) {
    val logger = ModLogger(File(root, "diagnostics.log"))
    val storage = ModStorage(root)
    val recovery = ModRecoveryManager(File(root, "state.json"), logger)
    private val installer = ModInstaller(storage, limits)
    private val loader = ModLoader(storage, recovery, logger, decodeImage, timeoutMs)
    val fonts = FontStore(File(root, "userfont"))
    private val decode = decodeImage

    fun importFont(input: InputStream, displayName: String) = try {
        fonts.import(input, displayName) { decode(it) }
        logger.log("Fonte importada: ${displayName.take(60)}")
    } catch (e: ModException) {
        logger.log("Fonte recusada: ${e.message}")
        throw e
    }

    private fun userFont(): Any? {
        if (recovery.safeMode || !fonts.file.isFile) return null
        return try {
            decode(fonts.file)
        } catch (e: Throwable) {
            logger.log("Fonte removida por erro: $e")
            fonts.remove()
            null
        }
    }

    fun list(): List<InstalledMod> = storage.listIds().map { id ->
        val manifest = try {
            storage.readManifest(id)
        } catch (e: Exception) {
            null
        }
        InstalledMod(id, manifest, recovery.isEnabled(id), recovery.disabledReason(id))
    }

    /** Mods recém-instalados ficam desativados até o usuário ativar. */
    fun install(input: InputStream): ModManifest = try {
        installer.install(input).also {
            recovery.forget(it.id)
            logger.log("Mod instalado: ${it.id} ${it.version}")
        }
    } catch (e: ModException) {
        logger.log("Importação recusada: ${e.message}")
        throw e
    }

    fun setEnabled(id: String, on: Boolean) = recovery.setEnabled(id, on)

    fun uninstall(id: String) {
        recovery.forget(id)
        storage.delete(id)
        logger.log("Mod removido: $id")
    }

    fun load(): ModTheme {
        val theme = loader.load()
        // A fonte escolhida pelo usuário vale mais que a de um mod
        return theme.copy(font = userFont() ?: theme.font)
    }
}
