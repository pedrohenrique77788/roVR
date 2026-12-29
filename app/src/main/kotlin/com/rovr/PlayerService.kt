package com.rovr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat

data class NowPlaying(
    val title: String, val artist: String, val cover: Bitmap?,
    val duration: Long, val position: Long, val playing: Boolean,
    val shuffle: Boolean, val repeat: Int
)

/** Notificação e controles em segundo plano. O player continua na MainActivity. */
class PlayerService : Service() {

    companion object {
        /** Comandos: play, pause, prev, next, shuffle, repeat, seek. */
        var control: ((String, Long) -> Unit)? = null
        private var state: NowPlaying? = null
        private var instance: PlayerService? = null

        fun update(context: Context, now: NowPlaying) {
            state = now
            val running = instance
            if (running != null) running.render()
            else if (now.playing) {
                try {
                    ContextCompat.startForegroundService(context, Intent(context, PlayerService::class.java))
                } catch (_: Exception) {
                }
            }
        }

        fun stop(context: Context) {
            state = null
            context.stopService(Intent(context, PlayerService::class.java))
        }
    }

    private lateinit var session: MediaSession
    private lateinit var audio: AudioManager
    private var hasFocus = false
    private var resumeOnFocus = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocus) {
                resumeOnFocus = false
                send("play")
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocus = state?.playing == true
                send("pause")
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocus = false
                hasFocus = false
                send("pause")
            }
        }
    }

    // Fone desconectado: pausa em vez de tocar no alto-falante
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = send("pause")
    }

    private fun send(command: String, value: Long = 0L) {
        control?.invoke(command, value)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        audio = getSystemService(AudioManager::class.java)
        session = MediaSession(this, "rovr")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = send("play")
            override fun onPause() = send("pause")
            override fun onSkipToNext() = send("next")
            override fun onSkipToPrevious() = send("prev")
            override fun onSeekTo(pos: Long) = send("seek", pos)
            override fun onCustomAction(action: String, extras: android.os.Bundle?) = send(action)
        })
        session.isActive = true
        registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("player", "Reprodução", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.action?.let { send(it) }
        if (state == null) stopSelf() else render()
        return START_NOT_STICKY
    }

    private fun render() {
        val now = state ?: return
        if (now.playing && !hasFocus) {
            hasFocus = audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, now.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, now.artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, now.duration)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, now.cover)
            .build())

        val shuffleIcon = if (now.shuffle) R.drawable.ic_shuffle_on else R.drawable.ic_shuffle
        val shuffleName = if (now.shuffle) "Aleatório ligado" else "Aleatório desligado"
        val repeatIcon = when (now.repeat) {
            1 -> R.drawable.ic_repeat_on
            2 -> R.drawable.ic_repeat_one
            else -> R.drawable.ic_repeat
        }
        val repeatName = listOf("Repetir desligado", "Repetir todas", "Repetir uma")[now.repeat]

        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
            .setState(if (now.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                now.position, if (now.playing) 1f else 0f)
            .addCustomAction("shuffle", shuffleName, shuffleIcon)
            .addCustomAction("repeat", repeatName, repeatIcon)
            .build())

        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "player")
            else Notification.Builder(this)

        @Suppress("DEPRECATION")
        fun action(icon: Int, name: String, command: String) = Notification.Action.Builder(
            icon, name, PendingIntent.getService(this, command.hashCode(),
                Intent(this, PlayerService::class.java).setAction(command),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()

        builder.setSmallIcon(R.drawable.ic_music)
            .setContentTitle(now.title)
            .setContentText(now.artist)
            .setLargeIcon(now.cover)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(now.playing)
            .addAction(action(shuffleIcon, shuffleName, "shuffle"))
            .addAction(action(R.drawable.ic_prev, "Anterior", "prev"))
            .addAction(if (now.playing) action(R.drawable.ic_pause, "Pausar", "pause")
                else action(R.drawable.ic_play, "Tocar", "play"))
            .addAction(action(R.drawable.ic_next, "Próxima", "next"))
            .addAction(action(repeatIcon, repeatName, "repeat"))
            .setStyle(Notification.MediaStyle()
                .setMediaSession(session.sessionToken)
                .setShowActionsInCompactView(1, 2, 3))
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            builder.setContentIntent(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE))
        }
        startForeground(1, builder.build())
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        send("pause")
        stopSelf()
    }

    @Suppress("DEPRECATION")
    override fun onDestroy() {
        instance = null
        unregisterReceiver(noisy)
        audio.abandonAudioFocus(focusListener)
        session.release()
        stopForeground(true)
        super.onDestroy()
    }
}
