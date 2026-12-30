package com.rovr.mods

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Copia o ZIP para uma área temporária, valida tudo e só então move para a pasta do mod. */
class ModInstaller(private val storage: ModStorage, private val limits: ModLimits = ModLimits()) {

    @Synchronized
    fun install(input: InputStream): ModManifest {
        val work = File(storage.staging, UUID.randomUUID().toString()).apply { mkdirs() }
        try {
            val zipFile = File(work, "package.zip")
            FileOutputStream(zipFile).use { copy(input, it, limits.maxZipBytes, "O ZIP é grande demais") }
            val content = File(work, "content").apply { mkdirs() }
            extract(zipFile, content)

            val manifestFile = File(content, ModManifest.FILE)
            if (manifestFile.length() > 64 * 1024) throw ModException("manifest.json grande demais")
            val manifest = ModManifest.parse(manifestFile.readText())

            val target = storage.modDir(manifest.id)
            // Não sobrescreve: um ZIP não pode tomar o lugar de outro mod usando o mesmo id
            if (target.exists()) throw ModException("Já existe um mod com o id ${manifest.id}. Desinstale-o antes.")
            if (!content.renameTo(target)) throw ModException("Não foi possível instalar o mod")
            return manifest
        } catch (e: ModException) {
            throw e
        } catch (e: Exception) {
            throw ModException("ZIP inválido ou corrompido", e)
        } finally {
            work.deleteRecursively()
        }
    }

    private fun extract(source: File, destination: File) {
        val base = destination.canonicalPath + File.separator
        ZipFile(source).use { zip ->
            if (zip.size() > limits.maxEntries) throw ModException("Arquivos demais no ZIP")
            if (zip.getEntry(ModManifest.FILE) == null)
                throw ModException("manifest.json não encontrado na raiz do ZIP")

            val seen = HashSet<String>()
            var total = 0L
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry: ZipEntry = entries.nextElement()
                val name = ModValidator.checkPath(entry.name, limits)
                if (!seen.add(name.lowercase())) throw ModException("Arquivo repetido no ZIP: $name")

                val out = File(destination, name)
                // Segunda barreira contra ZIP Slip
                if (!out.canonicalPath.startsWith(base)) throw ModException("Caminho fora da pasta do mod: $name")
                if (entry.isDirectory) {
                    out.mkdirs()
                    continue
                }
                out.parentFile?.mkdirs()
                val limit = minOf(limits.maxFileBytes, limits.maxTotalBytes - total)
                // Conta os bytes de verdade: o tamanho declarado no ZIP pode mentir
                val written = zip.getInputStream(entry).use { stream ->
                    FileOutputStream(out).use { copy(stream, it, limit, "Conteúdo grande demais: $name") }
                }
                total += written
                val compressed = entry.compressedSize
                if (written > 1024 * 1024 && compressed > 0 && written / compressed > limits.maxRatio)
                    throw ModException("Compressão suspeita (possível ZIP bomb): $name")

                val head = ByteArray(12)
                val read = out.inputStream().use { it.read(head) }
                ModValidator.checkContent(name, head.copyOf(maxOf(read, 0)))
                if (name.lowercase().endsWith(".ttf")) FontStore.checkTtf(out)
            }
        }
    }

    private fun copy(input: InputStream, output: OutputStream, limit: Long, tooBig: String): Long {
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return total
            total += count
            if (total > limit) throw ModException(tooBig)
            output.write(buffer, 0, count)
        }
    }
}
