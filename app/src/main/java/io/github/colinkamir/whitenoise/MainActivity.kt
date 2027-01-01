package io.github.colinkamir.whitenoise

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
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
import android.view.WindowInsets
import android.view.ViewGroup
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
        // Dark by default, since it is used at night. Only once: afterwards the system keeps the user's choice.
        val prefs = NoiseService.prefs(this)
        if (Build.VERSION.SDK_INT >= 31 && !prefs.getBoolean(KEY_THEME_SET, false)) {
            prefs.edit().putBoolean(KEY_THEME_SET, true).apply()
            getSystemService(UiModeManager::class.java).setApplicationNightMode(UiModeManager.MODE_NIGHT_YES)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(48), dp(16), dp(24)) // replaced by system bar insets below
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
        root.addView(button, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(24); bottomMargin = dp(16)
        })
        hint = TextView(this).apply {
            textSize = 16f
            setTextColor(getColor(R.color.muted))
            gravity = Gravity.CENTER
        }
        root.addView(hint)

        val sounds = resources.getStringArray(R.array.sounds).toList()
        val seconds = { s: Int -> getString(R.string.seconds, s) }
        chooser(root, getString(R.string.label_sound), sounds, NoiseService.KEY_SOUND, NoiseService.DEFAULT_SOUND)
        speakerSection(root)
        chooser(root, getString(R.string.label_fade_in), NoiseEngine.FADE_IN.map(seconds), NoiseService.KEY_FADE_IN, 8, NoiseEngine.FADE_IN)
        chooser(root, getString(R.string.label_fade_out), NoiseEngine.FADE_OUT.map(seconds), NoiseService.KEY_FADE_OUT, 3, NoiseEngine.FADE_OUT)

        val screen = FrameLayout(this)
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }
        // If the content is taller than the screen, shrink the big button by the overflow.
        scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val overflow = root.height - scroll.height
            if (overflow > 0) button.shrinkBy(overflow, dp(110))
        }
        screen.addView(scroll)
        val toggle = if (Build.VERSION.SDK_INT >= 31) themeToggle().also {
            screen.addView(it, FrameLayout.LayoutParams(dp(48), dp(48)).apply {
                gravity = Gravity.TOP or Gravity.END; topMargin = dp(40); marginEnd = dp(12)
            })
        } else null
        val info = ImageView(this).apply {
            setImageResource(R.drawable.ic_info)
            setColorFilter(getColor(R.color.muted))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = getString(R.string.safety_title)
            setOnClickListener { showSafety() }
        }
        screen.addView(info, FrameLayout.LayoutParams(dp(48), dp(48)).apply {
            gravity = Gravity.TOP or Gravity.START; topMargin = dp(40); marginStart = dp(12)
        })
        // The app draws under the status and navigation bars (edge-to-edge): keep clear of both.
        screen.setOnApplyWindowInsetsListener { _, insets ->
            val top: Int; val bottom: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                top = bars.top; bottom = bars.bottom
            } else @Suppress("DEPRECATION") {
                top = insets.systemWindowInsetTop; bottom = insets.systemWindowInsetBottom
            }
            root.setPadding(dp(16), top + dp(16), dp(16), bottom + dp(24))
            for (corner in listOfNotNull(toggle, info)) {
                (corner.layoutParams as FrameLayout.LayoutParams).topMargin = top + dp(4); corner.requestLayout()
            }
            insets
        }
        setContentView(screen)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    /**
     * Chips that store one int setting, wrapping to more lines when needed.
     * Chip i stores values[i] when given, otherwise its position i.
     */
    private fun chooser(
        root: LinearLayout, title: String?, labels: List<String>,
        key: String, default: Int, values: List<Int>? = null,
    ) {
        if (title != null) root.addView(TextView(this).apply {
            text = title
            textSize = 13f
            setTextColor(getColor(R.color.muted))
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14); bottomMargin = dp(4) })
        val row = FlowRow(this)
        val chips = labels.mapIndexed { i, label ->
            val value = values?.get(i) ?: i
            TextView(this).apply {
                text = label
                textSize = 14f
                setPadding(dp(14), dp(6), dp(14), dp(6))
                setOnClickListener {
                    NoiseService.set(this@MainActivity, key, value)
                    groups.forEach { it() }
                }
                tag = value
            }
        }
        chips.forEach { row.addView(it, ViewGroup.MarginLayoutParams(-2, -2).apply { setMargins(dp(3), dp(2), dp(3), dp(2)) }) }
        root.addView(row, LinearLayout.LayoutParams(-1, -2))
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

    /** Safe-use advice: distance from the crib and volume. */
    private fun showSafety() {
        AlertDialog.Builder(this)
            .setTitle(R.string.safety_title)
            .setMessage(getString(R.string.safety_text) + "\n\n" + getString(R.string.safety_source))
            .setPositiveButton(R.string.close, null)
            .show()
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
            setPadding(dp(16), dp(6), dp(16), dp(6))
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
        val volumeRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(volumeLabel)
            addView(volume, LinearLayout.LayoutParams(dp(180), -2))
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
            hint.visibility = show; volumeRow.visibility = show
        }
        toggle.setOnClickListener {
            NoiseService.set(this, NoiseService.KEY_SPEAKER_ONLY, !prefs.getBoolean(NoiseService.KEY_SPEAKER_ONLY, false))
            render()
        }
        root.addView(toggle, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14) })
        root.addView(hint, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        root.addView(volumeRow, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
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

    private companion object {
        const val KEY_THEME_SET = "theme_set"
    }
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

    private var maxSize = (220 * context.resources.displayMetrics.density).toInt()

    /** Makes the button smaller by [px], not below [min]. */
    fun shrinkBy(px: Int, min: Int) {
        val next = maxOf(min, height - px)
        if (next < maxSize) { maxSize = next; post { requestLayout() } }
    }

    init { isClickable = true; isFocusable = true }

    /** Square, as wide as the space allows, up to 220dp (less after [shrinkBy]). */
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        fun limit(spec: Int) = if (MeasureSpec.getMode(spec) == MeasureSpec.UNSPECIFIED) maxSize else MeasureSpec.getSize(spec)
        val size = minOf(limit(widthSpec), limit(heightSpec), maxSize)
        setMeasuredDimension(size, size)
    }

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

/** Lays children out in centered lines, wrapping to the next line when a line is full. */
private class FlowRow(context: Context) : ViewGroup(context) {

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        var lineWidth = 0; var lineHeight = 0; var height = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            measureChildWithMargins(c, widthSpec, 0, heightSpec, 0)
            val lp = c.layoutParams as MarginLayoutParams
            val w = c.measuredWidth + lp.leftMargin + lp.rightMargin
            val h = c.measuredHeight + lp.topMargin + lp.bottomMargin
            if (lineWidth + w > width && lineWidth > 0) { height += lineHeight; lineWidth = 0; lineHeight = 0 }
            lineWidth += w; lineHeight = maxOf(lineHeight, h)
        }
        setMeasuredDimension(width, height + lineHeight)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        var start = 0; var top = 0
        while (start < childCount) {
            // collect one line
            var end = start; var lineWidth = 0; var lineHeight = 0
            while (end < childCount) {
                val c = getChildAt(end); val lp = c.layoutParams as MarginLayoutParams
                val w = c.measuredWidth + lp.leftMargin + lp.rightMargin
                if (lineWidth + w > width && end > start) break
                lineWidth += w; lineHeight = maxOf(lineHeight, c.measuredHeight + lp.topMargin + lp.bottomMargin); end++
            }
            var x = (width - lineWidth) / 2
            for (i in start until end) {
                val c = getChildAt(i); val lp = c.layoutParams as MarginLayoutParams
                c.layout(x + lp.leftMargin, top + lp.topMargin, x + lp.leftMargin + c.measuredWidth, top + lp.topMargin + c.measuredHeight)
                x += c.measuredWidth + lp.leftMargin + lp.rightMargin
            }
            top += lineHeight; start = end
        }
    }

    override fun generateLayoutParams(attrs: android.util.AttributeSet?) = MarginLayoutParams(context, attrs)
    override fun generateDefaultLayoutParams() = MarginLayoutParams(-2, -2)
    override fun checkLayoutParams(p: LayoutParams?) = p is MarginLayoutParams
}
