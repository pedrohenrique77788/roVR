package com.rovr.mods

data class ModLimits(
    val maxZipBytes: Long = 50L * 1024 * 1024,
    val maxTotalBytes: Long = 100L * 1024 * 1024,
    val maxFileBytes: Long = 20L * 1024 * 1024,
    val maxEntries: Int = 1000,
    val maxDepth: Int = 8,
    val maxRatio: Long = 100
)

/** Regras do que um ZIP pode conter. Lista de permitidos: o que não está aqui é recusado. */
object ModValidator {
    private val FOLDERS = setOf("assets", "textures", "sounds", "themes", "screens", "scripts", "config", "icons", "fonts")
    private val EXTENSIONS = setOf("json", "txt", "md", "png", "jpg", "jpeg", "webp", "ogg", "mp3", "wav", "m4a")
    private val ROOT_EXTENSIONS = setOf("txt", "md")

    /** Devolve o caminho se for seguro; diretórios terminam com "/". */
    fun checkPath(name: String, limits: ModLimits = ModLimits()): String {
        fun refuse(why: String): Nothing = throw ModException("Arquivo recusado ($why): ${name.take(80)}")

        if (name.isEmpty() || name.length > 200) refuse("nome inválido")
        if (name.startsWith("/") || name.contains('\\') || name.contains(':')) refuse("caminho absoluto ou inválido")
        if (name.any { it.code < 32 }) refuse("caractere de controle")

        val directory = name.endsWith("/")
        val parts = name.removeSuffix("/").split("/")
        if (parts.any { it.isEmpty() || it.startsWith(".") || it.length > 100 }) refuse("caminho suspeito")
        if (parts.size > limits.maxDepth) refuse("pastas demais")

        if (parts.size == 1 && !directory) {
            if (name != ModManifest.FILE && name != ModLayoutSpec.FILE && extension(name) !in ROOT_EXTENSIONS)
                refuse("não permitido na raiz")
            return name
        }
        if (parts[0] !in FOLDERS) refuse("pasta não permitida")
        if (directory) return name

        val extension = extension(name)
        // Scripts são apenas guardados; nada os executa nesta versão
        val allowed = extension in EXTENSIONS || (extension == "js" && parts[0] == "scripts") ||
            (extension == "ttf" && parts[0] == "fonts")
        if (!allowed) refuse("tipo não permitido")
        return name
    }

    private fun extension(name: String) = name.substringAfterLast('/').substringAfterLast('.', "").lowercase()

    /** Confere os primeiros bytes: um executável renomeado não passa. */
    fun checkContent(name: String, head: ByteArray) {
        fun starts(vararg bytes: Int, at: Int = 0) =
            head.size >= at + bytes.size && bytes.indices.all { head[at + it] == bytes[it].toByte() }

        val executable = starts(0x64, 0x65, 0x78, 0x0A) ||   // DEX
            starts(0x7F, 0x45, 0x4C, 0x46) ||                // ELF (.so)
            starts(0x50, 0x4B, 0x03, 0x04) ||                // ZIP, APK, JAR
            starts(0xCA, 0xFE, 0xBA, 0xBE)                   // .class
        if (executable) throw ModException("Código ou pacote escondido em $name")

        val image = when (extension(name)) {
            "png" -> starts(0x89, 0x50, 0x4E, 0x47)
            "jpg", "jpeg" -> starts(0xFF, 0xD8, 0xFF)
            "webp" -> starts(0x52, 0x49, 0x46, 0x46) && starts(0x57, 0x45, 0x42, 0x50, at = 8)
            else -> true
        }
        if (!image) throw ModException("Imagem inválida: $name")

        val sound = when (extension(name)) {
            "ogg" -> starts(0x4F, 0x67, 0x67, 0x53)
            "wav" -> starts(0x52, 0x49, 0x46, 0x46) && starts(0x57, 0x41, 0x56, 0x45, at = 8)
            "mp3" -> starts(0x49, 0x44, 0x33) ||
                (head.size > 1 && head[0] == 0xFF.toByte() && head[1].toInt() and 0xE0 == 0xE0)
            "m4a" -> starts(0x66, 0x74, 0x79, 0x70, at = 4)
            else -> true
        }
        if (!sound) throw ModException("Som inválido: $name")
    }
}
