package com.rovr

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import androidx.core.graphics.ColorUtils
import com.rovr.mods.FontApplier
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

private const val MUTED = "#A89A9C"

fun Activity.showQueueSheet(
    tracks: List<LocalTrack>, current: Int, panel: Int?, accent: Int, font: Typeface?, onPick: (Int) -> Unit
) {
    val sheet = BottomSheetDialog(this)
    val density = resources.displayMetrics.density
    fun dp(v: Int) = (v * density).toInt()
    fun filled(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    fun rounded(color: String, radius: Int) = filled(Color.parseColor(color), radius)
    // Sem mod, ficam as cores originais; com mod, as linhas derivam do painel
    val base = panel ?: Color.parseColor("#160B0C")
    val rowColor = panel?.let { ColorUtils.blendARGB(it, Color.WHITE, 0.07f) } ?: Color.parseColor("#221516")
    val playingColor = panel?.let { ColorUtils.blendARGB(it, accent, 0.2f) } ?: Color.parseColor("#3A1B1D")
    fun label(size: Float, color: String, lines: Int = 1) = TextView(this).apply {
        textSize = size
        setTextColor(Color.parseColor(color))
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
    }

    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(base)
            val r = dp(28).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
    }
    root.addView(View(this).apply { background = rounded("#5A4A4C", 2) },
        LinearLayout.LayoutParams(dp(40), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(12)
            bottomMargin = dp(16)
        })
    root.addView(label(20f, "#FFFFFF").apply {
        text = "Fila de reprodução"
        setPadding(dp(24), 0, dp(24), 0)
    })
    root.addView(label(12f, MUTED).apply {
        text = if (tracks.size == 1) "1 música" else "${tracks.size} músicas"
        setPadding(dp(24), dp(4), dp(24), dp(12))
    })

    class Row(
        val box: LinearLayout, val number: TextView, val title: TextView, val info: TextView
    ) : RecyclerView.ViewHolder(box)

    val list = RecyclerView(this)
    list.layoutManager = LinearLayoutManager(this)
    list.adapter = object : RecyclerView.Adapter<Row>() {
        override fun getItemCount() = tracks.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row {
            val number = label(13f, MUTED).apply { gravity = Gravity.CENTER }
            val title = label(14f, "#FFFFFF", 2)
            val info = label(11f, MUTED)
            val texts = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                addView(title)
                addView(info)
            }
            val box = LinearLayout(parent.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(12), dp(12), dp(12))
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply {
                    setMargins(dp(12), dp(3), dp(12), dp(3))
                }
                addView(number, LinearLayout.LayoutParams(dp(40), -2))
                addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            }
            return Row(box, number, title, info)
        }

        override fun onBindViewHolder(row: Row, position: Int) {
            val track = tracks[position]
            val playing = position == current
            row.box.background = filled(if (playing) playingColor else rowColor, 16)
            row.number.text = if (playing) "▶" else "${position + 1}"
            row.number.setTextColor(if (playing) accent else Color.parseColor(MUTED))
            row.title.text = track.title
            row.title.setTextColor(if (playing) accent else Color.WHITE)
            val seconds = track.durationMs / 1000
            val time = "%d:%02d".format(seconds / 60, seconds % 60)
            val artist = track.artist.takeIf { it.isNotBlank() && it != "<unknown>" }
            row.info.text = listOfNotNull(artist, time).joinToString("  •  ")
            row.box.setOnClickListener {
                sheet.dismiss()
                onPick(row.bindingAdapterPosition)
            }
        }
    }
    root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
    FontApplier.apply(root, font)
    FontApplier.watch(list)

    sheet.setContentView(root, ViewGroup.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.75f).toInt()))
    (root.parent as View).setBackgroundColor(Color.TRANSPARENT)
    sheet.behavior.skipCollapsed = true
    sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    if (current in tracks.indices) list.scrollToPosition(current)
    sheet.show()
}
