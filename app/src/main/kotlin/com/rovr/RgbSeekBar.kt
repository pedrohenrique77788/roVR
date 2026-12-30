package com.rovr

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.widget.SeekBar

/** Barra com volume (3D) e cores RGB que correm enquanto a música toca. */
private class RgbBar(
    private val density: Float,
    private val playing: () -> Boolean,
    private val custom: () -> List<Int>
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var phase = 0f
    private var last = 0L
    private val tick = Runnable { invalidateSelf() }

    override fun draw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (playing()) phase = (phase + (now - last).coerceIn(0L, 50L) * 0.06f) % 360f
        last = now

        val half = 4 * density
        val y = bounds.exactCenterY()
        val left = bounds.left.toFloat()
        val right = bounds.right.toFloat()

        // Trilho afundado: escuro em cima, mais claro embaixo
        rect.set(left, y - half, right, y + half)
        paint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
            Color.parseColor("#0A0607"), Color.parseColor("#4A3A3D"), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, half, half, paint)

        val end = left + (right - left) * level / 10000f
        if (end > left) {
            rect.right = end
            val mod = custom()
            paint.shader = if (mod.isEmpty()) {
                val rainbow = IntArray(7) { Color.HSVToColor(floatArrayOf((phase + it * 60f) % 360f, 0.85f, 1f)) }
                LinearGradient(left, 0f, right, 0f, rainbow, null, Shader.TileMode.CLAMP)
            } else {
                // Cores do mod correm como o RGB; repetir a primeira no fim evita emenda
                val loop = (mod + mod.first()).toIntArray()
                val width = right - left
                val start = left + width * phase / 360f
                LinearGradient(start, 0f, start + width, 0f, loop, null, Shader.TileMode.REPEAT)
            }
            canvas.drawRoundRect(rect, half, half, paint)
            // Brilho em cima e sombra embaixo dão o efeito de tubo
            paint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
                intArrayOf(0x99FFFFFF.toInt(), 0x00FFFFFF, 0x77000000), floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, half, half, paint)
        }
        paint.shader = null
        if (playing()) scheduleSelf(tick, now + 33)
    }

    override fun onLevelChange(level: Int): Boolean {
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

fun SeekBar.useRgbStyle(playing: () -> Boolean, modColors: () -> List<Int> = { emptyList() }) {
    val density = resources.displayMetrics.density
    progressTintList = null
    thumbTintList = null
    progressBackgroundTintList = null
    splitTrack = false
    progressDrawable = RgbBar(density, playing, modColors)
    // Bolinha esférica com o ponto de luz no alto à esquerda
    thumb = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        gradientType = GradientDrawable.RADIAL_GRADIENT
        colors = intArrayOf(Color.WHITE, Color.parseColor("#D8D0D2"), Color.parseColor("#6E6164"))
        setGradientCenter(0.35f, 0.3f)
        gradientRadius = 14 * density
        val size = (18 * density).toInt()
        setSize(size, size)
    }
}
