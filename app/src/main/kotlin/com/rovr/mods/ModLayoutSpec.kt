package com.rovr.mods

import org.json.JSONObject

/**
 * Contrato declarativo e seguro para ajustes de layout e comportamento de mods.
 * Não executa código nem infla layouts arbitrários; apenas valida parâmetros conhecidos.
 */
data class ModLayoutSpec(
    val animDurationMs: Long? = null,
    val cornerRadiusDp: Float? = null,
    val listDensity: String? = null,
    val progressStyle: String? = null,
    val swipeToQueue: Boolean? = null
) {
    fun mergeOver(base: ModLayoutSpec): ModLayoutSpec = ModLayoutSpec(
        animDurationMs = animDurationMs ?: base.animDurationMs,
        cornerRadiusDp = cornerRadiusDp ?: base.cornerRadiusDp,
        listDensity = listDensity ?: base.listDensity,
        progressStyle = progressStyle ?: base.progressStyle,
        swipeToQueue = swipeToQueue ?: base.swipeToQueue
    )

    companion object {
        const val FILE = "layout.json"
        private val DENSITIES = setOf("compact", "comfortable", "spacious")
        private val PROGRESS_STYLES = setOf("default", "segmented", "minimal")

        fun parse(text: String): ModLayoutSpec {
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw ModException("layout.json não é um JSON válido", e)
            }

            val animDurationMs = if (json.has("animDurationMs")) {
                val value = json.optLong("animDurationMs", -1L)
                if (value !in 0L..2000L) throw ModException("animDurationMs deve estar entre 0 e 2000")
                value
            } else {
                null
            }

            val cornerRadiusDp = if (json.has("cornerRadiusDp")) {
                val value = json.optDouble("cornerRadiusDp", -1.0)
                if (value.isNaN() || value.isInfinite() || value < 0.0 || value > 48.0)
                    throw ModException("cornerRadiusDp deve estar entre 0 e 48")
                value.toFloat()
            } else {
                null
            }

            val listDensity = if (json.has("listDensity")) {
                val value = (json.opt(jsonKey("listDensity")) as? String)?.trim().orEmpty()
                if (value !in DENSITIES) throw ModException("listDensity inválido: use compact, comfortable ou spacious")
                value
            } else {
                null
            }

            val progressStyle = if (json.has("progressStyle")) {
                val value = (json.opt(jsonKey("progressStyle")) as? String)?.trim().orEmpty()
                if (value !in PROGRESS_STYLES) throw ModException("progressStyle inválido: use default, segmented ou minimal")
                value
            } else {
                null
            }

            val swipeToQueue = if (json.has("swipeToQueue")) {
                val raw = json.opt("swipeToQueue")
                if (raw !is Boolean) throw ModException("swipeToQueue deve ser verdadeiro ou falso")
                raw
            } else {
                null
            }

            return ModLayoutSpec(
                animDurationMs = animDurationMs,
                cornerRadiusDp = cornerRadiusDp,
                listDensity = listDensity,
                progressStyle = progressStyle,
                swipeToQueue = swipeToQueue
            )
        }

        private fun jsonKey(key: String) = key
    }
}
