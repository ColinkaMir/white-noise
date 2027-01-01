package io.github.colinkamir.whitenoise

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.tanh

/**
 * Generates noise sample by sample, so there is no loop and no seam.
 * Volume follows an envelope: slow rise on start, gentle fall on stop,
 * so neither end clicks. Sounds crossfade when switched.
 */
class NoiseEngine(private val onStopped: () -> Unit) {

    @Volatile var sound = 0          // 0 white … 6 rumble, see R.array.sounds
    @Volatile var fadeInS = 8f
    @Volatile var fadeOutS = 3f
    @Volatile var volume = 1f        // extra gain on top of the system volume; above 1 is a boost
    @Volatile var device: AudioDeviceInfo? = null // forced output (phone speaker), null = system choice
    @Volatile private var level = 0f // envelope target while playing
    @Volatile private var stopping = false
    private var thread: Thread? = null
    private val lock = Object()

    val isRunning get() = synchronized(lock) { thread != null }

    fun play(level: Float) = synchronized(lock) {
        this.level = level
        stopping = false
        if (thread == null) thread = Thread(::run, "noise").apply { start() }
    }

    fun setLevel(level: Float) { this.level = level }

    fun stop() { stopping = true }

    private fun run() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
        var routed = device
        var track = newTrack(routed)

        val left = Channel(0x9E3779B9.toInt())
        val right = Channel(0x7F4A7C15)
        val mix = FloatArray(SOUND_COUNT)
        val on = BooleanArray(SOUND_COUNT)
        val buf = FloatArray(BLOCK * 2)
        var env = 0f
        val blend = 1f / (BLEND_S * RATE)
        var vol = volume
        val volStep = 1f / (0.3f * RATE)

        while (true) {
            val d = device
            if (d != routed) {
                // Switching between media and speaker-only needs a track with other attributes.
                track.stop(); track.release()
                track = newTrack(d)
                routed = d
            }
            val target = if (stopping) 0f else level
            val v = volume
            val s = sound
            // A sound is audible while it is selected or still fading out after a switch.
            for (k in on.indices) on[k] = k == s || mix[k] > 0f
            val up = 1f / (fadeInS * RATE)
            val down = 1f / (fadeOutS * RATE)
            for (i in 0 until BLOCK) {
                env = if (env < target) minOf(target, env + up) else maxOf(target, env - down)
                for (k in mix.indices) {
                    if (!on[k]) continue
                    val t = if (k == s) 1f else 0f
                    mix[k] = if (mix[k] < t) minOf(t, mix[k] + blend) else maxOf(t, mix[k] - blend)
                }
                vol = if (vol < v) minOf(v, vol + volStep) else maxOf(v, vol - volStep)
                val g = env * env * vol * MASTER // squared ramp sounds even to the ear
                buf[2 * i] = soften(g * left.next(mix, on))
                buf[2 * i + 1] = soften(g * right.next(mix, on))
            }
            track.write(buf, 0, buf.size, AudioTrack.WRITE_BLOCKING)
            if (env == 0f && stopping) {
                synchronized(lock) {
                    if (stopping) {
                        thread = null
                        track.stop(); track.release()
                        onStopped()
                        return
                    }
                }
            }
        }
    }

    /** Linear up to ±0.7, then rounds peaks off smoothly below ±1, so a boosted noise never clips. */
    private fun soften(x: Float): Float {
        val a = abs(x)
        if (a <= KNEE) return x
        val y = KNEE + (1 - KNEE) * tanh((a - KNEE) / (1 - KNEE))
        return if (x < 0) -y else y
    }

    /**
     * A playing track. Pinned to [speaker], it is tagged as accessibility audio: Android honours a
     * forced route only when every active player of the same kind asks for one, and music or video
     * in headphones are "media", so a media-tagged noise would be pulled back to the headphones.
     */
    private fun newTrack(speaker: AudioDeviceInfo?): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder()
            .setAudioAttributes(if (speaker != null) ATTRS_SPEAKER else ATTRS)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, RATE * 2 * 4 / 4)) // ~250 ms
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .apply { setPreferredDevice(speaker); play() }
    }

    /**
     * One channel of every sound, from bright to dark. White is xorshift, pink is
     * Paul Kellet's filter, brown a leaky integrator; the rest are low-passed
     * versions of those. Gains bring all to the same RMS (measured offline).
     */
    private class Channel(private var seed: Int) {
        private var b0 = 0f; private var b1 = 0f; private var b2 = 0f; private var b3 = 0f
        private var b4 = 0f; private var b5 = 0f; private var b6 = 0f
        private var brown = 0f
        private var soft = 0f; private var deep = 0f; private var r1 = 0f; private var r2 = 0f

        /** [on] says which sounds are audible; only the filters they need are computed. */
        fun next(mix: FloatArray, on: BooleanArray): Float {
            seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
            val w = (seed shr 8) * (1f / 8388608f)
            var out = mix[0] * w * 0.26f
            if (on[1]) { soft += A_SOFT * (w - soft); out += mix[1] * soft * 0.72f }
            var pink = 0f
            if (on[2] || on[3]) {
                b0 = 0.99886f * b0 + w * 0.0555179f; b1 = 0.99332f * b1 + w * 0.0750759f
                b2 = 0.96900f * b2 + w * 0.1538520f; b3 = 0.86650f * b3 + w * 0.3104856f
                b4 = 0.55000f * b4 + w * 0.5329522f; b5 = -0.7616f * b5 - w * 0.0168980f
                pink = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362f) * 0.085f
                b6 = w * 0.115926f
                out += mix[2] * pink
            }
            if (on[3] || on[4] || on[5] || on[6]) {
                brown = (brown + 0.02f * w) / 1.02f
                val br = brown * 2.6f
                out += mix[3] * (pink + br) * 0.6f + mix[4] * br
                if (on[5]) { deep += A_DEEP * (brown - deep); out += mix[5] * deep * 3.05f }
                if (on[6]) {
                    r1 += A_RUMBLE * (brown - r1); r2 += A_RUMBLE * (r1 - r2)
                    out += mix[6] * r2 * 3.88f
                }
            }
            return out
        }
    }

    companion object {
        const val SOUND_COUNT = 7 // names: R.array.sounds, from bright to dark
        val FADE_IN = listOf(3, 8, 15, 30, 60)
        val FADE_OUT = listOf(1, 3, 8, 15, 30)
        const val RATE = 48000
        const val BLOCK = 1024
        const val BLEND_S = 1.5f
        const val MASTER = 1.3f // RMS ≈ 0.2 of full scale, peaks stay below 0.9
        private const val KNEE = 0.7f
        private fun lowpass(hz: Double) = (1 - exp(-2 * PI * hz / RATE)).toFloat()
        private val A_SOFT = lowpass(2000.0)
        private val A_DEEP = lowpass(400.0)
        private val A_RUMBLE = lowpass(200.0)
        val ATTRS: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        private val ATTRS_SPEAKER: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }
}
