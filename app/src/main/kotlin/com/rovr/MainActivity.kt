package com.rovr

import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import android.widget.EditText
import android.widget.ImageView
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.OnBackPressedCallback
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.snackbar.Snackbar
import com.rovr.mods.CenterCropDrawable
import com.rovr.mods.FontApplier
import com.rovr.mods.ModSounds
import com.rovr.mods.ModTheme
import com.rovr.mods.ModsUi
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

data class LocalTrack(
    val id: String,
    val title: String,
    val filePath: String,
    val durationMs: Long,
    var favorite: Boolean = false,
    var artist: String = "",
    var album: String = "",
    var genre: String = "",
    var playCount: Int = 0,
    var lastPlayed: Long = 0L,
    var isVideo: Boolean = false
)

private fun fillMetadata(t: LocalTrack) {
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(t.filePath)
        t.artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: ""
        t.album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: ""
        t.genre = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE) ?: ""
        t.isVideo = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
    } catch (_: Exception) {
    } finally {
        try { r.release() } catch (_: Exception) {}
    }
    if (t.artist.isBlank()) t.artist = "Artista desconhecido"
}

class MainActivity : AppCompatActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var currentTrackTitle: TextView
    private lateinit var currentTimeText: TextView
    private lateinit var totalTimeText: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var btnPlayPause: MaterialButton
    private lateinit var btnPrev: MaterialButton
    private lateinit var btnNext: MaterialButton
    private lateinit var fab: MaterialButton
    private lateinit var btnLike: ImageView
    private fun pop(view: View) {
        view.animate().cancel()
        view.scaleX = 0.6f
        view.scaleY = 0.6f
        view.animate().scaleX(1f).scaleY(1f).setDuration(350)
            .setInterpolator(android.view.animation.OvershootInterpolator(4f)).start()
    }
    private lateinit var btnShuffle: TextView
    private lateinit var btnRepeat: TextView
    private lateinit var btnSleep: TextView

    private val visible = mutableListOf<LocalTrack>()
    private var query = ""
    private var shuffle = false
    private var repeatMode = 0 // 0 = desligado, 1 = todas, 2 = uma
    private var sleepMinutes = 0
    private val sleepRunnable: Runnable = object : Runnable {
        override fun run() {
            mediaPlayer?.let { if (it.isPlaying) it.pause() }
            btnPlayPause.text = "▶︎"
            sleepMinutes = 0
            sleepLabel()
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    // Sem mod de tema, o destaque é sempre o coral original
    private var modTheme = ModTheme()
    private val modsUi = ModsUi(this) { applyModTheme(it) }
    private var originalTints: List<android.content.res.ColorStateList?>? = null
    private val red get() = modTheme.accent ?: 0xFFE8736A.toInt() // coral dessaturado

    private fun applyModTheme(theme: ModTheme) {
        modTheme = theme
        val buttons = listOf(fab, btnPlayPause)
        val original = originalTints ?: buttons.map { it.backgroundTintList }.also { originalTints = it }
        buttons.forEachIndexed { i, button ->
            button.backgroundTintList = theme.accent?.let { android.content.res.ColorStateList.valueOf(it) } ?: original[i]
        }
        findViewById<androidx.swiperefreshlayout.widget.SwipeRefreshLayout>(R.id.swipe).setColorSchemeColors(red)
        sounds.load(theme.sounds)
        seekBar.invalidate()
        findViewById<androidx.swiperefreshlayout.widget.SwipeRefreshLayout>(R.id.swipe)
            .setProgressBackgroundColorSchemeColor(theme.panel ?: 0xFF1C1416.toInt())
        applyModIcons()
        refresh()
    }

    private val sounds by lazy { ModSounds(applicationContext) }

    // Ícone do mod, se houver; senão o original
    private fun icon(name: String, fallback: Int): android.graphics.drawable.Drawable =
        (modTheme.icons[name] as? Bitmap)?.let { android.graphics.drawable.BitmapDrawable(resources, it) }
            ?: getDrawable(fallback)!!

    private fun applyModIcons() {
        listOf(
            Triple(R.id.btnHome, "home", R.drawable.ic_home),
            Triple(R.id.btnSearch, "search", R.drawable.ic_search_music),
            Triple(R.id.btnLibrary, "library", R.drawable.ic_library),
            Triple(R.id.btnFavorites, "favorites", R.drawable.ic_heart),
            Triple(R.id.btnPrev, "prev", R.drawable.ic_prev),
            Triple(R.id.btnNext, "next", R.drawable.ic_next)
        ).forEach { (id, name, res) -> findViewById<MaterialButton>(id).icon = icon(name, res) }
        btnShuffle.setCompoundDrawablesWithIntrinsicBounds(null, icon("shuffle", R.drawable.ic_shuffle), null, null)
        btnRepeat.setCompoundDrawablesWithIntrinsicBounds(null, icon("repeat", R.drawable.ic_repeat), null, null)
        findViewById<TextView>(R.id.btnQueue).setIconText(icon("queue", R.drawable.ic_queue), "Fila")
        sleepLabel()
        updatePlayIcons()
    }

    private fun sleepLabel() {
        val on = sleepMinutes > 0
        btnSleep.setIconText(icon("timer", if (on) R.drawable.ic_timer_on else R.drawable.ic_timer_off),
            if (on) "Pausar em $sleepMinutes min" else "Timer: desligado")
    }

    private fun updatePlayIcons() {
        val playing = btnPlayPause.text.toString().startsWith("⏸")
        val name = if (playing) "pause" else "play"
        val res = if (playing) R.drawable.ic_pause else R.drawable.ic_play
        findViewById<ImageView>(R.id.miniPlay).setImageDrawable(icon(name, res))
        btnPlayPause.icon = icon(name, res)
    }

    private fun setupModSounds() {
        val playName = { if (mediaPlayer?.isPlaying == true) "pause" else "play" }
        sounds.attach(btnPlayPause, playName)
        sounds.attach(findViewById(R.id.miniPlay), playName)
        sounds.attach(btnNext) { "next" }
        sounds.attach(btnPrev) { "prev" }
        sounds.attach(btnLike) { "like" }
        sounds.attach(findViewById(R.id.miniLike)) { "like" }
        listOf(R.id.btnHome, R.id.btnSearch, R.id.btnLibrary, R.id.btnFavorites)
            .forEach { id -> sounds.attach(findViewById(id)) { "tap" } }
    }

    private val gray = 0xFFA89A9C.toInt()
    private var mode = "home" // home, library, fav, recent, top
    private var genre = ""

    private fun refresh() {
        val played = tracks.filter { it.playCount > 0 }.sortedByDescending { it.playCount }
        val filtering = query.isNotEmpty() || genre.isNotEmpty()
        val base = when (mode) {
            "cat" -> openCategory?.let { songsOf(it) } ?: emptyList()
            "fav" -> tracks.filter { it.favorite }
            "artist" -> tracks.filter { it.artist == openArtist }
            "top" -> played
            "home" -> if (filtering) tracks else emptyList()
            else -> tracks
        }
        visible.clear()
        visible.addAll(base.filter { t ->
            (genre.isEmpty() || t.genre.equals(genre, true)) &&
                listOf(t.title, t.artist, t.album).any { it.contains(query, ignoreCase = true) }
        })
        adapter.notifyDataSetChanged()
        val favorite = tracks.getOrNull(currentIndex)?.favorite == true
        val heartTint = modTheme.heart?.takeIf { favorite }?.let { android.content.res.ColorStateList.valueOf(it) }
        listOf(btnLike, findViewById<ImageView>(R.id.miniLike)).forEach {
            it.setImageDrawable(if (favorite) icon("heart_filled", R.drawable.ic_heart_red)
                else icon("heart", R.drawable.ic_heart_outline))
            it.imageTintList = heartTint
        }
        tint(btnShuffle, shuffle)
        tint(btnRepeat, repeatMode > 0)
        btnRepeat.text = if (repeatMode == 2) "1" else ""
        syncMediaSoon()
        updateEmptyState()
        renderHome(played)
        if (tracks.isEmpty()) {
            findViewById<View>(R.id.miniBar).visibility = View.GONE
            findViewById<View>(R.id.playerCard).visibility = View.GONE
        }
        FontApplier.apply(findViewById(R.id.main), modTheme.font as? android.graphics.Typeface)
    }

    private fun tint(view: TextView, active: Boolean) {
        view.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(if (active) red else 0xFFFFFFFF.toInt())
        view.setTextColor(red)
        view.isSelected = active
    }

    private fun renderHome(played: List<LocalTrack>) {
        val home = mode == "home" && query.isEmpty() && genre.isEmpty()
        findViewById<View>(R.id.highlights).visibility = if (home && tracks.isNotEmpty()) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.sectionTitle).text = when {
            query.isNotEmpty() -> "Resultados"
            mode == "search" -> "Buscar"
            mode == "cat" -> openCategory?.name ?: "Categoria"
            mode == "fav" -> "Favoritas"
            mode == "recent" -> "Adicionadas recentemente"
            mode == "top" -> "Mais reproduzidas"
            mode == "library" -> "Sua biblioteca"
            genre.isNotEmpty() -> genre
            mode == "artist" -> openArtist
            else -> ""
        }
        // Na tela inicial cada seção tem o próprio título
        findViewById<View>(R.id.sectionTitle).visibility = if (home) View.GONE else View.VISIBLE
        findViewById<View>(R.id.listTitle).visibility = View.GONE
        findViewById<View>(R.id.searchBar).visibility = if (mode == "search") View.INVISIBLE else View.VISIBLE

        listOf(R.id.btnHome to "home", R.id.btnSearch to "search", R.id.btnLibrary to "library", R.id.btnFavorites to "fav").forEach { (id, m) ->
            val color = android.content.res.ColorStateList.valueOf(if (mode == m) red else gray)
            findViewById<MaterialButton>(id).apply { setTextColor(color); iconTint = color }
        }

        findViewById<View>(R.id.searchInput).visibility = if (mode == "search") View.VISIBLE else View.GONE

        renderShortcuts()
        if (home && tracks.isNotEmpty()) renderCategories()
        applyCoverTint()
    }

    private var openArtist = ""

    // Parte de cima: atalhos e as 6 últimas, pra achar rápido
    private fun renderShortcuts() {
        val box = findViewById<android.widget.LinearLayout>(R.id.rails)
        box.removeAllViews()
        if (tracks.isEmpty()) return

        val chips = android.widget.LinearLayout(this).apply { setPadding(dp(16), dp(4), dp(8), 0) }
        listOf<Pair<String, () -> Unit>>(
            "Todas" to { mode = "library"; refresh() },
            "Favoritas" to { mode = "fav"; refresh() },
            "Artistas" to { pickArtist() }
        ).forEach { (name, action) ->
            chips.addView(label(name, 13f, 0xFFFFFFFF.toInt()).apply {
                gravity = android.view.Gravity.CENTER
                setBackgroundResource(R.drawable.bg_card)
                setOnClickListener { action() }
            }, android.widget.LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(8) })
        }
        box.addView(chips)

        box.addView(sectionHeader("Recentes"))
        tracks.sortedByDescending { it.lastPlayed }.take(6).chunked(2).forEach { pair ->
            val line = android.widget.LinearLayout(this).apply { setPadding(dp(16), 0, dp(8), 0) }
            pair.forEach { line.addView(recentCell(it), android.widget.LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                setMargins(0, 0, dp(8), dp(8))
            }) }
            if (pair.size == 1) line.addView(View(this), android.widget.LinearLayout.LayoutParams(0, 1, 1f).apply { marginEnd = dp(8) })
            box.addView(line)
        }
    }

    private fun recentCell(t: LocalTrack): View {
        val cell = android.widget.LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            clipToOutline = true
            setOnClickListener { playTrackAt(tracks.indexOf(t)) }
        }
        val image = ImageView(this)
        showCover(image, t.filePath)
        cell.addView(image, dp(48), dp(48))
        cell.addView(label(cleanTitle(t), 12f, 0xFFFFFFFF.toInt()).apply {
            maxLines = 2
            setPadding(dp(8), 0, dp(6), 0)
        }, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        return cell
    }

    private fun pickArtist() {
        val names = tracks.map { it.artist }.distinct().sortedBy { it.lowercase() }
        dialog().setTitle("Artistas").setItems(names.toTypedArray()) { _, i ->
            openArtist = names[i]
            mode = "artist"
            refresh()
        }.show()
    }

    private fun sectionHeader(value: String) = label(value, 15f, 0xFFFFFFFF.toInt()).apply {
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(dp(16), dp(18), dp(16), dp(8))
    }

    // Limpa só o que aparece na tela; o título salvo não muda
    private fun cleanTitle(t: LocalTrack): String {
        var s = t.title.replace('_', ' ')
        s = s.replace(Regex("[\\[(][^\\])]*\\b(official|oficial|lyrics?|video|audio|hd|4k)\\b[^\\])]*[\\])]", RegexOption.IGNORE_CASE), "")
        if (s.startsWith("${t.artist} - ", ignoreCase = true)) s = s.substring(t.artist.length + 3)
        return s.replace(Regex("\\s+"), " ").trim().ifEmpty { t.title }
    }

    // Degradê sutil no topo, puxado da capa atual (ou da última ouvida)
    private fun applyCoverTint() {
        val base = modTheme.background ?: 0xFF121212.toInt()
        val track = tracks.getOrNull(currentIndex) ?: tracks.maxByOrNull { it.lastPlayed }
        var top = base
        track?.let { covers[it.filePath] }?.let { cover ->
            val tiny = Bitmap.createScaledBitmap(cover, 16, 16, true)
            var r = 0f; var g = 0f; var b = 0f; var total = 0f
            val hsv = FloatArray(3)
            for (x in 0 until 16) for (y in 0 until 16) {
                val p = tiny.getPixel(x, y)
                android.graphics.Color.colorToHSV(p, hsv)
                val weight = 0.05f + hsv[1] * hsv[2]
                r += android.graphics.Color.red(p) * weight
                g += android.graphics.Color.green(p) * weight
                b += android.graphics.Color.blue(p) * weight
                total += weight
            }
            val average = android.graphics.Color.rgb((r / total).toInt(), (g / total).toInt(), (b / total).toInt())
            top = androidx.core.graphics.ColorUtils.blendARGB(base, average, 0.35f)
        }
        val image = modTheme.image as? Bitmap
        listOf(R.id.main, R.id.playerCard).forEach { id ->
            val gradient = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, base, base))
            findViewById<View>(id).background = if (image == null) gradient else {
                gradient.alpha = 200 // escurece a imagem do mod para o texto continuar legível
                android.graphics.drawable.LayerDrawable(arrayOf(CenterCropDrawable(image), gradient))
            }
        }
    }

    private class Category(var name: String, val ids: MutableList<String>)
    private val categories by lazy { loadCategories() }
    private var openCategory: Category? = null

    private fun categoryPrefs() = getSharedPreferences("rovr_categories", MODE_PRIVATE)

    private fun loadCategories(): MutableList<Category> {
        // Na primeira vez já existe uma categoria de teste
        val first = """[{"name":"Músicas salvas","ids":[]}]"""
        val json = org.json.JSONArray(categoryPrefs().getString("list", first))
        return MutableList(json.length()) { i ->
            val item = json.getJSONObject(i)
            val ids = item.getJSONArray("ids")
            Category(item.getString("name"), MutableList(ids.length()) { ids.getString(it) })
        }
    }

    private fun saveCategories() {
        val json = org.json.JSONArray()
        categories.forEach { json.put(org.json.JSONObject().put("name", it.name).put("ids", org.json.JSONArray(it.ids))) }
        categoryPrefs().edit().putString("list", json.toString()).apply()
        refresh()
    }

    private fun songsOf(c: Category) = c.ids.mapNotNull { id -> tracks.firstOrNull { it.id.toString() == id } }

    private fun dialog() = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)

    private fun askName(current: String, onName: (String) -> Unit) {
        val input = EditText(this).apply { setText(current); hint = "Ex.: Salvas do TikTok"; maxLines = 1; inputType = 1 }
        dialog().setTitle("Nome da categoria").setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) onName(name)
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun pickSongs(c: Category) {
        val all = tracks.toList()
        val checked = BooleanArray(all.size) { all[it].id.toString() in c.ids }
        dialog().setTitle(c.name)
            .setMultiChoiceItems(all.map { it.title }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Salvar") { _, _ ->
                val chosen = all.indices.filter { checked[it] }.map { all[it].id.toString() }
                val kept = c.ids.filter { it in chosen }
                val added = chosen.filter { it !in c.ids }
                c.ids.clear()
                c.ids.addAll(added + kept)
                saveCategories()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun categoryMenu(c: Category) {
        dialog().setTitle(c.name).setItems(arrayOf("Adicionar ou tirar músicas", "Ver todas", "Renomear", "Excluir categoria")) { _, i ->
            when (i) {
                0 -> pickSongs(c)
                1 -> { openCategory = c; mode = "cat"; refresh() }
                2 -> askName(c.name) { c.name = it; saveCategories() }
                else -> dialog().setTitle("Excluir “${c.name}”?").setMessage("As músicas continuam na biblioteca.")
                    .setPositiveButton("Excluir") { _, _ -> categories.remove(c); saveCategories() }
                    .setNegativeButton("Cancelar", null).show()
            }
        }.show()
    }

    private fun songMenu(t: LocalTrack, from: Category) {
        val others = categories.filter { it !== from }
        val options = listOf("Remover desta categoria") + others.map { "Adicionar a ${it.name}" }
        dialog().setTitle(t.title).setItems(options.toTypedArray()) { _, i ->
            if (i == 0) from.ids.remove(t.id.toString())
            else others[i - 1].ids.let { if (t.id.toString() !in it) it.add(0, t.id.toString()) }
            saveCategories()
        }.show()
    }

    private fun label(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        gravity = android.view.Gravity.CENTER_VERTICAL
    }

    // Cada mix é uma linha: toca para abrir, ⋮ para editar. Depois vem a descoberta
    private fun renderCategories() {
        val section = findViewById<android.widget.LinearLayout>(R.id.catSection)
        section.removeAllViews()
        section.addView(sectionHeader("Mixes locais"))
        categories.forEach { c ->
            val songs = songsOf(c)
            val count = if (songs.size == 1) "1 música" else "${songs.size} músicas"
            section.addView(listRow(songs.firstOrNull(), c.name, count,
                { if (songs.isEmpty()) pickSongs(c) else { openCategory = c; mode = "cat"; refresh() } },
                { categoryMenu(c) }), -1, dp(56))
        }
        section.addView(label("+ Nova categoria", 13f, red).apply {
            setPadding(dp(16), 0, dp(16), 0)
            setOnClickListener {
                askName("") { name ->
                    val c = Category(name, mutableListOf())
                    categories.add(c)
                    saveCategories()
                    pickSongs(c)
                }
            }
        }, -1, dp(44))

        val day = System.currentTimeMillis().let { (it + java.util.TimeZone.getDefault().getOffset(it)) / 86_400_000L }
        section.addView(sectionHeader("Para você hoje"))
        tracks.shuffled(java.util.Random(day)).take(5).forEach { t ->
            section.addView(listRow(t, cleanTitle(t), t.artist, { playTrackAt(tracks.indexOf(t)) }), -1, dp(56))
        }
    }

    private fun listRow(t: LocalTrack?, title: String, sub: String, action: () -> Unit, more: (() -> Unit)? = null): View {
        val line = android.widget.LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(8), 0)
            setOnClickListener { action() }
        }
        val image = ImageView(this)
        if (t != null) showCover(image, t.filePath) else {
            image.scaleType = ImageView.ScaleType.CENTER
            image.setBackgroundResource(R.drawable.bg_card)
            image.clipToOutline = true
            image.setImageResource(R.drawable.ic_music)
        }
        line.addView(image, dp(44), dp(44))
        val texts = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        texts.addView(label(title, 14f, 0xFFFFFFFF.toInt()))
        texts.addView(label(sub, 12f, gray))
        line.addView(texts, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        if (more != null) line.addView(label("⋮", 20f, 0xFFFFFFFF.toInt()).apply {
            gravity = android.view.Gravity.CENTER
            contentDescription = "Opções"
            setOnClickListener { more() }
        }, dp(44), dp(44))
        return line
    }

    private fun addCard(row: android.widget.LinearLayout, size: Int, title: String, sub: String, t: LocalTrack, action: () -> Unit) {
        val card = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(6), 0, dp(6), 0)
            setOnClickListener { action() }
        }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        showCover(image, t.filePath)
        card.addView(image, dp(size), dp(size))
        listOf(title, sub).forEachIndexed { i, value ->
            card.addView(TextView(this).apply {
                text = value
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(if (i == 0) 0xFFFFFFFF.toInt() else gray)
                setPadding(0, if (i == 0) dp(8) else 0, 0, 0)
            }, dp(size), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        row.addView(card)
    }

    private fun nextIndex(): Int =
        if (shuffle && tracks.size > 1) tracks.indices.filter { it != currentIndex }.random()
        else (currentIndex + 1) % tracks.size

    private fun setupExtras() {
        // Puxar para baixo atualiza a interface
        val swipe = findViewById<androidx.swiperefreshlayout.widget.SwipeRefreshLayout>(R.id.swipe)
        swipe.setColorSchemeColors(red)
        swipe.setProgressBackgroundColorSchemeColor(0xFF1C1416.toInt())
        swipe.setOnRefreshListener {
            refresh()
            swipe.postDelayed({ swipe.isRefreshing = false }, 500)
        }
        val player = findViewById<View>(R.id.playerCard)
        val miniPlay = findViewById<ImageView>(R.id.miniPlay)
        findViewById<View>(R.id.miniLike).setOnClickListener { btnLike.performClick() }
        btnPlayPause.doAfterTextChanged {
            updatePlayIcons()
            pop(miniPlay)
            pop(btnPlayPause)
            syncMediaSoon()
        }
        seekBar.useRgbStyle({ mediaPlayer?.isPlaying == true }, { modTheme.bar })
        setupModSounds()
        PlayerService.control = { command, value -> onMediaCommand(command, value) }
        miniPlay.setOnClickListener { btnPlayPause.performClick() }

        val back = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                isEnabled = false
                player.animate().translationY(player.height.toFloat()).setDuration(220)
                    .withEndAction { player.visibility = View.GONE }.start()
            }
        }
        onBackPressedDispatcher.addCallback(this, back)
        val open = View.OnClickListener {
            if (mediaPlayer != null) {
                player.animate().cancel()
                player.translationY = findViewById<View>(R.id.main).height.toFloat()
                player.visibility = View.VISIBLE
                player.animate().translationY(0f).setDuration(280).withEndAction(null).start()
                back.isEnabled = true
            }
        }
        findViewById<View>(R.id.miniBar).setOnClickListener(open)
        findViewById<View>(R.id.btnOpenPlayer).setOnClickListener(open)
        findViewById<View>(R.id.btnClose).setOnClickListener { back.handleOnBackPressed() }
        val search = findViewById<EditText>(R.id.searchInput)
        fun go(m: String) { mode = m; search.text.clear(); refresh() }
        findViewById<View>(R.id.btnHome).setOnClickListener { genre = ""; go("home") }
        findViewById<View>(R.id.searchBar).setOnClickListener { findViewById<View>(R.id.btnSearch).performClick() }
        findViewById<View>(R.id.btnLibrary).setOnClickListener { go("library") }
        findViewById<View>(R.id.btnFavorites).setOnClickListener { go("fav") }
        findViewById<View>(R.id.btnSearch).setOnClickListener {
            go("search")
            search.requestFocus()
            getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(search, 0)
        }
        search.doAfterTextChanged {
            query = it.toString().trim()
            refresh()
        }
        findViewById<View>(R.id.btnQueue).setOnClickListener {
            showQueueSheet(tracks, currentIndex, modTheme.panel, red,
                modTheme.font as? android.graphics.Typeface) { playTrackAt(it) }
        }
        btnLike.setOnClickListener {
            val track = tracks.getOrNull(currentIndex) ?: return@setOnClickListener
            track.favorite = !track.favorite
            saveTracks()
            refresh()
            pop(btnLike)
            pop(findViewById(R.id.miniLike))
        }
        btnShuffle.setOnClickListener {
            shuffle = !shuffle
            refresh()
        }
        btnRepeat.setOnClickListener {
            repeatMode = (repeatMode + 1) % 3
            refresh()
        }
        btnSleep.setOnClickListener {
            showSleepSheet(sleepMinutes, modTheme.panel, red, modTheme.font as? android.graphics.Typeface) { minutes ->
                sleepMinutes = minutes
                handler.removeCallbacks(sleepRunnable)
                if (minutes > 0) handler.postDelayed(sleepRunnable, minutes * 60_000L)
                sleepLabel()
            }
        }
        findViewById<TextView>(R.id.btnQueue).setIconText(R.drawable.ic_queue, "Fila")
        btnSleep.setIconText(R.drawable.ic_timer_off, "Timer: desligado")
    }

    private var listenedMs = 0L
    private var counted = false
    private var videoMode = false

    // Conta como "ouvida" só após 1 minuto (faixas mais curtas: até o fim)
    private fun countListening(player: MediaPlayer) {
        val track = tracks.getOrNull(currentIndex) ?: return
        if (counted) return
        listenedMs += 500
        if (listenedMs >= minOf(60_000L, (player.duration - 1500L).coerceAtLeast(500L))) {
            counted = true
            track.playCount++
            track.lastPlayed = System.currentTimeMillis()
            saveTracks()
            refresh()
        }
    }

    private fun tooHot(): Boolean = android.os.Build.VERSION.SDK_INT >= 29 &&
        getSystemService(android.os.PowerManager::class.java).currentThermalStatus >=
        android.os.PowerManager.THERMAL_STATUS_MODERATE

    private fun updateVideo() {
        val surface = findViewById<android.view.SurfaceView>(R.id.videoSurface)
        val isVideo = tracks.getOrNull(currentIndex)?.isVideo == true
        val player = mediaPlayer
        // Limite de Full HD para não forçar o aparelho
        val tooBig = player != null && isVideo &&
            player.videoWidth.toLong() * player.videoHeight > 1920L * 1080L
        if (videoMode && isVideo && (tooHot() || tooBig)) {
            videoMode = false
            Snackbar.make(fab, if (tooBig) "Vídeo acima de Full HD: tocando só o áudio"
                else "Celular aquecendo: tocando só o áudio", Snackbar.LENGTH_LONG).show()
        }
        val show = videoMode && isVideo
        findViewById<View>(R.id.modeRow).visibility = if (isVideo) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btnModeAudio).alpha = if (show) 0.4f else 1f
        findViewById<View>(R.id.btnModeVideo).alpha = if (show) 1f else 0.4f
        findViewById<View>(R.id.cover).visibility = if (show) View.INVISIBLE else View.VISIBLE
        surface.visibility = if (show) View.VISIBLE else View.GONE
        if (show && player != null && player.videoWidth > 0) {
            val box = findViewById<View>(R.id.videoBox)
            val scale = minOf(box.width.toFloat() / player.videoWidth, box.height.toFloat() / player.videoHeight)
            if (scale > 0) surface.layoutParams = android.widget.FrameLayout.LayoutParams(
                (player.videoWidth * scale).toInt(), (player.videoHeight * scale).toInt(), android.view.Gravity.CENTER)
        }
        try {
            player?.setDisplay(if (show && surface.holder.surface.isValid) surface.holder else null)
        } catch (_: Exception) {
        }
    }

    private fun setupVideo() {
        findViewById<View>(R.id.btnModeAudio).setOnClickListener { videoMode = false; updateVideo() }
        findViewById<View>(R.id.btnModeVideo).setOnClickListener { videoMode = true; updateVideo() }
        findViewById<android.view.SurfaceView>(R.id.videoSurface).holder.addCallback(object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(holder: android.view.SurfaceHolder) = updateVideo()
            override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
                try { mediaPlayer?.setDisplay(null) } catch (_: Exception) {}
            }
        })
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            getSystemService(android.os.PowerManager::class.java).addThermalStatusListener(mainExecutor) { status ->
                if (videoMode && status >= android.os.PowerManager.THERMAL_STATUS_MODERATE) updateVideo()
            }
        }
    }

    private val tracks = mutableListOf<LocalTrack>()
    private lateinit var adapter: TrackAdapter

    private var mediaPlayer: MediaPlayer? = null
    private var currentIndex: Int = -1
    private var isUserSeeking = false

    private val handler = Handler(Looper.getMainLooper())
    private val progressRunnable = object : Runnable {
        override fun run() {
            val player = mediaPlayer
            if (player != null && player.isPlaying && !isUserSeeking) {
                val pos = player.currentPosition
                seekBar.progress = pos
                currentTimeText.text = formatTime(pos.toLong())
                countListening(player)
            }
            handler.postDelayed(this, 500)
        }
    }

    private val pickAudioLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
            uris.forEach { importAudioFile(it) }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        bindViews()
        setupRecyclerView()
        setupControls()
        setupExtras()
        setupVideo()
        loadTracks()
        refresh()
        findViewById<View>(R.id.btnMods).setOnClickListener { modsUi.show() }
        // Por último: o app original já está montado antes de qualquer mod
        modsUi.reload()
    }

    override fun onStop() {
        modsUi.onStop()
        super.onStop()
    }

    private fun bindViews() {
        recyclerView = findViewById(R.id.tracksRecyclerView)
        emptyView = findViewById(R.id.emptyView)
        currentTrackTitle = findViewById(R.id.currentTrackTitle)
        currentTimeText = findViewById(R.id.currentTimeText)
        totalTimeText = findViewById(R.id.totalTimeText)
        seekBar = findViewById(R.id.seekBar)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnPrev = findViewById(R.id.btnPrev)
        btnNext = findViewById(R.id.btnNext)
        fab = findViewById(R.id.fab)
        btnLike = findViewById(R.id.btnLike)
        btnShuffle = findViewById(R.id.btnShuffle)
        btnRepeat = findViewById(R.id.btnRepeat)
        btnSleep = findViewById(R.id.btnSleep)
    }

    private fun setupRecyclerView() {
        adapter = TrackAdapter(
            items = visible,
            onClick = { position -> visible.getOrNull(position)?.let { playTrackAt(tracks.indexOf(it)) } },
            onRemove = { position ->
                visible.getOrNull(position)?.let { track ->
                    // Dentro de um mix, o botão tira do mix em vez de apagar do app
                    val mix = openCategory
                    if (mode == "cat" && mix != null) songMenu(track, mix)
                    else com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle(track.title)
                        .setMessage("Remover esta música do app?")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton(R.string.remove_track) { _, _ -> removeTrackAt(tracks.indexOf(track)) }
                        .show()
                }
            }
        )
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter
        com.rovr.mods.FontApplier.watch(recyclerView)
    }

    private fun setupControls() {
        fab.setOnClickListener {
            pickAudioLauncher.launch(arrayOf("audio/*", "video/*"))
        }

        btnPlayPause.setOnClickListener {
            val player = mediaPlayer
            if (player != null) {
                if (player.isPlaying) {
                    player.pause()
                    btnPlayPause.text = "▶"
                    handler.removeCallbacks(progressRunnable)
                } else {
                    player.start()
                    btnPlayPause.text = "⏸︎"
                    handler.post(progressRunnable)
                }
            } else if (tracks.isNotEmpty()) {
                val targetIndex = if (currentIndex in tracks.indices) currentIndex else 0
                playTrackAt(targetIndex)
            }
        }

        btnPrev.setOnClickListener {
            if (tracks.isEmpty()) return@setOnClickListener
            val next = if (currentIndex <= 0) tracks.lastIndex else currentIndex - 1
            playTrackAt(next)
        }

        btnNext.setOnClickListener {
            if (tracks.isEmpty()) return@setOnClickListener
            playTrackAt(nextIndex())
        }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    currentTimeText.text = formatTime(progress.toLong())
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserSeeking = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isUserSeeking = false
                mediaPlayer?.seekTo(seekBar?.progress ?: 0)
                syncMediaSoon()
            }
        })
    }

    private fun importAudioFile(uri: Uri) {
        try {
            val musicDir = File(filesDir, "music").apply { mkdirs() }
            val displayName = queryDisplayName(uri) ?: "faixa_${System.currentTimeMillis()}"
            val cleanTitle = displayName.substringBeforeLast('.').ifBlank { displayName }
            val extension = displayName.substringAfterLast('.', "mp3").take(8)
            val id = UUID.randomUUID().toString()
            val outFile = File(musicDir, "$id.$extension")

            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            } ?: throw IllegalStateException("InputStream null")

            val durationMs = readDurationMs(outFile)
            val track = LocalTrack(
                id = id,
                title = cleanTitle,
                filePath = outFile.absolutePath,
                durationMs = durationMs
            )
            fillMetadata(track)
            if (tracks.any { it.title == track.title && File(it.filePath).length() == outFile.length() }) {
                outFile.delete()
                Snackbar.make(fab, "Esse arquivo já foi importado", Snackbar.LENGTH_SHORT).show()
                return
            }
            tracks.add(0, track)
            saveTracks()
            refresh()
            recyclerView.scrollToPosition(0)

            Snackbar.make(fab, R.string.track_imported, Snackbar.LENGTH_SHORT).show()
            if (currentIndex == -1) {
                playTrackAt(0)
            } else {
                currentIndex += 1
            }
        } catch (_: Exception) {
            Snackbar.make(fab, R.string.import_failed, Snackbar.LENGTH_SHORT).show()
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        return uri.lastPathSegment
    }

    private fun readDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun playTrackAt(index: Int) {
        if (index !in tracks.indices) return
        val track = tracks[index]
        val file = File(track.filePath)
        if (!file.exists()) {
            Snackbar.make(fab, R.string.play_failed, Snackbar.LENGTH_SHORT).show()
            return
        }

        releasePlayer()

        try {
            val player = MediaPlayer().apply {
                setWakeMode(applicationContext, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                setDataSource(file.absolutePath)
                setOnPreparedListener { mp ->
                    currentIndex = index
                    currentTrackTitle.text = track.title
                    findViewById<TextView>(R.id.currentArtist).text = track.artist
                    listenedMs = 0L
                    counted = false
                    findViewById<TextView>(R.id.miniTitle).text = "${track.title}\n${track.artist}"
                    showCover(findViewById(R.id.cover), track.filePath)
                    showCover(findViewById(R.id.miniCover), track.filePath)
                    findViewById<View>(R.id.miniBar).visibility = View.VISIBLE
                    val duration = mp.duration.coerceAtLeast(0)
                    seekBar.max = duration
                    seekBar.progress = 0
                    currentTimeText.text = formatTime(0L)
                    totalTimeText.text = formatTime(duration.toLong())
                    btnPlayPause.text = "⏸︎"
                    mp.start()
                    updateVideo()
                    mp.setOnVideoSizeChangedListener { _, _, _ -> updateVideo() }
                    refresh()
                    handler.removeCallbacks(progressRunnable)
                    handler.post(progressRunnable)
                }
                setOnCompletionListener {
                    btnPlayPause.text = "▶︎"
                    handler.removeCallbacks(progressRunnable)
                    when {
                        tracks.isEmpty() -> Unit
                        repeatMode == 2 -> playTrackAt(currentIndex)
                        repeatMode == 1 || shuffle || currentIndex < tracks.lastIndex -> playTrackAt(nextIndex())
                    }
                }
                prepareAsync()
            }
            mediaPlayer = player
        } catch (_: Exception) {
            Snackbar.make(fab, R.string.play_failed, Snackbar.LENGTH_SHORT).show()
        }
    }

    private fun removeTrackAt(index: Int) {
        if (index !in tracks.indices) return
        val removed = tracks.removeAt(index)
        File(removed.filePath).delete()
        saveTracks()

        when {
            tracks.isEmpty() -> {
                releasePlayer()
                PlayerService.stop(this)
                currentIndex = -1
                currentTrackTitle.text = getString(R.string.no_track_selected)
                seekBar.progress = 0
                seekBar.max = 0
                currentTimeText.text = getString(R.string.time_zero)
                totalTimeText.text = getString(R.string.time_zero)
                btnPlayPause.text = "▶"
            }
            index == currentIndex -> {
                val nextIndex = index.coerceAtMost(tracks.lastIndex)
                playTrackAt(nextIndex)
            }
            index < currentIndex -> {
                currentIndex -= 1
            }
        }
        refresh()
    }

    private fun updateEmptyState() {
        val isEmpty = visible.isEmpty()
        val cardsOnly = mode == "home" && query.isEmpty() && genre.isEmpty() && tracks.isNotEmpty()
        emptyView.text = if (tracks.isEmpty()) getString(R.string.empty_tracks) else "Nenhuma música encontrada"
        emptyView.visibility = if (isEmpty && !cardsOnly) View.VISIBLE else View.GONE
        recyclerView.visibility = if (isEmpty) View.GONE else View.VISIBLE
    }

    private fun saveTracks() {
        val array = JSONArray()
        for (track in tracks) {
            val obj = JSONObject().apply {
                put("id", track.id)
                put("title", track.title)
                put("filePath", track.filePath)
                put("durationMs", track.durationMs)
                put("favorite", track.favorite)
                put("artist", track.artist)
                put("album", track.album)
                put("genre", track.genre)
                put("plays", track.playCount)
                put("heard", track.lastPlayed)
                put("video", track.isVideo)
            }
            array.put(obj)
        }
        getSharedPreferences("rovr_prefs", MODE_PRIVATE)
            .edit()
            .putString("tracks_json", array.toString())
            .apply()
    }

    private fun loadTracks() {
        val raw = getSharedPreferences("rovr_prefs", MODE_PRIVATE)
            .getString("tracks_json", null) ?: return
        try {
            val array = JSONArray(raw)
            tracks.clear()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val path = obj.optString("filePath")
                if (path.isNotBlank() && File(path).exists()) {
                    tracks.add(
                        LocalTrack(
                            id = obj.optString("id"),
                            title = obj.optString("title"),
                            filePath = path,
                            durationMs = obj.optLong("durationMs", 0L),
                            favorite = obj.optBoolean("favorite"),
                            artist = obj.optString("artist"),
                            album = obj.optString("album"),
                            genre = obj.optString("genre"),
                            playCount = obj.optInt("plays"),
                            lastPlayed = obj.optLong("heard"),
                            isVideo = obj.optBoolean("video")
                        ).also { if (it.artist.isBlank()) fillMetadata(it) }
                    )
                }
            }
            adapter.notifyDataSetChanged()
        } catch (_: Exception) {
        }
    }

    private val mediaSync = Runnable { syncMedia() }

    // Adiado um instante: o texto do botão muda antes de o player começar de fato
    private fun syncMediaSoon() {
        handler.removeCallbacks(mediaSync)
        handler.postDelayed(mediaSync, 100)
    }

    private fun syncMedia() {
        seekBar.invalidate()
        val track = tracks.getOrNull(currentIndex)
        val player = mediaPlayer
        if (track == null || player == null) return
        PlayerService.update(this, NowPlaying(
            cleanTitle(track), track.artist, covers[track.filePath],
            seekBar.max.toLong(), player.currentPosition.toLong(), player.isPlaying,
            shuffle, repeatMode))
    }

    private fun onMediaCommand(command: String, value: Long) {
        val playing = mediaPlayer?.isPlaying == true
        when (command) {
            "play" -> if (!playing) btnPlayPause.performClick()
            "pause" -> if (playing) btnPlayPause.performClick()
            "prev" -> btnPrev.performClick()
            "next" -> btnNext.performClick()
            "shuffle" -> btnShuffle.performClick()
            "repeat" -> btnRepeat.performClick()
            "seek" -> {
                mediaPlayer?.seekTo(value.toInt())
                seekBar.progress = value.toInt()
                syncMediaSoon()
            }
        }
    }

    private fun releasePlayer() {
        handler.removeCallbacks(progressRunnable)
        mediaPlayer?.let {
            try {
                if (it.isPlaying) it.stop()
            } catch (_: Exception) {
            }
            it.release()
        }
        mediaPlayer = null
    }

    private fun formatTime(ms: Long): String {
        val totalSeconds = (ms / 1000).coerceAtLeast(0)
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
    }

    override fun onDestroy() {
        PlayerService.control = null
        PlayerService.stop(this)
        releasePlayer()
        super.onDestroy()
    }
}

