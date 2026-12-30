package com.rovr.mods

import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/** A fonte que o usuário importou direto (fora de um mod). Só uma por vez. */
class FontStore(private val dir: File) {
    val file = File(dir, "font.ttf")
    private val nameFile = File(dir, "name.txt")

    val name: String? get() = if (file.isFile) runCatching { nameFile.readText() }.getOrDefault("Fonte") else null

    /** Valida numa cópia temporária; se der erro, a fonte atual continua como está. */
    fun import(input: InputStream, displayName: String, verify: (File) -> Unit) {
        dir.mkdirs()
        if (!displayName.lowercase().endsWith(".ttf")) throw ModException("Escolha um arquivo .ttf")
        val temp = File(dir, "import.ttf")
        try {
            temp.outputStream().use { out ->
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_BYTES) throw ModException("Fonte maior que 5 MB")
                    out.write(buffer, 0, count)
                }
            }
            checkTtf(temp)
            verify(temp)
            file.delete()
            if (!temp.renameTo(file)) throw ModException("Não foi possível salvar a fonte")
            nameFile.writeText(displayName.take(60))
        } finally {
            temp.delete()
        }
    }

    fun remove() {
        file.delete()
        nameFile.delete()
    }

    companion object {
        private const val MAX_BYTES = 5L * 1024 * 1024

        /** Confere a estrutura do TTF antes de entregar o arquivo ao Android. */
        fun checkTtf(file: File) {
            fun bad(): Nothing = throw ModException("Arquivo TTF inválido ou corrompido")
            if (file.length() > MAX_BYTES) throw ModException("Fonte maior que 5 MB")
            try {
                RandomAccessFile(file, "r").use { f ->
                    val version = f.readInt()
                    if (version != 0x00010000 && version != 0x74727565) bad()
                    val count = f.readUnsignedShort()
                    if (count !in 1..100) bad()
                    f.seek(12)
                    val tags = HashSet<String>()
                    repeat(count) {
                        val tag = ByteArray(4).also { f.readFully(it) }
                        f.readInt() // soma de verificação
                        val offset = f.readInt().toLong() and 0xFFFFFFFFL
                        val length = f.readInt().toLong() and 0xFFFFFFFFL
                        if (offset + length > file.length()) bad()
                        tags.add(String(tag, Charsets.ISO_8859_1))
                    }
                    if (!tags.containsAll(listOf("cmap", "head", "hhea", "hmtx", "maxp"))) bad()
                }
            } catch (e: ModException) {
                throw e
            } catch (e: Exception) {
                bad()
            }
        }
    }
}
