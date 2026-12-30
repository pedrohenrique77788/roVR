package com.rovr.mods

import android.content.Context
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.SoundPool
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.WeakHashMap

/** Troca a fonte das telas e sabe devolver a original. */
object FontApplier {
    private val originals = WeakHashMap<TextView, Typeface?>()
    private var current: Typeface? = null

    fun apply(root: View, font: Typeface?) {
        current = font
        walk(root)
    }

    /** Itens de lista nascem depois: recebem a fonte quando entram na tela. */
    fun watch(list: RecyclerView) {
        list.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(view: View) = walk(view)
            override fun onChildViewDetachedFromWindow(view: View) {}
        })
    }

    private fun walk(view: View) {
        if (view is TextView) {
            val font = current
            if (font != null) {
                if (!originals.containsKey(view)) originals[view] = view.typeface
                view.setTypeface(font, originals[view]?.style ?: Typeface.NORMAL)
            } else if (originals.containsKey(view)) {
                view.typeface = originals.remove(view)
            }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
    }
}

/** Efeitos curtos de um mod. Não pedem foco de áudio, então a música continua. */
class ModSounds(private val context: Context) {
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    private var loaded: Map<String, Any> = emptyMap()

    fun load(sounds: Map<String, Any>) {
        if (sounds == loaded) return
        release()
        loaded = sounds
        if (sounds.isEmpty()) return
        val created = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build()
        sounds.forEach { (name, file) ->
            if (file is File) ids[name] = created.load(file.path, 1)
        }
        pool = created
    }

    fun play(name: String) {
        val id = ids[name] ?: return
        pool?.play(id, 0.8f, 0.8f, 1, 0, 1f)
    }

    /** Ouve o toque sem tomar o lugar do clique que o botão já tem. */
    fun attach(view: View, name: () -> String) {
        view.setOnTouchListener { v, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_UP && v.isPressed) play(name())
            false
        }
    }

    fun release() {
        pool?.release()
        pool = null
        ids.clear()
        loaded = emptyMap()
    }
}
