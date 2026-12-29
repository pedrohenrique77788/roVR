package com.rovr.mods

import java.io.File

/** Único lugar que sabe onde os mods ficam. Nada aqui sai de [root]. */
class ModStorage(val root: File) {
    val installed = File(root, "installed")
    private val data = File(root, "data")
    val staging = File(root, "staging")

    init {
        installed.mkdirs()
        data.mkdirs()
        staging.mkdirs()
    }

    private fun checked(id: String): String {
        if (!ModManifest.isValidId(id)) throw ModException("Identificador inválido")
        return id
    }

    fun modDir(id: String) = File(installed, checked(id))

    /** Reservado para dados gravados pelo mod em versões futuras. */
    fun dataDir(id: String) = File(data, checked(id))

    fun listIds(): List<String> =
        installed.listFiles().orEmpty().filter { it.isDirectory && ModManifest.isValidId(it.name) }
            .map { it.name }.sorted()

    /** Caminho dentro do próprio mod, ou exceção se tentar escapar para outro lugar. */
    fun resolve(id: String, relative: String): File {
        val base = modDir(id).canonicalFile
        val file = File(base, relative).canonicalFile
        if (File(relative).isAbsolute || !file.path.startsWith(base.path + File.separator))
            throw ModException("Acesso fora da pasta do mod: ${relative.take(80)}")
        return file
    }

    fun readManifest(id: String): ModManifest {
        val file = resolve(id, ModManifest.FILE)
        if (!file.isFile || file.length() > 64 * 1024) throw ModException("Manifesto ausente ou grande demais")
        val manifest = ModManifest.parse(file.readText())
        if (manifest.id != id) throw ModException("Manifesto não corresponde à pasta")
        return manifest
    }

    fun delete(id: String) {
        modDir(id).deleteRecursively()
        dataDir(id).deleteRecursively()
    }

    fun clearStaging() {
        staging.listFiles()?.forEach { it.deleteRecursively() }
    }
}
