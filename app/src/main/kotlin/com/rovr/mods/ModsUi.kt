package com.rovr.mods

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.Executors

/** Gerenciador de mods (painel "Mods"). Usa só cores originais: um mod não altera esta tela. */
class ModsUi(private val activity: AppCompatActivity, private val onTheme: (ModTheme) -> Unit) {
    private val manager by lazy { ModCrashMonitor.manager(activity) }
    private val handler = Handler(Looper.getMainLooper())
    private val confirm = Runnable { manager.recovery.confirmHealthy() }
    private var sheet: BottomSheetDialog? = null
    private var list: LinearLayout? = null

    // Precisa ser registrado na criação da Activity
    private val picker = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) import(uri)
    }

    private val fontPicker = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFont(uri)
    }

    private fun importFont(uri: Uri) {
        work({
            val name = activity.contentResolver.query(uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "fonte"
            activity.contentResolver.openInputStream(uri)?.use { manager.importFont(it, name) }
                ?: throw ModException("Não foi possível abrir o arquivo")
        }) {
            toast("Fonte aplicada")
            reload()
            render()
        }
    }

    /** Carrega os mods em segundo plano; a interface original aparece sem esperar por eles. */
    fun reload() {
        handler.removeCallbacks(confirm)
        val recovery = manager.recovery
        val custom = recovery.enabledIds().isNotEmpty() || manager.fonts.file.isFile
        if (!recovery.safeMode && custom) recovery.beginBoot(System.currentTimeMillis())
        work({ manager.load() }) { theme ->
            apply(theme)
            val notices = recovery.takeNotices()
            if (notices.isNotEmpty()) MaterialAlertDialogBuilder(activity)
                .setTitle("Segurança dos mods")
                .setMessage(notices.joinToString("\n\n"))
                .setPositiveButton("Ver mods") { _, _ -> show() }
                .setNegativeButton("OK", null)
                .show()
            render()
            handler.postDelayed(confirm, ModCrashMonitor.HEALTHY_AFTER_MS)
        }
    }

    fun onStop() = manager.recovery.leftCleanly()

    private fun apply(theme: ModTheme) {
        try {
            onTheme(theme)
        } catch (e: Exception) {
            manager.logger.log("Erro ao aplicar tema: $e")
            manager.recovery.enabledIds().forEach { manager.recovery.reportFailure(it, "Falha ao aplicar na tela") }
            onTheme(ModTheme())
        }
    }

    private fun <T> work(task: () -> T, done: (T) -> Unit) {
        worker.execute {
            val result = runCatching(task)
            handler.post {
                if (activity.isDestroyed || activity.isFinishing) return@post
                result.onSuccess(done).onFailure {
                    manager.logger.log("Erro: $it")
                    toast(if (it is ModException) it.message.orEmpty() else "Não foi possível concluir a operação")
                }
            }
        }
    }

    private fun import(uri: Uri) {
        toast("Importando mod…")
        work({
            activity.contentResolver.openInputStream(uri)?.use { manager.install(it) }
                ?: throw ModException("Não foi possível abrir o arquivo")
        }) {
            toast("\"${it.name}\" instalado. Toque em Ativar para usar.")
            render()
        }
    }

    fun show() {
        val dialog = BottomSheetDialog(activity)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(24))
        }
        val scroll = ScrollView(activity).apply {
            addView(content)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#160B0C"))
                val r = dp(28).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        sheet = dialog
        list = content
        render()
        dialog.setContentView(scroll)
        (scroll.parent as View).setBackgroundColor(Color.TRANSPARENT)
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        dialog.setOnDismissListener {
            sheet = null
            list = null
        }
        dialog.show()
    }

    private fun render() {
        val box = list ?: return
        box.removeAllViews()
        box.addView(text("Mods", 18f, Color.WHITE).apply { typeface = Typeface.DEFAULT_BOLD })

        if (manager.recovery.safeMode) {
            box.addView(text("Modo de segurança: nenhum mod ou fonte importada está sendo carregado. Desative ou desinstale o mod com defeito antes de sair.", 13f, RED))
            box.addView(button("Sair do modo de segurança") {
                manager.recovery.exitSafeMode()
                reload()
                render()
            }, row())
        }
        box.addView(button("+ Importar mod (ZIP)") {
            picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        }, row())

        val mods = manager.list()
        if (mods.isEmpty()) box.addView(text("Nenhum mod instalado.", 13f, GRAY))
        mods.forEach { box.addView(card(it), row()) }

        box.addView(text("Fonte do texto", 16f, Color.WHITE).apply { typeface = Typeface.DEFAULT_BOLD }, row())
        val font = manager.fonts.name
        box.addView(text(if (font == null) "Usando a fonte original ou a de um mod ativo." else "Fonte importada: $font", 13f, GRAY))
        box.addView(button("+ Importar fonte (TTF)") {
            fontPicker.launch(arrayOf("font/ttf", "font/sfnt", "application/x-font-ttf", "application/octet-stream"))
        }, row())
        if (font != null) box.addView(button("Remover fonte importada") {
            work({ manager.fonts.remove() }) {
                reload()
                render()
            }
        }, row())

        box.addView(button("Ver diagnóstico") {
            MaterialAlertDialogBuilder(activity).setTitle("Diagnóstico dos mods")
                .setMessage(manager.logger.read().takeLast(6000).ifEmpty { "Nenhum registro." })
                .setPositiveButton("Fechar", null).show()
        }, row())
    }

    private fun card(mod: InstalledMod): View {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded("#2A1A1C")
        }
        val info = mod.manifest
        card.addView(text(info?.name ?: mod.id, 15f, Color.WHITE))
        if (info != null) {
            card.addView(text("v${info.version} • ${info.author}", 12f, GRAY))
            card.addView(text(info.description, 13f, GRAY))
        } else card.addView(text("Manifesto corrompido. Desinstale este mod.", 13f, RED))

        val reason = mod.disabledReason
        val status = when {
            reason != null -> "Desativado por segurança: $reason"
            mod.enabled && manager.recovery.safeMode -> "Ativado (parado pelo modo de segurança)"
            mod.enabled -> "Ativado"
            else -> "Desativado"
        }
        card.addView(text(status, 12f, if (reason != null) RED else Color.WHITE))

        val actions = LinearLayout(activity)
        if (info != null) actions.addView(button(if (mod.enabled) "Desativar" else "Ativar") {
            manager.setEnabled(mod.id, !mod.enabled)
            reload()
            render()
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(8) })
        actions.addView(button("Desinstalar") {
            MaterialAlertDialogBuilder(activity).setTitle("Desinstalar “${info?.name ?: mod.id}”?")
                .setMessage("Só os arquivos deste mod serão apagados.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Desinstalar") { _, _ ->
                    work({ manager.uninstall(mod.id) }) {
                        render()
                        reload()
                    }
                }.show()
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        card.addView(actions, row())
        return card
    }

    private fun text(value: String, size: Float, color: Int) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color)
        setPadding(0, dp(2), 0, dp(2))
    }

    private fun button(value: String, action: () -> Unit) = text(value, 14f, Color.WHITE).apply {
        gravity = Gravity.CENTER
        minHeight = dp(44)
        background = rounded("#3A2427")
        setOnClickListener { action() }
    }

    private fun rounded(color: String) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = dp(16).toFloat()
    }

    private fun row() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val RED = 0xFFE8736A.toInt()
        const val GRAY = 0xFFA89A9C.toInt()

        // Uma fila só: instalar, carregar e remover nunca se atropelam
        val worker = Executors.newSingleThreadExecutor()
    }
}

/** Imagem de fundo de um mod, cortada no centro sem distorcer. */
class CenterCropDrawable(private val bitmap: Bitmap) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun draw(canvas: Canvas) {
        val scale = maxOf(bounds.width().toFloat() / bitmap.width, bounds.height().toFloat() / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        val x = bounds.exactCenterX() - w / 2
        val y = bounds.exactCenterY() - h / 2
        canvas.save()
        canvas.clipRect(bounds)
        canvas.drawBitmap(bitmap, null, RectF(x, y, x + w, y + h), paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
