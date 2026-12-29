package com.rovr.mods

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Como o processo anterior terminou, segundo o Android. */
enum class LastExit { CRASH, BENIGN, UNKNOWN }

/**
 * Guarda, em disco, quais mods estão ativos e o que aconteceu nas últimas inicializações.
 * Não depende de nada dentro dos mods, então funciona mesmo com um mod defeituoso.
 */
class ModRecoveryManager(private val file: File, private val logger: ModLogger) {
    private val enabled = LinkedHashSet<String>()
    private val disabled = LinkedHashMap<String, String>() // id -> motivo (segurança)
    private val strikes = HashMap<String, Int>()
    private val notices = mutableListOf<String>()
    private var pending = false // há uma inicialização ainda não confirmada
    private var startedAt = 0L
    private var loading: String? = null
    private var crashSeen = false
    private var failedBoots = 0

    var safeMode = false
        private set

    init {
        load()
    }

    @Synchronized fun enabledIds(): List<String> = enabled.toList()
    @Synchronized fun isEnabled(id: String) = id in enabled
    @Synchronized fun disabledReason(id: String): String? = disabled[id]
    @Synchronized fun bootStartedAt() = startedAt

    @Synchronized
    fun setEnabled(id: String, on: Boolean) {
        if (on) {
            enabled.add(id)
            disabled.remove(id)
        } else {
            enabled.remove(id)
        }
        strikes.remove(id)
        save()
    }

    @Synchronized
    fun forget(id: String) {
        enabled.remove(id)
        disabled.remove(id)
        strikes.remove(id)
        if (loading == id) loading = null
        save()
    }

    /** Chamado uma vez por processo, antes de carregar qualquer mod. */
    @Synchronized
    fun onProcessStart(exit: LastExit) {
        val interrupted = pending || loading != null
        val crashed = crashSeen || exit == LastExit.CRASH
        // Fechado pelo usuário ou pelo sistema não é culpa de mod
        if (interrupted && (crashSeen || exit != LastExit.BENIGN)) {
            val suspect = loading
            if (suspect != null) {
                val count = (strikes[suspect] ?: 0) + 1
                strikes[suspect] = count
                // Sem prova de erro, exige duas interrupções seguidas no mesmo mod
                if (crashed || count >= 2) disable(suspect, "O app fechou enquanto este mod carregava")
            }
            if (crashed) {
                failedBoots++
                logger.log("Inicialização com mods falhou ($failedBoots seguida(s))")
                if (failedBoots >= 2 && !safeMode) {
                    safeMode = true
                    notices.add("Modo de segurança ativado: nenhum mod será carregado.")
                    logger.log("Modo de segurança ativado")
                }
            }
        }
        pending = false
        loading = null
        crashSeen = false
        save()
    }

    @Synchronized
    fun beginBoot(now: Long) {
        pending = true
        startedAt = now
        save()
    }

    /** O app ficou de pé por um tempo com os mods aplicados. */
    @Synchronized
    fun confirmHealthy() {
        if (!pending) return
        pending = false
        failedBoots = 0
        save()
    }

    /** A tela saiu normalmente: não houve queda, mas também não prova estabilidade. */
    @Synchronized
    fun leftCleanly() {
        if (!pending || loading != null) return
        pending = false
        save()
    }

    /** Chamado pelo capturador de exceções, antes de o processo morrer. */
    @Synchronized
    fun recordCrash() {
        if (!pending && loading == null) return
        crashSeen = true
        save()
    }

    @Synchronized
    fun beginLoad(id: String) {
        loading = id
        save()
    }

    @Synchronized
    fun endLoad(success: Boolean) {
        if (success) loading?.let { strikes.remove(it) }
        loading = null
        save()
    }

    /** Falha com culpado conhecido: desativa só esse mod. */
    @Synchronized
    fun reportFailure(id: String, reason: String) {
        disable(id, reason)
        save()
    }

    @Synchronized
    fun exitSafeMode() {
        safeMode = false
        failedBoots = 0
        save()
    }

    @Synchronized
    fun takeNotices(): List<String> {
        val result = notices.toList()
        if (result.isNotEmpty()) {
            notices.clear()
            save()
        }
        return result
    }

    private fun disable(id: String, reason: String) {
        enabled.remove(id)
        disabled[id] = reason
        strikes.remove(id)
        notices.add("O mod \"$id\" foi desativado por segurança.")
        logger.log("Mod $id desativado: $reason")
    }

    private fun load() {
        if (!file.exists()) return
        try {
            val json = JSONObject(file.readText())
            val list = json.getJSONArray("enabled")
            for (i in 0 until list.length()) enabled.add(list.getString(i))
            json.getJSONObject("disabled").let { map -> map.keys().forEach { disabled[it] = map.getString(it) } }
            json.getJSONObject("strikes").let { map -> map.keys().forEach { strikes[it] = map.getInt(it) } }
            val messages = json.getJSONArray("notices")
            for (i in 0 until messages.length()) notices.add(messages.getString(i))
            pending = json.getBoolean("pending")
            startedAt = json.getLong("startedAt")
            loading = json.optString("loading").ifEmpty { null }
            crashSeen = json.getBoolean("crashSeen")
            failedBoots = json.getInt("failedBoots")
            safeMode = json.getBoolean("safeMode")
        } catch (e: Exception) {
            // Registro ilegível: o estado seguro é não ativar nada
            enabled.clear()
            logger.log("Estado dos mods corrompido; todos ficaram desativados")
        }
    }

    private fun save() {
        try {
            val json = JSONObject()
                .put("enabled", JSONArray(enabled.toList()))
                .put("disabled", JSONObject().also { o -> disabled.forEach { o.put(it.key, it.value) } })
                .put("strikes", JSONObject().also { o -> strikes.forEach { o.put(it.key, it.value) } })
                .put("notices", JSONArray(notices.toList()))
                .put("pending", pending)
                .put("startedAt", startedAt)
                .put("loading", loading ?: "")
                .put("crashSeen", crashSeen)
                .put("failedBoots", failedBoots)
                .put("safeMode", safeMode)
            // Grava ao lado e troca: uma queda no meio não deixa o registro pela metade
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(json.toString())
            if (!temp.renameTo(file)) {
                file.writeText(json.toString())
                temp.delete()
            }
        } catch (e: Exception) {
            logger.log("Falha ao salvar o estado dos mods: ${e.message}")
        }
    }
}
