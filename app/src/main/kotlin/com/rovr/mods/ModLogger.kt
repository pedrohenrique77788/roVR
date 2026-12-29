package com.rovr.mods

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Log de diagnóstico local. Falhar ao registrar nunca pode derrubar o app. */
class ModLogger(private val file: File) {

    @Synchronized
    fun log(message: String) {
        try {
            file.parentFile?.mkdirs()
            if (file.length() > 64 * 1024) file.writeText(file.readText().takeLast(32 * 1024))
            val time = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date())
            file.appendText("$time  $message\n")
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun read(): String = try {
        if (file.exists()) file.readText() else ""
    } catch (_: Exception) {
        ""
    }
}
