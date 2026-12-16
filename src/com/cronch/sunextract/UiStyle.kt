// UiStyle.kt — SunFlasher look. 1.1.1 goes loud: animated
// gradient page background, rotating/pulsing sun, glowing
// primary buttons, pulsing LEDs, slide+fade tab transitions,
// 8 wild themes. The Animations setting gates ALL of it —
// crazy when on, calm (static gradients, no motion) when off.
// Layout stays strict underneath: 16dp page margins, 8dp grid,
// 48dp buttons, one type scale (20 title / 13 section /
// 14 body / 11-12 mono+caption).
package com.cronch.sunextract

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

object UiStyle {

    // Palette (graphite default). Vars, not vals — applyTheme swaps them.
    var BG_TOP: Int = 0xFF121212.toInt()
    var BG_BOTTOM: Int = 0xFF121212.toInt()
    var CARD: Int = 0xFF1E1E1E.toInt()
    var CARD_TOP: Int = 0xFF1E1E1E.toInt()
    var CARD_STROKE: Int = 0xFF333333.toInt()
    var TEXT: Int = 0xFFEEEEEE.toInt()
    var TEXT_DIM: Int = 0xFF9E9E9E.toInt()
    var ACCENT: Int = 0xFFFF9800.toInt()        // primary accent
    var ACCENT2: Int = 0xFFFF9800.toInt()       // gradient partner
    var ACCENT_PRESSED: Int = 0xFFEF6C00.toInt()
    var ON_ACCENT: Int = 0xFF1A1000.toInt()
    var CYAN: Int = 0xFF4FC3F7.toInt()          // link color
    var DANGER: Int = 0xFFC62828.toInt()
    var DANGER_PRESSED: Int = 0xFF8E0000.toInt()
    var GHOST: Int = 0xFF262626.toInt()
    var GHOST_PRESSED: Int = 0xFF333333.toInt()
    var GREEN: Int = 0xFF66BB6A.toInt()
    var AMBER: Int = 0xFFFFCA28.toInt()
    var RED: Int = 0xFFEF5350.toInt()
    var LED_OFF: Int = 0xFF616161.toInt()
    var LOG_BG: Int = 0xFF0A0A0A.toInt()
    var LOG_TEXT: Int = 0xFFBDBDBD.toInt()
    var INPUT_BG: Int = 0xFF181818.toInt()
    var INPUT_HINT: Int = 0xFF757575.toInt()
    var SUN_CORE: Int = 0xFFFFCC80.toInt()
    var SUN_MID: Int = 0xFFFF9800.toInt()
    var SUN_EDGE: Int = 0xFFEF6C00.toInt()

    var animationsEnabled: Boolean = true

    val THEMES = listOf(
        "graphite", "ember", "frost", "neon",
        "electric", "acid", "royal", "solar",
    )

    fun themeLabel(name: String): String =
        name.replaceFirstChar { it.uppercaseChar() }

