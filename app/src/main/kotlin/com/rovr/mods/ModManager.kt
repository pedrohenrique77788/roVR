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

    fun load(): ModTheme = loader.load()
}
