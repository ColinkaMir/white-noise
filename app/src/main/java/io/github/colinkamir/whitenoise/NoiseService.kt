package io.github.colinkamir.whitenoise

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.service.quicksettings.TileService

/**
 * Plays the noise in the foreground. After a stop it stays alive, paused, for a while,
 * so the media controls on the lock screen can start it again.
 */
class NoiseService : Service() {

    enum class State { OFF, ON, FADING, PAUSED }

    private val main = Handler(Looper.getMainLooper())
    private val engine = NoiseEngine { main.post(::onEngineStopped) }
    private val autoClose = Runnable { close() }
    private lateinit var audio: AudioManager
    private lateinit var wake: PowerManager.WakeLock
    private lateinit var session: MediaSession
    private var focus: AudioFocusRequest? = null
    private var speakerOnly = false

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WhiteNoise:play")
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW)
        )
        session = MediaSession(this, "noise").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = fadeIn()
                override fun onPause() = fadeOut()
                override fun onStop() = fadeOut()
                override fun onCustomAction(action: String, extras: android.os.Bundle?) {
                    if (action == ACTION_CLOSE) close()
                }
            }, main)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        applySettings()
        when (intent?.action) {
            ACTION_STOP -> if (state == State.OFF) stopSelf() else fadeOut()
            ACTION_CLOSE -> close()
            ACTION_SETTINGS -> if (state == State.OFF) stopSelf() else publish()
            else -> fadeIn()
        }
        return START_NOT_STICKY
    }

    private fun applySettings() {
        val p = prefs(this)
        engine.sound = p.getInt(KEY_SOUND, DEFAULT_SOUND)
        engine.fadeInS = p.getInt(KEY_FADE_IN, 8).toFloat()
        engine.fadeOutS = p.getInt(KEY_FADE_OUT, 3).toFloat()
        speakerOnly = p.getBoolean(KEY_SPEAKER_ONLY, false)
        // The slider only exists in speaker-only mode. Its right half goes past the system volume,
        // which apps cannot raise for the speaker while headphones are connected.
        val slider = p.getInt(KEY_VOLUME, 100) / 100f
        engine.volume = if (speakerOnly) slider * slider * SPEAKER_BOOST else 1f
        engine.device = if (speakerOnly)
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        else null
        if (state == State.ON) updateFocus()
    }

    /**
     * In normal mode the noise takes audio focus like any player. In speaker-only mode it takes none,
     * so music or video in headphones can play alongside without silencing it.
     */
    private fun updateFocus() {
        if (speakerOnly) {
            focus?.let { audio.abandonAudioFocusRequest(it) }
            focus = null
            engine.setLevel(1f)
        } else if (focus == null) {
            focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(NoiseEngine.ATTRS)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(::onFocus, main)
                .build()
            audio.requestAudioFocus(focus!!)
        }
    }

    private fun fadeIn() {
        main.removeCallbacks(autoClose)
        setState(State.ON)
        startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        if (!wake.isHeld) wake.acquire()
        updateFocus()
        engine.play(1f)
        session.isActive = true
    }

    private fun fadeOut() {
        if (state != State.ON) return
        if (!engine.isRunning) { paused(); return }
        engine.stop()
        setState(State.FADING)
    }

    private fun onFocus(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> if (state == State.ON) engine.setLevel(1f)
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> engine.setLevel(0.3f)
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> engine.setLevel(0f) // call: hush, resume after
            AudioManager.AUDIOFOCUS_LOSS -> fadeOut()                    // another player took over
        }
    }

    private fun onEngineStopped() {
        if (!engine.isRunning && state == State.FADING) paused()
    }

    private fun paused() {
        releaseAudio()
        setState(State.PAUSED)
        main.postDelayed(autoClose, PAUSED_KEEP_MS)
    }

    private fun close() {
        main.removeCallbacks(autoClose)
        engine.stop()
        releaseAudio()
        session.isActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        setState(State.OFF)
        stopSelf()
    }

    private fun releaseAudio() {
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
        if (wake.isHeld) wake.release()
    }

    override fun onDestroy() {
        main.removeCallbacks(autoClose)
        engine.stop()
        releaseAudio()
        session.release()
        if (state != State.OFF) setState(State.OFF)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun setState(s: State) {
        state = s
        if (s != State.OFF) publish()
        listener?.invoke(s)
        TileService.requestListeningState(this, ComponentName(this, NoiseTile::class.java))
    }

    /** Pushes the current state to the media session and the notification. */
    private fun publish() {
        val playing = state == State.ON
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, getString(R.string.app_name))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, soundName())
                .build()
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, 0, 1f)
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
                )
                .addCustomAction(ACTION_CLOSE, getString(R.string.action_close), R.drawable.ic_close)
                .build()
        )
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    private fun notification(): Notification {
        val playing = state == State.ON
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val toggle = if (playing)
            Notification.Action.Builder(icon(R.drawable.ic_pause), getString(R.string.action_stop), service(ACTION_STOP)).build()
        else
            Notification.Action.Builder(
                icon(R.drawable.ic_play), getString(R.string.action_play),
                PendingIntent.getForegroundService(
                    this, 2, Intent(this, NoiseService::class.java).setAction(ACTION_PLAY), PendingIntent.FLAG_IMMUTABLE
                )
            ).build()
        val close = Notification.Action.Builder(icon(R.drawable.ic_close), getString(R.string.action_close), service(ACTION_CLOSE)).build()
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(
                when (state) {
                    State.ON -> getString(R.string.notif_playing, soundName())
                    State.FADING -> getString(R.string.notif_fading)
                    else -> getString(R.string.notif_paused)
                }
            )
            .setContentIntent(open)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(getColor(R.color.accent))
            .apply {
                if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
            .addAction(toggle)
            .addAction(close)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1))
            .build()
    }

    private fun soundName() = resources.getStringArray(R.array.sounds)[engine.sound]

    private fun icon(res: Int) = Icon.createWithResource(this, res)

    private fun service(action: String) = PendingIntent.getService(
        this, action.hashCode(), Intent(this, NoiseService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE
    )

    companion object {
        private const val CHANNEL = "noise"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_PLAY = "play"
        private const val ACTION_STOP = "stop"
        private const val ACTION_CLOSE = "close"
        private const val ACTION_SETTINGS = "settings"
        private const val PAUSED_KEEP_MS = 60 * 60 * 1000L
        const val KEY_SOUND = "sound"
        const val KEY_FADE_IN = "fade_in"
        const val KEY_FADE_OUT = "fade_out"
        const val KEY_VOLUME = "volume"
        private const val SPEAKER_BOOST = 2.5f // slider at max: about +8 dB
        const val KEY_SPEAKER_ONLY = "speaker_only"
        const val DEFAULT_SOUND = 4 // brown: the one the baby liked

        var state = State.OFF
            private set
        var listener: ((State) -> Unit)? = null

        fun prefs(context: Context) = context.getSharedPreferences("noise", Context.MODE_PRIVATE)

        fun start(context: Context) =
            context.startForegroundService(Intent(context, NoiseService::class.java).setAction(ACTION_PLAY))

        fun stop(context: Context) =
            context.startService(Intent(context, NoiseService::class.java).setAction(ACTION_STOP))

        /** Saves a setting; a running service picks it up at once. */
        fun set(context: Context, key: String, value: Int) {
            prefs(context).edit().putInt(key, value).apply()
            applyIfRunning(context)
        }

        fun set(context: Context, key: String, value: Boolean) {
            prefs(context).edit().putBoolean(key, value).apply()
            applyIfRunning(context)
        }

        private fun applyIfRunning(context: Context) {
            if (state != State.OFF)
                context.startService(Intent(context, NoiseService::class.java).setAction(ACTION_SETTINGS))
        }
    }
}
