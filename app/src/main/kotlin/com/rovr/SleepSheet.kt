package com.rovr

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import androidx.core.graphics.ColorUtils
import com.rovr.mods.FontApplier
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog

/** Painel do timer: nada muda até o usuário tocar numa opção. 0 = desligar. */
fun Activity.showSleepSheet(
    selected: Int, panel: Int?, accent: Int, font: Typeface?, onPick: (Int) -> Unit
) {
    val sheet = BottomSheetDialog(this)
    val density = resources.displayMetrics.density
    fun dp(v: Int) = (v * density).toInt()
    val base = panel ?: Color.parseColor("#160B0C")
    // Sem mod, ficam as cores originais; com mod, os botões são o painel um pouco mais claro
    val button = panel?.let { ColorUtils.blendARGB(it, Color.WHITE, 0.1f) } ?: Color.parseColor("#2A1A1C")
    val highlight = if (accent == 0xFFE8736A.toInt()) Color.parseColor("#C62828") else accent

    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(20), dp(20), dp(24))
        background = GradientDrawable().apply {
            setColor(base)
            val r = dp(28).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
    }
    root.addView(TextView(this).apply {
        text = "Pausar a música em"
        textSize = 18f
        setTextColor(Color.WHITE)
        setPadding(dp(4), 0, 0, dp(12))
    })

    fun option(label: String, minutes: Int) = TextView(this).apply {
        val active = minutes == selected && minutes > 0
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(if (active) highlight else button)
            cornerRadius = dp(16).toFloat()
        }
        setOnClickListener {
            sheet.dismiss()
            onPick(minutes)
        }
    }

    val row = LinearLayout(this)
    listOf(15, 30, 45, 60).forEach { minutes ->
        row.addView(option("$minutes\nmin", minutes), LinearLayout.LayoutParams(0, dp(64), 1f).apply {
            setMargins(dp(4), 0, dp(4), 0)
        })
    }
    root.addView(row)
    root.addView(option("Desligar timer", 0), LinearLayout.LayoutParams(-1, dp(52)).apply {
        setMargins(dp(4), dp(12), dp(4), 0)
    })

    FontApplier.apply(root, font)
    sheet.setContentView(root)
    (root.parent as View).setBackgroundColor(Color.TRANSPARENT)
    sheet.show()
}