    fun applyTheme(name: String) {
        when (name) {
            "ember" -> {
                BG_TOP = 0xFF1A0F08.toInt(); BG_BOTTOM = 0xFF0D0704.toInt()
                CARD = 0xFF26170E.toInt(); CARD_TOP = 0xFF26170E.toInt(); CARD_STROKE = 0xFF4A2C1A.toInt()
                TEXT = 0xFFFFEDE0.toInt(); TEXT_DIM = 0xFFC49B7E.toInt()
                ACCENT = 0xFFFF7043.toInt(); ACCENT2 = 0xFFFFCA28.toInt(); ACCENT_PRESSED = 0xFFE64A19.toInt()
                ON_ACCENT = 0xFF1F0A00.toInt(); CYAN = 0xFFFFD54F.toInt()
                GHOST = 0xFF33200F.toInt(); GHOST_PRESSED = 0xFF472C14.toInt()
                LOG_BG = 0xFF0D0603.toInt(); LOG_TEXT = 0xFFFFCCBC.toInt()
                INPUT_BG = 0xFF1E1209.toInt(); INPUT_HINT = 0xFF9A7B5F.toInt()
                SUN_CORE = 0xFFFFE0B2.toInt(); SUN_MID = 0xFFFF7043.toInt(); SUN_EDGE = 0xFFE64A19.toInt()
            }
            "frost" -> {
                BG_TOP = 0xFF0A1622.toInt(); BG_BOTTOM = 0xFF050B12.toInt()
                CARD = 0xFF132636.toInt(); CARD_TOP = 0xFF132636.toInt(); CARD_STROKE = 0xFF2C4A63.toInt()
                TEXT = 0xFFE8F6FF.toInt(); TEXT_DIM = 0xFF8FB4CC.toInt()
                ACCENT = 0xFF29B6F6.toInt(); ACCENT2 = 0xFF7E57C2.toInt(); ACCENT_PRESSED = 0xFF0288D1.toInt()
                ON_ACCENT = 0xFF00121F.toInt(); CYAN = 0xFF4DD0E1.toInt()
                GHOST = 0xFF1B3448.toInt(); GHOST_PRESSED = 0xFF25455E.toInt()
                LOG_BG = 0xFF04090F.toInt(); LOG_TEXT = 0xFFB3E5FC.toInt()
                INPUT_BG = 0xFF0E1E2E.toInt(); INPUT_HINT = 0xFF64879E.toInt()
                SUN_CORE = 0xFFE1F5FE.toInt(); SUN_MID = 0xFF29B6F6.toInt(); SUN_EDGE = 0xFF0277BD.toInt()
            }
            "neon" -> {
                BG_TOP = 0xFF160A24.toInt(); BG_BOTTOM = 0xFF07030F.toInt()
                CARD = 0xFF221038.toInt(); CARD_TOP = 0xFF221038.toInt(); CARD_STROKE = 0xFF4A2A72.toInt()
                TEXT = 0xFFFFE9FF.toInt(); TEXT_DIM = 0xFFC39BD8.toInt()
                ACCENT = 0xFFFF2E9E.toInt(); ACCENT2 = 0xFF00E5FF.toInt(); ACCENT_PRESSED = 0xFFC2187A.toInt()
                ON_ACCENT = 0xFF1F0014.toInt(); CYAN = 0xFF00E5FF.toInt()
                GHOST = 0xFF2E1750.toInt(); GHOST_PRESSED = 0xFF3E2070.toInt()
                LOG_BG = 0xFF0A0414.toInt(); LOG_TEXT = 0xFFF8BBD0.toInt()
                INPUT_BG = 0xFF1A0C30.toInt(); INPUT_HINT = 0xFF9A7BC0.toInt()
                SUN_CORE = 0xFFFFF59D.toInt(); SUN_MID = 0xFFFF2E9E.toInt(); SUN_EDGE = 0xFFAA00FF.toInt()
            }
            "electric" -> {
                BG_TOP = 0xFF060A2E.toInt(); BG_BOTTOM = 0xFF02030F.toInt()
                CARD = 0xFF0E1640.toInt(); CARD_TOP = 0xFF0E1640.toInt(); CARD_STROKE = 0xFF2A3A8F.toInt()
                TEXT = 0xFFE6EAFF.toInt(); TEXT_DIM = 0xFF93A5E8.toInt()
                ACCENT = 0xFF2979FF.toInt(); ACCENT2 = 0xFFD500F9.toInt(); ACCENT_PRESSED = 0xFF1565C0.toInt()
                ON_ACCENT = 0xFF000B24.toInt(); CYAN = 0xFF40C4FF.toInt()
                GHOST = 0xFF16215C.toInt(); GHOST_PRESSED = 0xFF1F2E78.toInt()
                LOG_BG = 0xFF03051A.toInt(); LOG_TEXT = 0xFFBBDEFB.toInt()
                INPUT_BG = 0xFF0A1136.toInt(); INPUT_HINT = 0xFF6E82C9.toInt()
                SUN_CORE = 0xFFB3E5FC.toInt(); SUN_MID = 0xFF2979FF.toInt(); SUN_EDGE = 0xFF6200EA.toInt()
            }
            "acid" -> {
                BG_TOP = 0xFF0C1A06.toInt(); BG_BOTTOM = 0xFF050D02.toInt()
                CARD = 0xFF17290B.toInt(); CARD_TOP = 0xFF17290B.toInt(); CARD_STROKE = 0xFF35551A.toInt()
                TEXT = 0xFFF1F8E9.toInt(); TEXT_DIM = 0xFFA5C48A.toInt()
                ACCENT = 0xFF76FF03.toInt(); ACCENT2 = 0xFF00E676.toInt(); ACCENT_PRESSED = 0xFF64DD17.toInt()
                ON_ACCENT = 0xFF0A1F00.toInt(); CYAN = 0xFFB2FF59.toInt()
                GHOST = 0xFF213A10.toInt(); GHOST_PRESSED = 0xFF2C4E16.toInt()
                LOG_BG = 0xFF060F02.toInt(); LOG_TEXT = 0xFFDCEDC8.toInt()
                INPUT_BG = 0xFF122208.toInt(); INPUT_HINT = 0xFF7A9A5C.toInt()
                SUN_CORE = 0xFFFFF9C4.toInt(); SUN_MID = 0xFF76FF03.toInt(); SUN_EDGE = 0xFF00C853.toInt()
            }
            "royal" -> {
                BG_TOP = 0xFF1B0F33.toInt(); BG_BOTTOM = 0xFF0B0618.toInt()
                CARD = 0xFF2A1A4D.toInt(); CARD_TOP = 0xFF2A1A4D.toInt(); CARD_STROKE = 0xFF4E3585.toInt()
                TEXT = 0xFFF3EFFF.toInt(); TEXT_DIM = 0xFFB3A3D9.toInt()
                ACCENT = 0xFFB388FF.toInt(); ACCENT2 = 0xFFFFD54F.toInt(); ACCENT_PRESSED = 0xFF7C4DFF.toInt()
                ON_ACCENT = 0xFF160A33.toInt(); CYAN = 0xFFFFD54F.toInt()
                GHOST = 0xFF382366.toInt(); GHOST_PRESSED = 0xFF48307F.toInt()
                LOG_BG = 0xFF0E0721.toInt(); LOG_TEXT = 0xFFE1D5FF.toInt()
                INPUT_BG = 0xFF211442.toInt(); INPUT_HINT = 0xFF8D7AB8.toInt()
                SUN_CORE = 0xFFFFF8E1.toInt(); SUN_MID = 0xFFFFD54F.toInt(); SUN_EDGE = 0xFF7C4DFF.toInt()
            }
            "solar" -> {
                BG_TOP = 0xFF201304.toInt(); BG_BOTTOM = 0xFF100A02.toInt()
                CARD = 0xFF31200A.toInt(); CARD_TOP = 0xFF31200A.toInt(); CARD_STROKE = 0xFF5C3D12.toInt()
                TEXT = 0xFFFFF8E1.toInt(); TEXT_DIM = 0xFFD9B87C.toInt()
                ACCENT = 0xFFFFD600.toInt(); ACCENT2 = 0xFFFF6D00.toInt(); ACCENT_PRESSED = 0xFFFFAB00.toInt()
                ON_ACCENT = 0xFF241A00.toInt(); CYAN = 0xFFFFECB3.toInt()
                GHOST = 0xFF422C0E.toInt(); GHOST_PRESSED = 0xFF573B14.toInt()
                LOG_BG = 0xFF120B02.toInt(); LOG_TEXT = 0xFFFFECB3.toInt()
                INPUT_BG = 0xFF281A06.toInt(); INPUT_HINT = 0xFFB08D4F.toInt()
                SUN_CORE = 0xFFFFFF8D.toInt(); SUN_MID = 0xFFFFD600.toInt(); SUN_EDGE = 0xFFFF6D00.toInt()
            }
            else -> { // graphite (default; also catches v1 "solar"/"mono" leftovers)
                BG_TOP = 0xFF161616.toInt(); BG_BOTTOM = 0xFF0B0B0B.toInt()
                CARD = 0xFF1E1E1E.toInt(); CARD_TOP = 0xFF1E1E1E.toInt(); CARD_STROKE = 0xFF3A3A3A.toInt()
                TEXT = 0xFFF5F5F5.toInt(); TEXT_DIM = 0xFFA8A8A8.toInt()
                ACCENT = 0xFFFF9800.toInt(); ACCENT2 = 0xFFFF5722.toInt(); ACCENT_PRESSED = 0xFFEF6C00.toInt()
                ON_ACCENT = 0xFF1A1000.toInt(); CYAN = 0xFF4FC3F7.toInt()
                GHOST = 0xFF2A2A2A.toInt(); GHOST_PRESSED = 0xFF383838.toInt()
                LOG_BG = 0xFF080808.toInt(); LOG_TEXT = 0xFFCCCCCC.toInt()
                INPUT_BG = 0xFF181818.toInt(); INPUT_HINT = 0xFF7D7D7D.toInt()
                SUN_CORE = 0xFFFFCC80.toInt(); SUN_MID = 0xFFFF9800.toInt(); SUN_EDGE = 0xFFEF6C00.toInt()
            }
        }
        bgDrawable = null // next pageBackground() rebuilds with new colors
    }

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density).roundToInt()

    fun font(ctx: Context): Typeface {
        return try {
            Typeface.createFromAsset(ctx.assets, "fonts/Exo2.ttf")
        } catch (_: Exception) {
            Typeface.DEFAULT
        }
    }

    fun monoFont(): Typeface = Typeface.MONOSPACE

    // ---------- animated page background ----------

    private var bgDrawable: GradientDrawable? = null
    private var bgAnimator: ValueAnimator? = null

    /**
     * Page background: vertical gradient BG_TOP -> BG_BOTTOM.
     * With animations on, the bottom color slowly breathes toward
     * a darkened ACCENT2 and back (9 s cycle). Call [refreshBgAnim]
     * after toggling animations; [stopBgAnim] on destroy.
     */
    fun pageBackground(): GradientDrawable {
        bgDrawable?.let { return it }
        val d = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(BG_TOP, BG_BOTTOM),
        )
        bgDrawable = d
        refreshBgAnim()
        return d
    }

    fun refreshBgAnim() {
        val d = bgDrawable ?: return
        bgAnimator?.cancel()
        bgAnimator = null
        if (!animationsEnabled) {
            d.colors = intArrayOf(BG_TOP, BG_BOTTOM)
            return
        }
        val glow = blend(BG_BOTTOM, ACCENT2, 0.45f)
        bgAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 9000
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                d.colors = intArrayOf(BG_TOP, blend(BG_BOTTOM, glow, f))
            }
            start()
        }
    }

    fun stopBgAnim() {
        bgAnimator?.cancel()
        bgAnimator = null
    }

    /** Linear blend of two ARGB colors, f in 0..1. */
    fun blend(a: Int, b: Int, f: Float): Int {
        fun ch(shift: Int): Int {
            val ca = (a ushr shift) and 0xFF
            val cb = (b ushr shift) and 0xFF
            return (ca + (cb - ca) * f).roundToInt().coerceIn(0, 255)
        }
        return Color.argb(0xFF, ch(16), ch(8), ch(0))
    }

    /** Card: solid fill + 1dp border + 12dp corners. */
    fun cardDrawable(radiusDp: Float = 12f, ctx: Context): GradientDrawable {
        return GradientDrawable().apply {
            setColor(CARD)
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setStroke(dp(ctx, 1f), CARD_STROKE)
        }
    }

    fun card(ctx: Context): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.VERTICAL
        l.background = cardDrawable(ctx = ctx)
        val p = dp(ctx, 16f)
        l.setPadding(p, p, p, p)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
        lp.bottomMargin = dp(ctx, 12f)
        l.layoutParams = lp
        return l
    }

    private fun buttonBg(
        ctx: Context, colors: IntArray, pressedColors: IntArray, stroke: Int? = null,
    ): StateListDrawable {
        fun grad(cs: IntArray) = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT, cs,
        ).apply {
            cornerRadius = dp(ctx, 10f).toFloat()
            if (stroke != null) setStroke(dp(ctx, 1f), stroke)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), grad(pressedColors))
            addState(intArrayOf(), grad(colors))
        }
    }

    private fun pressDip(v: View) {
        if (!animationsEnabled) return
        v.setOnTouchListener { view, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(70).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
    }

    private fun glow(v: View, color: Int) {
        if (!animationsEnabled) return
        v.elevation = dp(v.context, 6f).toFloat()
        v.outlineSpotShadowColor = color
        v.outlineAmbientShadowColor = color
    }

    private fun baseButton(ctx: Context, text: String): Button {
        val b = Button(ctx)
        b.text = text
        b.typeface = font(ctx)
        b.textSize = 14f
        b.isAllCaps = false
        b.stateListAnimator = null
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
        lp.topMargin = dp(ctx, 4f)
        lp.bottomMargin = dp(ctx, 4f)
        b.layoutParams = lp
        b.minHeight = dp(ctx, 48f)
        b.setPadding(dp(ctx, 16f), dp(ctx, 10f), dp(ctx, 16f), dp(ctx, 10f))
        pressDip(b)
        return b
    }

    /** Primary action: accent gradient + glow. One per card, ideally. */
    fun actionButton(ctx: Context, text: String, onClick: () -> Unit): Button {
        val b = baseButton(ctx, text)
        b.setTextColor(ON_ACCENT)
        b.background = buttonBg(
            ctx,
            intArrayOf(ACCENT, ACCENT2),
            intArrayOf(ACCENT_PRESSED, ACCENT),
        )
        glow(b, ACCENT)
        b.setOnClickListener { onClick() }
        return b
    }

    /** Secondary action: flat fill with border. */
    fun ghostButton(ctx: Context, text: String, onClick: () -> Unit): Button {
        val b = baseButton(ctx, text)
        b.setTextColor(TEXT)
        b.background = buttonBg(ctx, intArrayOf(GHOST, GHOST), intArrayOf(GHOST_PRESSED, GHOST_PRESSED), CARD_STROKE)
        b.setOnClickListener { onClick() }
        return b
    }

    /** Read-only ops: outlined, accent text. */
    fun queryButton(ctx: Context, text: String, onClick: () -> Unit): Button {
        val b = baseButton(ctx, text)
        b.setTextColor(ACCENT)
        b.background = buttonBg(
            ctx,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT),
            intArrayOf(GHOST_PRESSED, GHOST_PRESSED),
            CARD_STROKE,
        )
        b.setOnClickListener { onClick() }
        return b
    }

    /** Destructive: solid red. */
    fun dangerButton(ctx: Context, text: String, onClick: () -> Unit): Button {
        val b = baseButton(ctx, text)
        b.setTextColor(Color.WHITE)
        b.background = buttonBg(ctx, intArrayOf(DANGER, DANGER), intArrayOf(DANGER_PRESSED, DANGER_PRESSED))
        b.setOnClickListener { onClick() }
        return b
    }

    fun sectionTitle(ctx: Context, text: String): TextView {
        val t = TextView(ctx)
        t.text = text.uppercase()
        t.typeface = font(ctx)
        t.textSize = 12f
        t.letterSpacing = 0.14f
        t.setTextColor(TEXT_DIM)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
        lp.bottomMargin = dp(ctx, 8f)
        t.layoutParams = lp
        return t
    }

    fun bodyText(ctx: Context, text: String, dim: Boolean = false): TextView {
        val t = TextView(ctx)
        t.text = text
        t.typeface = font(ctx)
        t.textSize = 14f
        t.setTextColor(if (dim) TEXT_DIM else TEXT)
        t.setLineSpacing(0f, 1.3f)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
        lp.topMargin = dp(ctx, 4f)
        lp.bottomMargin = dp(ctx, 4f)
        t.layoutParams = lp
        return t
    }

    fun input(ctx: Context, hint: String): EditText {
        val e = EditText(ctx)
        e.hint = hint
        e.typeface = monoFont()
        e.textSize = 13f
        e.setTextColor(TEXT)
        e.setHintTextColor(INPUT_HINT)
        e.background = GradientDrawable().apply {
            setColor(INPUT_BG)
            cornerRadius = dp(ctx, 10f).toFloat()
            setStroke(dp(ctx, 1f), CARD_STROKE)
        }
        e.setPadding(dp(ctx, 14f), dp(ctx, 12f), dp(ctx, 14f), dp(ctx, 12f))
        e.minHeight = dp(ctx, 48f)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
        lp.topMargin = dp(ctx, 4f)
        lp.bottomMargin = dp(ctx, 4f)
        e.layoutParams = lp
        e.isSingleLine = true
        return e
    }

    /** Status LED: small colored dot view. */
    fun led(ctx: Context, color: Int): View {
        val v = View(ctx)
        val size = dp(ctx, 10f)
        v.layoutParams = LinearLayout.LayoutParams(size, size).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginEnd = dp(ctx, 10f)
        }
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        return v
    }

    fun setLed(v: View, color: Int) {
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }

    /**
     * Pulse an LED's alpha (scanning state). No-op when animations
     * are off (LED stays solid). Pair with [stopLedPulse].
     */
    fun pulseLed(v: View, color: Int) {
        setLed(v, color)
        stopLedPulse(v)
        if (!animationsEnabled) return
        val anim = ObjectAnimator.ofFloat(v, View.ALPHA, 1f, 0.3f, 1f).apply {
            duration = 700
            repeatCount = ObjectAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
        v.tag = anim
    }

    fun stopLedPulse(v: View) {
        (v.tag as? ObjectAnimator)?.cancel()
        v.tag = null
        v.alpha = 1f
    }

    /** Root pill: dot + label in a rounded chip. */
    fun pill(ctx: Context, text: String, dotColor: Int): LinearLayout {
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = GradientDrawable().apply {
            setColor(GHOST)
            cornerRadius = dp(ctx, 20f).toFloat()
            setStroke(dp(ctx, 1f), CARD_STROKE)
        }
        row.setPadding(dp(ctx, 12f), dp(ctx, 6f), dp(ctx, 14f), dp(ctx, 6f))
        row.addView(led(ctx, dotColor))
        val t = TextView(ctx)
        t.text = text
        t.typeface = font(ctx)
        t.textSize = 12f
        t.setTextColor(TEXT)
        row.addView(t)
        return row
    }

    /** Fade+rise entrance for a card. No-op when animations off. */
    fun enter(v: View, delayMs: Long = 0) {
        if (!animationsEnabled) return
        v.alpha = 0f
        v.translationY = dp(v.context, 16f).toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(260)
            .setStartDelay(delayMs)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    /**
     * Header sun: disc + ring + 8 rays. With animations on it
     * slowly rotates and pulses; off = static mark.
     */
    class SunView(ctx: Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var rotAnim: ObjectAnimator? = null
        private var pulseAnim: ObjectAnimator? = null

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (!animationsEnabled) return
            rotAnim = ObjectAnimator.ofFloat(this, View.ROTATION, 0f, 360f).apply {
                duration = 24000
                repeatCount = ObjectAnimator.INFINITE
                interpolator = LinearInterpolator()
                start()
            }
            pulseAnim = ObjectAnimator.ofFloat(this, View.SCALE_X, 0.94f, 1.06f, 0.94f).apply {
                duration = 1600
                repeatCount = ObjectAnimator.INFINITE
                start()
            }
            // Keep Y in lockstep with X.
            ObjectAnimator.ofFloat(this, View.SCALE_Y, 0.94f, 1.06f, 0.94f).apply {
                duration = 1600
                repeatCount = ObjectAnimator.INFINITE
                start()
            }
        }

        override fun onDetachedFromWindow() {
            rotAnim?.cancel(); rotAnim = null
            pulseAnim?.cancel(); pulseAnim = null
            rotation = 0f; scaleX = 1f; scaleY = 1f
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val r = minOf(width, height) / 2f
            // rays
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = r * 0.09f
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = SUN_EDGE
            for (i in 0 until 8) {
                val a = Math.PI * i / 4
                val r1 = r * 0.66f
                val r2 = r * 0.92f
                canvas.drawLine(
                    cx + (r1 * Math.cos(a)).toFloat(), cy + (r1 * Math.sin(a)).toFloat(),
                    cx + (r2 * Math.cos(a)).toFloat(), cy + (r2 * Math.sin(a)).toFloat(),
                    paint,
                )
            }
            // ring
            paint.strokeWidth = r * 0.10f
            paint.color = ACCENT
            canvas.drawCircle(cx, cy, r * 0.56f, paint)
            // disc
            paint.style = Paint.Style.FILL
            paint.color = SUN_MID
            canvas.drawCircle(cx, cy, r * 0.40f, paint)
            // hot core
            paint.color = SUN_CORE
            canvas.drawCircle(cx, cy, r * 0.20f, paint)
        }
    }

    /** Simple geometric tab icons, drawn on Canvas. Active = glow disc. */
    class TabIcon(ctx: Context, val kind: Int, var active: Boolean) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5f
            strokeCap = Paint.Cap.ROUND
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            if (active) {
                paint.style = Paint.Style.FILL
                paint.color = ACCENT
                paint.alpha = 46
                canvas.drawCircle(cx, cy, w * 0.48f, paint)
                paint.alpha = 255
            }
            paint.color = if (active) ACCENT else TEXT_DIM
            paint.style = Paint.Style.STROKE
            when (kind) {
                0 -> { // sun: circle + rays
                    canvas.drawCircle(cx, cy, w * 0.20f, paint)
                    for (i in 0 until 8) {
                        val a = Math.PI * i / 4
                        val r1 = w * 0.30f
                        val r2 = w * 0.42f
                        canvas.drawLine(
                            cx + (r1 * Math.cos(a)).toFloat(), cy + (r1 * Math.sin(a)).toFloat(),
                            cx + (r2 * Math.cos(a)).toFloat(), cy + (r2 * Math.sin(a)).toFloat(),
                            paint,
                        )
                    }
                }
                1 -> { // terminal: box + prompt
                    val r = android.graphics.RectF(w * 0.12f, h * 0.18f, w * 0.88f, h * 0.82f)
                    canvas.drawRoundRect(r, 6f, 6f, paint)
                    canvas.drawLine(w * 0.26f, h * 0.38f, w * 0.42f, h * 0.52f, paint)
                    canvas.drawLine(w * 0.42f, h * 0.52f, w * 0.26f, h * 0.66f, paint)
                    canvas.drawLine(w * 0.50f, h * 0.66f, w * 0.72f, h * 0.66f, paint)
                }
                2 -> { // bolt
                    val p = android.graphics.Path()
                    p.moveTo(w * 0.55f, h * 0.08f)
                    p.lineTo(w * 0.28f, h * 0.54f)
                    p.lineTo(w * 0.48f, h * 0.54f)
                    p.lineTo(w * 0.40f, h * 0.92f)
                    p.lineTo(w * 0.74f, h * 0.42f)
                    p.lineTo(w * 0.52f, h * 0.42f)
                    p.close()
                    paint.style = Paint.Style.FILL
                    canvas.drawPath(p, paint)
                }
                3 -> { // package: box
                    val r = android.graphics.RectF(w * 0.14f, h * 0.22f, w * 0.86f, h * 0.80f)
                    canvas.drawRoundRect(r, 6f, 6f, paint)
                    canvas.drawLine(w * 0.14f, h * 0.40f, w * 0.86f, h * 0.40f, paint)
                    canvas.drawLine(cx, h * 0.40f, cx, h * 0.80f, paint)
                }
                else -> { // dots (more)
                    paint.style = Paint.Style.FILL
                    for (i in 0 until 3) {
                        canvas.drawCircle(w * (0.26f + 0.24f * i), cy, w * 0.07f, paint)
                    }
                }
            }
        }
    }

    /** Thin indeterminate progress strip (animated when enabled). */
    class ProgressStrip(ctx: Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var phase = 0f
        private var animator: ValueAnimator? = null
        var active: Boolean = false
            set(value) {
                field = value
                visibility = if (value) VISIBLE else GONE
                if (value && animationsEnabled) startAnim() else {
                    animator?.cancel()
                    animator = null
                }
                invalidate()
            }

        private fun startAnim() {
            animator?.cancel()
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1100
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener {
                    phase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            paint.color = GHOST
            canvas.drawRect(0f, 0f, w, h, paint)
            if (!animationsEnabled) {
                paint.color = ACCENT
                canvas.drawRect(0f, 0f, w, h, paint)
                return
            }
            // Sweeping two-color segment.
            val segW = w * 0.35f
            val x = -segW + (w + segW) * phase
            val left = maxOf(0f, x)
            val right = minOf(w, x + segW)
            if (right > left) {
                val grad = android.graphics.LinearGradient(
                    left, 0f, right, 0f, ACCENT, ACCENT2,
                    android.graphics.Shader.TileMode.CLAMP,
                )
                paint.shader = grad
                canvas.drawRect(left, 0f, right, h, paint)
                paint.shader = null
            }
        }
    }
}
