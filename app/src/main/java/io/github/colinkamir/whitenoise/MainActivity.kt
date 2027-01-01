package io.github.colinkamir.whitenoise

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var button: PlayButton
    private lateinit var hint: TextView
    private val groups = mutableListOf<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(56), dp(16), dp(32))
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 30f
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            setTextColor(getColor(R.color.text))
            gravity = Gravity.CENTER
        })
        button = PlayButton(this).apply {
            setOnClickListener { toggle() }
            contentDescription = getString(R.string.toggle_desc)
        }
        root.addView(button, LinearLayout.LayoutParams(dp(220), dp(220)).apply {
            topMargin = dp(32); bottomMargin = dp(20)
        })
        hint = TextView(this).apply {
            textSize = 16f
            setTextColor(getColor(R.color.muted))
            gravity = Gravity.CENTER
        }
        root.addView(hint)

        val sounds = resources.getStringArray(R.array.sounds).toList()
        val seconds = { s: Int -> getString(R.string.seconds, s) }
        chooser(root, getString(R.string.label_sound), sounds.take(4), 0, NoiseService.KEY_SOUND, NoiseService.DEFAULT_SOUND)
        chooser(root, null, sounds.drop(4), 4, NoiseService.KEY_SOUND, NoiseService.DEFAULT_SOUND)
        speakerSection(root)
        chooser(root, getString(R.string.label_fade_in), NoiseEngine.FADE_IN.map(seconds), 0, NoiseService.KEY_FADE_IN, 8, NoiseEngine.FADE_IN)
        chooser(root, getString(R.string.label_fade_out), NoiseEngine.FADE_OUT.map(seconds), 0, NoiseService.KEY_FADE_OUT, 3, NoiseEngine.FADE_OUT)

        val screen = FrameLayout(this)
        screen.addView(ScrollView(this).apply { isFillViewport = true; addView(root) })
        if (Build.VERSION.SDK_INT >= 31) screen.addView(themeToggle(), FrameLayout.LayoutParams(dp(48), dp(48)).apply {
            gravity = Gravity.TOP or Gravity.END; topMargin = dp(40); marginEnd = dp(12)
        })
        setContentView(screen)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    /**
     * A row of chips that stores one int setting. Chip i stores values[i] when given,
     * otherwise its position offset + i (so a list can be split over several rows).
     */
    private fun chooser(
        root: LinearLayout, title: String?, labels: List<String>, offset: Int,
        key: String, default: Int, values: List<Int>? = null,
    ) {
        if (title != null) root.addView(TextView(this).apply {
            text = title
            textSize = 13f
            setTextColor(getColor(R.color.muted))
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(28); bottomMargin = dp(8) })
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
        val chips = labels.mapIndexed { i, label ->
            val value = values?.get(i) ?: (offset + i)
            TextView(this).apply {
                text = label
                textSize = 14f
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener {
                    NoiseService.set(this@MainActivity, key, value)
                    groups.forEach { it() }
                }
                tag = value
            }
        }
        chips.forEach { row.addView(it, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }) }
        root.addView(row)
        val render = {
            val selected = NoiseService.prefs(this).getInt(key, default)
            chips.forEach { chip ->
                val on = chip.tag == selected
                chip.setTextColor(getColor(if (on) R.color.accent_dark else R.color.muted))
                chip.background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(getColor(if (on) R.color.cream else R.color.bg))
                    setStroke(dp(1), getColor(if (on) R.color.accent else R.color.border))
                }
            }
        }
        groups += render
        render()
    }

    /** Sun in dark mode, moon in light: switches this app's theme; the system remembers the choice. */
    @android.annotation.TargetApi(31)
    private fun themeToggle(): ImageView {
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return ImageView(this).apply {
            setImageResource(if (dark) R.drawable.ic_sun else R.drawable.ic_moon)
            setColorFilter(getColor(R.color.muted))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = getString(if (dark) R.string.theme_light else R.string.theme_dark)
            setOnClickListener {
                getSystemService(UiModeManager::class.java).setApplicationNightMode(
                    if (dark) UiModeManager.MODE_NIGHT_NO else UiModeManager.MODE_NIGHT_YES
                )
            }
        }
    }

    /**
     * "Phone speaker only": the noise stays on the speaker while headphones are free for other apps.
     * Volume keys then drive the headphones, so the noise gets its own slider.
     */
    private fun speakerSection(root: LinearLayout) {
        val prefs = NoiseService.prefs(this)
        val toggle = TextView(this).apply {
            text = getString(R.string.speaker_only)
            textSize = 14f
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val hint = TextView(this).apply {
            text = getString(R.string.speaker_hint)
            textSize = 13f
            setTextColor(getColor(R.color.muted))
            gravity = Gravity.CENTER
        }
        val volumeLabel = TextView(this).apply {
            text = getString(R.string.volume)
            textSize = 13f
            setTextColor(getColor(R.color.muted))
            gravity = Gravity.CENTER
        }
        val volume = SeekBar(this).apply {
            max = 100
            progress = prefs.getInt(NoiseService.KEY_VOLUME, 100)
            progressTintList = ColorStateList.valueOf(getColor(R.color.accent))
            thumbTintList = ColorStateList.valueOf(getColor(R.color.accent))
            contentDescription = getString(R.string.volume)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) NoiseService.set(this@MainActivity, NoiseService.KEY_VOLUME, value)
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        val render = {
            val on = prefs.getBoolean(NoiseService.KEY_SPEAKER_ONLY, false)
            toggle.setTextColor(getColor(if (on) R.color.accent_dark else R.color.muted))
            toggle.background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(getColor(if (on) R.color.cream else R.color.bg))
                setStroke(dp(1), getColor(if (on) R.color.accent else R.color.border))
            }
            val show = if (on) View.VISIBLE else View.GONE
            hint.visibility = show; volumeLabel.visibility = show; volume.visibility = show
        }
        toggle.setOnClickListener {
            NoiseService.set(this, NoiseService.KEY_SPEAKER_ONLY, !prefs.getBoolean(NoiseService.KEY_SPEAKER_ONLY, false))
            render()
        }
        root.addView(toggle, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(20) })
        root.addView(hint, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        root.addView(volumeLabel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        root.addView(volume, LinearLayout.LayoutParams(dp(280), -2).apply { topMargin = dp(4) })
        render()
    }

    override fun onStart() {
        super.onStart()
        NoiseService.listener = { runOnUiThread { render(it) } }
        render(NoiseService.state)
    }

    override fun onStop() {
        NoiseService.listener = null
        super.onStop()
    }

    private fun toggle() {
        if (NoiseService.state == NoiseService.State.ON) NoiseService.stop(this) else NoiseService.start(this)
    }

    private fun render(s: NoiseService.State) {
        button.on = s == NoiseService.State.ON
        hint.text = when (s) {
            NoiseService.State.ON -> getString(R.string.hint_playing)
            NoiseService.State.FADING -> getString(R.string.hint_fading)
            else -> getString(R.string.hint_start)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

/** Big round button: outlined with a play mark when off, filled accent with soft breathing when on. */
private class PlayButton(context: Context) : View(context) {
    private val accent = context.getColor(R.color.accent)
    private val cream = context.getColor(R.color.cream)
    private val onAccent = context.getColor(R.color.on_accent)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var breath = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 4000
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { breath = it.animatedValue as Float; invalidate() }
    }

    var on = false
        set(v) {
            if (field == v) return
            field = v
            if (v) anim.start() else { anim.cancel(); breath = 0f }
            invalidate()
        }

    init { isClickable = true; isFocusable = true }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = minOf(cx, cy) * 0.86f
        if (on) {
            fill.style = Paint.Style.FILL
            fill.color = accent; fill.alpha = (40 * (1 - breath) + 20).toInt()
            canvas.drawCircle(cx, cy, r * (1f + 0.14f * breath), fill)
            fill.alpha = 255
            canvas.drawCircle(cx, cy, r, fill)
            icon.color = onAccent
            val s = r * 0.32f; val w = s * 0.32f
            canvas.drawRoundRect(cx - s * 0.75f - w / 2, cy - s, cx - s * 0.75f + w / 2, cy + s, w / 2, w / 2, icon)
            canvas.drawRoundRect(cx + s * 0.75f - w / 2, cy - s, cx + s * 0.75f + w / 2, cy + s, w / 2, w / 2, icon)
        } else {
            fill.style = Paint.Style.FILL; fill.color = cream
            canvas.drawCircle(cx, cy, r, fill)
            fill.style = Paint.Style.STROKE; fill.color = accent; fill.strokeWidth = r * 0.03f
            canvas.drawCircle(cx, cy, r, fill)
            icon.color = accent
            icon.style = Paint.Style.FILL
            icon.strokeJoin = Paint.Join.ROUND
            val s = r * 0.34f
            path.reset()
            path.moveTo(cx - s * 0.7f, cy - s); path.lineTo(cx + s, cy); path.lineTo(cx - s * 0.7f, cy + s); path.close()
            canvas.drawPath(path, icon)
        }
    }
}
