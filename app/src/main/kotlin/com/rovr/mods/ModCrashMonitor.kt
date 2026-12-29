package com.rovr.mods

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import java.io.File

/** Liga o ModManager ao Android: uma instância por processo, captura de quedas e motivo da saída. */
object ModCrashMonitor {
    /** Tempo de pé, com os mods aplicados, para a inicialização ser considerada saudável. */
    const val HEALTHY_AFTER_MS = 5000L

    private var manager: ModManager? = null

    @Synchronized
    fun manager(context: Context): ModManager {
        manager?.let { return it }
        val app = context.applicationContext
        val created = ModManager(File(app.filesDir, "mods"), ::decodeImage)
        created.recovery.onProcessStart(lastExit(app, created.recovery.bootStartedAt()))
        created.storage.clearStaging()

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                created.recovery.recordCrash()
                created.logger.log("Queda do app: ${error.javaClass.name}: ${error.message}")
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
        manager = created
        return created
    }

    // Android 11+ informa por que o processo anterior morreu (inclui ANR e queda nativa)
    private fun lastExit(context: Context, since: Long): LastExit {
        if (Build.VERSION.SDK_INT < 30) return LastExit.UNKNOWN
        return try {
            val info = context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()
            if (info == null || info.timestamp < since) LastExit.UNKNOWN
            else when (info.reason) {
                ApplicationExitInfo.REASON_CRASH,
                ApplicationExitInfo.REASON_CRASH_NATIVE,
                ApplicationExitInfo.REASON_ANR -> LastExit.CRASH
                ApplicationExitInfo.REASON_EXIT_SELF,
                ApplicationExitInfo.REASON_LOW_MEMORY,
                ApplicationExitInfo.REASON_USER_REQUESTED,
                ApplicationExitInfo.REASON_USER_STOPPED,
                ApplicationExitInfo.REASON_PERMISSION_CHANGE -> LastExit.BENIGN
                else -> LastExit.UNKNOWN
            }
        } catch (_: Exception) {
            LastExit.UNKNOWN
        }
    }

    private fun decodeImage(file: File): Any {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        val largest = maxOf(options.outWidth, options.outHeight)
        if (largest <= 0) throw ModException("Imagem ilegível")
        if (largest > 4096) throw ModException("Imagem maior que 4096 px")
        options.inSampleSize = if (largest > 1920) 2 else 1
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(file.path, options) ?: throw ModException("Imagem ilegível")
    }
}
