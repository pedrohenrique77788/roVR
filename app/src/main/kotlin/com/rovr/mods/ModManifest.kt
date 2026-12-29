package com.rovr.mods

import org.json.JSONObject

/** Erro esperado de um mod; a mensagem pode ser mostrada ao usuário. */
class ModException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class ModManifest(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String
) {
    companion object {
        const val FILE = "manifest.json"
        const val FORMAT = 1

        // Sem barras nem "..": o id vira nome de pasta
        private val ID = Regex("[a-z0-9]+([._-][a-z0-9]+)*")
        private val VERSION = Regex("[0-9A-Za-z][0-9A-Za-z.+_-]{0,31}")

        fun isValidId(id: String) = id.length in 3..64 && ID.matches(id)

        fun parse(text: String): ModManifest {
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw ModException("manifest.json não é um JSON válido", e)
            }
            if (json.optInt("formatVersion", FORMAT) != FORMAT)
                throw ModException("Versão de formato não suportada")

            fun field(key: String, max: Int): String {
                val value = (json.opt(key) as? String)?.trim().orEmpty()
                if (value.isEmpty()) throw ModException("manifest.json sem o campo \"$key\"")
                if (value.length > max) throw ModException("Campo \"$key\" longo demais")
                return value
            }

            val id = field("id", 64)
            if (!isValidId(id)) throw ModException("Identificador inválido: use letras minúsculas, números, . _ -")
            val version = field("version", 32)
            if (!VERSION.matches(version)) throw ModException("Versão inválida")
            return ModManifest(id, field("name", 60), version, field("author", 60), field("description", 500))
        }
    }
}
