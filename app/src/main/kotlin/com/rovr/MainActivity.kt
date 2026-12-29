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
            btnSleep.text = "⏾ Timer: desligado"
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val red = 0xFFFF1E2E.toInt()
    private val gray = 0xFFA89A9C.toInt()
    private var mode = "home" // home, library, fav, recent, top
    private var genre = ""

    private fun refresh() {
        val played = tracks.filter { it.playCount > 0 }.sortedByDescending { it.playCount }
        val filtering = query.isNotEmpty() || genre.isNotEmpty()
        val base = when (mode) {
            "fav" -> tracks.filter { it.favorite }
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
        val heart = if (tracks.getOrNull(currentIndex)?.favorite == true) R.drawable.ic_heart_red
            else R.drawable.ic_heart_outline
        btnLike.setImageResource(heart)
        findViewById<ImageView>(R.id.miniLike).setImageResource(heart)
        tint(btnShuffle, shuffle)
        tint(btnRepeat, repeatMode > 0)
        btnRepeat.text = if (repeatMode == 2) "1" else ""
        updateEmptyState()
        renderHome(played)
        if (tracks.isEmpty()) {
            findViewById<View>(R.id.miniBar).visibility = View.GONE
            findViewById<View>(R.id.playerCard).visibility = View.GONE
        }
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
            mode == "fav" -> "Favoritas"
            mode == "recent" -> "Adicionadas recentemente"
            mode == "top" -> "Mais reproduzidas"
            mode == "library" -> "Sua biblioteca"
            genre.isNotEmpty() -> genre
            played.isNotEmpty() -> "Mais reproduzidas"
            else -> "Suas músicas"
        }
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        findViewById<TextView>(R.id.greeting).text =
            if (hour in 5..11) "Bom dia" else if (hour in 12..17) "Boa tarde" else "Boa noite"

        listOf(R.id.btnHome to "home", R.id.btnSearch to "search", R.id.btnLibrary to "library", R.id.btnFavorites to "fav").forEach { (id, m) ->
            val color = android.content.res.ColorStateList.valueOf(if (mode == m) red else gray)
            findViewById<MaterialButton>(id).apply { setTextColor(color); iconTint = color }
        }

        val chips = findViewById<android.widget.LinearLayout>(R.id.chipRow)
        chips.removeAllViews()
        val genres = tracks.map { it.genre }.filter { it.isNotBlank() }.distinct().sorted()
        (listOf("") + genres).forEach { g ->
            val chip = TextView(this).apply {
                text = g.ifEmpty { "Todos" }
                setTextColor(0xFFFFFFFF.toInt())
                gravity = android.view.Gravity.CENTER
                setPadding(dp(18), 0, dp(18), 0)
                setBackgroundResource(R.drawable.bg_card)
                if (g == genre) backgroundTintList = android.content.res.ColorStateList.valueOf(red)
                setOnClickListener { genre = g; refresh() }
            }
            chips.addView(chip, android.widget.LinearLayout.LayoutParams(-2, dp(40)).apply { setMargins(dp(4), 0, dp(4), 0) })
        }

        renderGrid(played)

        val made = findViewById<android.widget.LinearLayout>(R.id.madeRow)
        made.removeAllViews()
        tracks.distinctBy { it.title to it.durationMs }.take(30).forEach { t ->
            addCard(made, 120, t.title, t.artist, t) { playTrackAt(tracks.indexOf(t)) }
        }
        findViewById<View>(R.id.sectionTitle).visibility = if (home && tracks.isNotEmpty()) View.GONE else View.VISIBLE
    }

    private var page = 0

    // Grade 3x3 com até 3 páginas; a última célula sorteia uma música
    private fun renderGrid(played: List<LocalTrack>) {
        val title = findViewById<View>(R.id.continueTitle)
        val scroll = findViewById<android.widget.HorizontalScrollView>(R.id.mostScroll)
        val row = findViewById<android.widget.LinearLayout>(R.id.recentRow)
        val dots = findViewById<TextView>(R.id.pageDots)
        row.removeAllViews()
        val show = if (played.isEmpty()) View.GONE else View.VISIBLE
        title.visibility = show
        scroll.visibility = show
        val cells: List<LocalTrack?> = if (played.isEmpty()) emptyList() else played.take(26) + listOf(null)
        val pages = cells.chunked(9)
        dots.visibility = if (pages.size > 1) View.VISIBLE else View.GONE
        if (pages.isEmpty()) return

        val width = resources.displayMetrics.widthPixels
        val tile = (width - dp(28) - dp(12)) / 3
        pages.forEach { items ->
            val grid = android.widget.GridLayout(this).apply {
                columnCount = 3
                setPadding(dp(14), 0, dp(14), 0)
            }
            items.forEach { grid.addView(tileFor(it, tile), android.widget.GridLayout.LayoutParams().apply {
                this.width = tile
                height = tile
                setMargins(dp(2), dp(2), dp(2), dp(2))
            }) }
            row.addView(grid, width, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        fun drawDots() {
            val text = android.text.SpannableString("● ".repeat(pages.size).trim())
            for (i in pages.indices) text.setSpan(android.text.style.ForegroundColorSpan(
                if (i == page) 0xFFFFFFFF.toInt() else 0xFF555555.toInt()), i * 2, i * 2 + 1, 0)
            dots.text = text
        }
        page = page.coerceAtMost(pages.size - 1)
        drawDots()
        scroll.post { scroll.scrollTo(page * width, 0) }
        scroll.setOnTouchListener { view, event ->
            if (event.action == android.view.MotionEvent.ACTION_UP || event.action == android.view.MotionEvent.ACTION_CANCEL) {
                val moved = scroll.scrollX - page * width
                if (moved > width / 6) page++ else if (moved < -width / 6) page--
                page = page.coerceIn(0, pages.size - 1)
                scroll.smoothScrollTo(page * width, 0)
                drawDots()
                view.performClick()
                true
            } else false
        }
    }

    private fun tileFor(t: LocalTrack?, size: Int): View {
        val box = android.widget.FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF1C1416.toInt())
                cornerRadius = dp(12).toFloat()
            }
            clipToOutline = true
            contentDescription = t?.title ?: "Tocar uma música aleatória"
            setOnClickListener {
                playTrackAt(if (t == null) tracks.indices.random() else tracks.indexOf(t))
            }
        }
        if (t == null) {
            box.addView(TextView(this).apply {
                text = "⚄"
                textSize = 56f
                gravity = android.view.Gravity.CENTER
                setTextColor(0xFFFF6B75.toInt())
            }, size, size)
            return box
        }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        showCover(image, t.filePath)
        box.addView(image, size, size)
        box.addView(TextView(this).apply {
            text = t.title
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(0xFFFFFFFF.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(22), dp(10), dp(8))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0, 0xE6000000.toInt()))
        }, android.widget.FrameLayout.LayoutParams(-1, -2, android.view.Gravity.BOTTOM))
        return box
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
        val player = findViewById<View>(R.id.playerCard)
        val miniPlay = findViewById<ImageView>(R.id.miniPlay)
        findViewById<View>(R.id.miniLike).setOnClickListener { btnLike.performClick() }
        btnPlayPause.doAfterTextChanged {
            val icon = if (it.toString().startsWith("⏸")) R.drawable.ic_pause else R.drawable.ic_play
            miniPlay.setImageResource(icon)
            (btnPlayPause as MaterialButton).setIconResource(icon)
            pop(miniPlay)
            pop(btnPlayPause)
        }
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
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Fila de reprodução")
                .setItems(tracks.map { it.title }.toTypedArray()) { _, i -> playTrackAt(i) }
                .show()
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
            sleepMinutes = when (sleepMinutes) { 0 -> 15; 15 -> 30; 30 -> 60; else -> 0 }
            handler.removeCallbacks(sleepRunnable)
            if (sleepMinutes > 0) handler.postDelayed(sleepRunnable, sleepMinutes * 60_000L)
            btnSleep.text = if (sleepMinutes > 0) "⏾ Pausar em $sleepMinutes min" else "⏾ Timer: desligado"
        }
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
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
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
        releasePlayer()
        super.onDestroy()
    }
}

private val covers = HashMap<String, Bitmap?>()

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
    view.setImageBitmap(covers[path])
    if (covers[path] == null) view.setImageResource(R.drawable.ic_music)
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