private val covers = HashMap<String, Bitmap?>()

private fun isBlack(b: Bitmap): Boolean {
    val tiny = Bitmap.createScaledBitmap(b, 8, 8, true)
    return (0 until 64).all {
        val p = tiny.getPixel(it % 8, it / 8)
        maxOf(android.graphics.Color.red(p), android.graphics.Color.green(p), android.graphics.Color.blue(p)) < 24
    }
}

private fun showCover(view: ImageView, path: String) {
    if (path !in covers) {
        val retriever = MediaMetadataRetriever()
        covers[path] = try {
            retriever.setDataSource(path)
            retriever.embeddedPicture?.let { bytes ->
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                options.inSampleSize = maxOf(1, maxOf(options.outWidth, options.outHeight) / 600)
                options.inJustDecodeBounds = false
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            } ?: retriever.frameAtTime?.let { frame ->
                val w = minOf(480, frame.width)
                Bitmap.createScaledBitmap(frame, w, maxOf(1, w * frame.height / frame.width), true)
            }
        } catch (_: Exception) {
            null
        } finally {
            retriever.release()
        }
    }
    view.setBackgroundResource(R.drawable.bg_card)
    view.clipToOutline = true
    // Capa ausente ou quase toda preta vira um ícone sobre cor suave
    val cover = covers[path]?.takeUnless { isBlack(it) }
    view.scaleType = if (cover == null) ImageView.ScaleType.CENTER else ImageView.ScaleType.CENTER_CROP
    view.backgroundTintList = if (cover == null) android.content.res.ColorStateList.valueOf(0xFF2C2833.toInt()) else null
    view.imageTintList = if (cover == null) android.content.res.ColorStateList.valueOf(0xFFCFC8D8.toInt()) else null
    if (cover == null) view.setImageResource(R.drawable.ic_music) else view.setImageBitmap(cover)
}

private class TrackAdapter(
    private val items: List<LocalTrack>,
    private val onClick: (Int) -> Unit,
    private val onRemove: (Int) -> Unit
) : RecyclerView.Adapter<TrackAdapter.TrackViewHolder>() {

    class TrackViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.trackTitle)
        val meta: TextView = view.findViewById(R.id.trackMeta)
        val btnRemove: MaterialButton = view.findViewById(R.id.btnRemove)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TrackViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_track, parent, false)
        return TrackViewHolder(view)
    }

    override fun onBindViewHolder(holder: TrackViewHolder, position: Int) {
        val track = items[position]
        holder.title.text = track.title
        showCover(holder.itemView.findViewById(R.id.trackCover), track.filePath)
        holder.meta.text = "${track.artist} • ${formatDuration(track.durationMs)}"
        holder.itemView.setOnClickListener { onClick(holder.bindingAdapterPosition) }
        holder.btnRemove.setOnClickListener { onRemove(holder.bindingAdapterPosition) }
    }

    override fun getItemCount(): Int = items.size

    private fun formatDuration(ms: Long): String {
        val totalSeconds = (ms / 1000).coerceAtLeast(0)
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
    }
}
