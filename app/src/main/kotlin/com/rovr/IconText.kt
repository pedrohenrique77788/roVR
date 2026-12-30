package com.rovr

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.SpannableString
import android.text.style.ImageSpan
import android.widget.TextView

private class CenteredIcon(icon: Drawable) : ImageSpan(icon) {
    override fun draw(
        canvas: Canvas, text: CharSequence?, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, paint: Paint
    ) {
        val metrics = paint.fontMetrics
        val center = y + (metrics.ascent + metrics.descent) / 2
        canvas.save()
        canvas.translate(x, center - drawable.bounds.height() / 2f)
        drawable.draw(canvas)
        canvas.restore()
    }
}

/** Mostra o ícone colado ao texto, centralizado na linha. */
fun TextView.setIconText(iconRes: Int, label: String) {
    setIconText(context.getDrawable(iconRes) ?: return, label)
}

/** Mesma coisa com um desenho pronto, como o ícone de um mod. */
fun TextView.setIconText(icon: Drawable, label: String) {
    val size = (24 * resources.displayMetrics.density).toInt()
    icon.setBounds(0, 0, size, size)
    val content = SpannableString("  $label")
    content.setSpan(CenteredIcon(icon), 0, 1, SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE)
    text = content
}
