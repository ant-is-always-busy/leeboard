package dev.leeboard

import android.animation.Animator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.BounceInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The keyboard itself: a toolbar on top and five rows of keys, built in code so the whole layout
 * lives in one file. It is drawn as a doodle on dotted paper: every key is a wobbly ink outline,
 * tilted a little, with a hard shadow. Yellow highlighter marks the keys that are not letters and
 * chilli red is kept for the return key and for LeeBoard's own scribbles.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(
    context: Context,
    private val listener: Listener,
    /** Where the keyboard's words come from: a context in the language the user chose for the app. */
    private val strings: Context = context,
) : LinearLayout(context) {

    interface Listener {
        fun onText(text: String)
        fun onBackspace()
        fun onEnter()
        fun onSuggestion(word: String)
        fun onUndoSwap()
        fun onTogglePause()
        fun onCycleIntensity()
        fun onCycleWord()
        fun onHide()
        fun onSwitchKeyboard()
    }

    private enum class Layer { BASE, SHIFT, NUMBERS }

    /** A key and what it does: when tapped, when held, and whether holding it does the tap again and again. */
    private class Key(val view: View, val onClick: () -> Unit, val onHold: (() -> Unit)?, val repeats: Boolean)

    /** A key with a finger on it, the [pointer]. [type] is what lifting the finger does. */
    private class Press(val key: Key, val pointer: Int, var type: () -> Unit)

    /**
     * The rows of keys. Every touch on them comes here and not to the key under it, so that the
     * keyboard can follow each finger itself: which key it is on, or nearest to, and when it lifts.
     */
    private inner class KeyRows(context: Context) : LinearLayout(context) {
        override fun onInterceptTouchEvent(event: MotionEvent): Boolean = true

        // A click is not something this view has: each key answers a screen reader's click itself.
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            touched(event)
            return true
        }
    }

    private data class Idle(val label: String, val level: Int, val levels: Int, val word: String, val paused: Boolean)

    private val kit = DoodleKit(context)

    /** The colour of the paper the keys lie on. */
    val paper = kit.paper
    private val ink = kit.ink
    private val keyColor = kit.card
    private val highlighter = kit.highlighter
    private val highlighterInk = kit.highlighterInk
    private val red = kit.red
    private val white = 0xFFFFFFFF.toInt()
    private val chalk = 0xFFFBF7EC.toInt()
    private val blackboard = 0xFF1B1B1F.toInt()

    /**
     * True on a phone turned on its side. Five rows of full-size keys would leave no room there
     * for what is being typed, so everything is squeezed until the keyboard takes a little over
     * half the screen.
     */
    private val cramped = resources.configuration.screenHeightDp < 480
    private val toolbarHeight = kit.dp(if (cramped) 36 else 48)

    /** The space above and below each key. */
    private val rowGap = kit.dp(if (cramped) 2 else 3)
    private val keyHeight: Int = run {
        if (!cramped) return@run kit.dp(FULL_KEY)
        val forRows = resources.configuration.screenHeightDp * 0.58f - 36 - 14
        kit.dp((forRows / 5 - 4).toInt().coerceIn(28, FULL_KEY))
    }

    /** How much smaller text is drawn on squeezed keys. */
    private val squeeze = maxOf(keyHeight / kit.dp(FULL_KEY).toFloat(), 0.8f)

    /**
     * What text sizes are multiplied by. Text follows the system's font size only so far: a key
     * cannot grow with its label, and letters any larger were cut off at the bottom.
     */
    private val textScale = minOf(resources.configuration.fontScale, 1.3f) * squeeze
    private val keyTextScale = minOf(resources.configuration.fontScale, 1.15f) * squeeze

    private val toolbar = LinearLayout(context)
    private val rows = KeyRows(context)
    private var layer = Layer.BASE
    private val timer = Handler(Looper.getMainLooper())

    /** What the toolbar shows while nothing is happening, or null while it shows something else. */
    private var idle: Idle? = null

    /** The key being pressed, until it has typed. */
    private var press: Press? = null

    /** The keys of the layer on show. Each takes its tilt and its corners from its place in line. */
    private val keys = ArrayList<Key>()

    /** Strokes on the toolbar that are still being drawn. They stop when the toolbar is replaced. */
    private val drawing = ArrayList<Animator>()
    private val density = resources.displayMetrics.density

    init {
        orientation = VERTICAL
        background = kit.paperBackground()
        setPadding(0, dp(4), 0, dp(8))
        clipChildren = false
        // The keyboard is drawn behind the navigation bar, and on a phone turned on its side
        // beside the camera cut-out: the keys have to stop short of both.
        setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout())
                setPadding(bars.left, dp(4), bars.right, dp(8) + bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                setPadding(insets.systemWindowInsetLeft, dp(4), insets.systemWindowInsetRight, dp(8) + insets.systemWindowInsetBottom)
            }
            insets
        }

        toolbar.orientation = HORIZONTAL
        toolbar.gravity = Gravity.CENTER_VERTICAL
        toolbar.setPadding(dp(6), 0, dp(6), 0)
        toolbar.clipChildren = false
        addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, toolbarHeight))

        rows.orientation = VERTICAL
        rows.setPadding(dp(3), dp(2), dp(3), 0)
        rows.clipChildren = false
        rows.clipToPadding = false
        addView(rows, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        buildRows()
    }

    // ---------------------------------------------------------------- toolbar states

    /**
     * @param intensityLevel index of the current level, out of [intensityLevels].
     * @param word the spelling LeeBoard is writing its favourite word in.
     */
    fun showIdle(intensityLabel: String, intensityLevel: Int, intensityLevels: Int, word: String, paused: Boolean) {
        // This is asked for after almost every key: only rebuild the toolbar when it would change.
        val next = Idle(intensityLabel, intensityLevel, intensityLevels, word, paused)
        val before = idle
        if (next == before) return
        idle = next
        clearToolbar()
        toolbar.addView(logo())
        if (paused) {
            val note = label(str(R.string.kb_paused), 16f, ink)
            note.setPadding(dp(6), 0, 0, 0)
            toolbar.addView(note, weighted())
            toolbar.addView(iconButton(R.drawable.ic_play, str(R.string.kb_resume), white, red) { listener.onTogglePause() })
        } else {
            // A chip that has just been tapped answers: the dots fill up again one by one, the
            // word turns over to its new spelling.
            val tapped = before != null && !before.paused && moves()
            toolbar.addView(intensityChip(intensityLabel, intensityLevel, intensityLevels, counts = tapped && before?.level != intensityLevel))
            val wordChip = label(word, 15f, ink, bold = true)
            wordChip.contentDescription = strings.getString(R.string.kb_word, word)
            toolbar.addView(asChip(wordChip, 1, 1.5f) { listener.onCycleWord() })
            if (tapped && before?.word != word) {
                wordChip.rotationX = 90f
                wordChip.animate().rotationX(0f).setDuration(280).setInterpolator(OvershootInterpolator(2f))
            }
            toolbar.addView(View(context), weighted())
            toolbar.addView(iconButton(R.drawable.ic_pause, str(R.string.kb_pause), ink, null) { listener.onTogglePause() })
        }
        toolbar.addView(iconButton(R.drawable.ic_hide, str(R.string.kb_hide), ink, null) { listener.onHide() })
    }

    /**
     * After a swap: the original word scribbled out, an arrow to [word] circled in red, and an
     * undo button. Tapping the scribbled word undoes the swap too.
     */
    fun showSwap(original: String, word: String) {
        idle = null
        clearToolbar()

        val was = label(original, 18f, ink)
        was.ellipsize = TextUtils.TruncateAt.END
        was.maxWidth = dp(120)
        was.minHeight = toolbarHeight - dp(8)
        was.gravity = Gravity.CENTER_VERTICAL
        was.setPadding(dp(4), dp(4), dp(4), dp(4))
        // The scribble is drawn behind the word, so the word it crosses out can still be read.
        val strike = PenDrawable(PenDrawable.Stroke.STRIKE, red, density)
        was.background = InsetDrawable(strike, 0, dp(8), 0, dp(7))
        was.contentDescription = strings.getString(R.string.kb_undo_swap, original)
        was.setOnClickListener { listener.onUndoSwap() }
        val wasParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        wasParams.marginStart = dp(4)
        toolbar.addView(was, wasParams)

        val arrow = ImageView(context)
        val shaft = PenDrawable(PenDrawable.Stroke.ARROW, ink, density)
        arrow.setImageDrawable(shaft)
        val arrowParams = LinearLayout.LayoutParams(dp(34), dp(16))
        arrowParams.setMargins(dp(6), 0, dp(4), 0)
        toolbar.addView(arrow, arrowParams)

        val now = label(word, 19f, ink, bold = true)
        now.setPadding(dp(13), dp(5), dp(13), dp(5))
        val ring = PenDrawable(PenDrawable.Stroke.RING, red, density)
        now.background = ring
        toolbar.addView(now)

        toolbar.addView(View(context), weighted())

        val undo = LinearLayout(context)
        undo.orientation = HORIZONTAL
        undo.gravity = Gravity.CENTER
        undo.contentDescription = strings.getString(R.string.kb_undo_swap, original)
        val loop = ImageView(context)
        loop.setImageDrawable(tinted(R.drawable.ic_undo, highlighterInk))
        undo.addView(loop, LinearLayout.LayoutParams(dp(20), dp(20)))
        val caption = label(str(R.string.kb_undo), 17f, highlighterInk)
        caption.setPadding(dp(5), 0, 0, 0)
        undo.addView(caption)
        undo.setPadding(dp(10), 0, dp(12), dp(3))
        undo.background = doodle(highlighter, 0)
        undo.rotation = -1.5f
        undo.setOnClickListener { listener.onUndoSwap() }
        val undoParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, toolbarHeight - dp(8))
        undoParams.marginEnd = dp(4)
        toolbar.addView(undo, undoParams)

        // In the order a hand would do it: cross the word out, draw the arrow, write the new
        // word, ring it.
        if (moves()) {
            draw(strike, after = 0, lasting = 200)
            draw(shaft, after = 170, lasting = 150)
            land(now, after = 290)
            draw(ring, after = 420, lasting = 260)
        }
    }

    /** King mode: a blackboard with a crown on it. */
    fun showKing(streak: Int) {
        idle = null
        clearToolbar()
        val board = LinearLayout(context)
        board.orientation = HORIZONTAL
        board.gravity = Gravity.CENTER_VERTICAL
        board.contentDescription = str(R.string.kb_king_mode)
        board.background = doodle(blackboard, 3, shadowed = false)
        board.setPadding(dp(10), 0, dp(12), 0)
        board.rotation = -0.6f
        // The crown arrives from above the board and the count lands larger than it: neither is
        // to be cut off at the board's edge on the way.
        board.clipChildren = false

        val crown = ImageView(context)
        crown.setImageResource(R.drawable.ic_crown)
        crown.rotation = -8f
        board.addView(crown, LinearLayout.LayoutParams(dp(28), dp(28)))

        val banner = LinearLayout(context)
        banner.orientation = VERTICAL
        banner.setPadding(dp(8), 0, 0, 0)
        banner.addView(label(str(R.string.kb_king_title), 15f, chalk, bold = true))
        banner.addView(label(str(R.string.kb_king_note), 13f, chalk))
        board.addView(banner, weighted())

        val count = label(strings.getString(R.string.kb_streak, streak), 17f, highlighter)
        count.rotation = -3f
        board.addView(count)

        val params = LinearLayout.LayoutParams(0, toolbarHeight - dp(2), 1f)
        params.setMargins(dp(2), 0, dp(2), 0)
        toolbar.addView(board, params)

        // The crown drops onto the board, and the count lands after it.
        if (moves()) {
            crown.translationY = -dp(34).toFloat()
            crown.rotation = -40f
            crown.animate().translationY(0f).rotation(-8f).setDuration(480).setInterpolator(BounceInterpolator())
            land(count, after = 300)
        }
    }

    /** The first suggestion sits in the middle, highlighted, as on a system keyboard. */
    fun showSuggestions(words: List<String>) {
        idle = null
        clearToolbar()
        toolbar.addView(logo())
        val order = if (words.size >= 3) listOf(words[1], words[0]) + words.drop(2) else words
        order.forEachIndexed { index, word ->
            val best = word == words.first()
            val view = label(word, 17f, if (best) highlighterInk else ink, bold = best)
            view.gravity = Gravity.CENTER
            view.setPadding(dp(5), 0, dp(7), dp(2))
            // Shrinks a long word to fit its slot on a narrow phone instead of cutting it off.
            view.setAutoSizeTextTypeUniformWithConfiguration(
                (11 * textScale).toInt(), (17 * textScale).toInt(), 1, TypedValue.COMPLEX_UNIT_DIP,
            )
            view.background = doodle(if (best) highlighter else keyColor, index, drop = 2f)
            view.rotation = TILTS[(index * 3 + 1) % TILTS.size]
            view.setOnClickListener { listener.onSuggestion(word) }
            val params = LinearLayout.LayoutParams(0, toolbarHeight - dp(8), if (best) 1.5f else 1f)
            params.setMargins(dp(3), 0, dp(2), 0)
            toolbar.addView(view, params)
        }
    }

    // ---------------------------------------------------------------- toolbar movement

    /** Empties the toolbar, and stops whatever was still being drawn on it. */
    private fun clearToolbar() {
        drawing.forEach { it.cancel() }
        drawing.clear()
        toolbar.removeAllViews()
    }

    /** False when the user has asked Android to remove animations. Then everything is simply there. */
    private fun moves(): Boolean = ValueAnimator.areAnimatorsEnabled()

    /** Draws [pen] along its length over [lasting] milliseconds, starting [after] milliseconds from now. */
    private fun draw(pen: PenDrawable, after: Long, lasting: Long) {
        pen.drawn = 0f
        val stroke = ValueAnimator.ofFloat(0f, 1f)
        stroke.startDelay = after
        stroke.duration = lasting
        stroke.interpolator = DecelerateInterpolator()
        stroke.addUpdateListener { pen.drawn = it.animatedValue as Float }
        drawing += stroke
        stroke.start()
    }

    /** Has [v] land [after] milliseconds from now: it comes in large and see-through, and settles with a bounce. */
    private fun land(v: View, after: Long) {
        v.alpha = 0f
        v.scaleX = 1.7f
        v.scaleY = 1.7f
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(after).setDuration(240).setInterpolator(OvershootInterpolator(2.2f))
    }

    /** The LeeBoard mark, the same drawing as the launcher icon. */
    private fun logo(): View {
        val mark = ImageView(context)
        mark.setImageResource(R.drawable.ic_logo)
        mark.contentDescription = "LeeBoard"
        mark.layoutParams = LinearLayout.LayoutParams(toolbarHeight - dp(4), toolbarHeight - dp(4))
        return mark
    }

    /**
     * The level's name with one dot per level, coloured in up to the current one.
     *
     * @param counts whether the dots are coloured in one after another, as an answer to a tap.
     */
    private fun intensityChip(text: String, level: Int, levels: Int, counts: Boolean): View {
        val chip = LinearLayout(context)
        chip.orientation = HORIZONTAL
        chip.gravity = Gravity.CENTER
        chip.contentDescription = strings.getString(R.string.kb_intensity, text)
        chip.addView(label(text, 16f, ink))
        val dots = ImageView(context)
        val meter = DotsDrawable(level, levels, red, ink, density)
        dots.setImageDrawable(meter)
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.marginStart = dp(6)
        chip.addView(dots, params)
        if (counts) {
            meter.filled = 0
            val fill = ValueAnimator.ofInt(0, level + 1)
            fill.duration = (level + 1) * 130L
            fill.interpolator = LinearInterpolator()
            fill.addUpdateListener { meter.filled = it.animatedValue as Int }
            drawing += fill
            fill.start()
        }
        return asChip(chip, 0, -1f) { listener.onCycleIntensity() }
    }

    private fun asChip(v: View, variant: Int, tilt: Float, onClick: () -> Unit): View {
        if (v is TextView) v.gravity = Gravity.CENTER
        v.setPadding(dp(10), 0, dp(12), dp(2))
        v.background = doodle(keyColor, variant, drop = 2f)
        v.rotation = tilt
        v.setOnClickListener { onClick() }
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, toolbarHeight - dp(8))
        params.marginStart = dp(5)
        v.layoutParams = params
        return v
    }

    private fun iconButton(iconRes: Int, description: String, tint: Int, fill: Int?, onClick: () -> Unit): View {
        val v = ImageView(context)
        v.setImageDrawable(tinted(iconRes, tint))
        v.scaleType = ImageView.ScaleType.CENTER
        v.contentDescription = description
        v.setOnClickListener { onClick() }
        if (fill == null) {
            v.layoutParams = LinearLayout.LayoutParams(dp(44), toolbarHeight - dp(4))
        } else {
            v.background = doodle(fill, 1, drop = 2f)
            v.setPadding(0, 0, dp(2), dp(2))
            v.rotation = 1.5f
            val params = LinearLayout.LayoutParams(dp(44), toolbarHeight - dp(8))
            params.marginEnd = dp(2)
            v.layoutParams = params
        }
        return v
    }

    private fun tinted(iconRes: Int, tint: Int): Drawable = kit.tinted(iconRes, tint)

    /** Text in the handwriting font, with any Burmese in it set in Padauk. See [textScale]. */
    private fun label(text: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val v = kit.label(text, size, color, bold)
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size * textScale)
        v.maxLines = 1
        // Burmese fonts carry tall padding, which clips two-line toolbar content.
        v.includeFontPadding = false
        return v
    }

    private fun doodle(fill: Int, variant: Int, shadowed: Boolean = true, drop: Float = 3f): Drawable =
        kit.box(fill, variant, shadowed, drop)

    private fun weighted() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    // ---------------------------------------------------------------- keys

    /** Opens on the digits for a field that takes numbers, and on the letters for any other. */
    fun startOn(digits: Boolean) {
        val wanted = if (digits) Layer.NUMBERS else Layer.BASE
        if (layer != wanted) setLayer(wanted)
    }

    /** Lets go of whatever key is held, without typing it: the field it was for is going away. */
    fun stopRepeating() {
        endPress(type = false)
    }

    /**
     * Android makes a new keyboard view when the theme or the font size changes, and puts it in
     * a window that already knows where the navigation bar is. It does not say so again unless
     * asked, and without that the bottom row ended up under the bar.
     */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestApplyInsets()
    }

    override fun onDetachedFromWindow() {
        stopRepeating()
        // A stroke caught half-drawn is finished, in case this view is put back on screen.
        drawing.toList().forEach { it.end() }
        drawing.clear()
        super.onDetachedFromWindow()
    }

    private fun setLayer(next: Layer) {
        layer = next
        buildRows()
    }

    private fun buildRows() {
        // The keys are about to be replaced, so no finger is on any of the new ones.
        endPress(type = false)
        rows.removeAllViews()
        keys.clear()
        val layout = when (layer) {
            Layer.BASE -> KeyLayout.BASE_ROWS
            Layer.SHIFT -> KeyLayout.SHIFT_ROWS
            Layer.NUMBERS -> KeyLayout.NUMBER_ROWS
        }
        // Every row is as wide as the top one. Shorter rows are inset, and the keys at either end
        // of the last letter row take up its slack.
        val units = layout[0].size.toFloat()
        for (letters in layout.dropLast(1)) {
            val inset = (units - letters.size) / 2
            rows.addView(row(listOf(spacer(inset)) + letters.map { charKey(it) } + listOf(spacer(inset))))
        }

        val last = layout.last()
        val side = (units - last.size) / 2
        val left = if (layer == Layer.NUMBERS) {
            textKey("ကခ", side, highlighter, 12f, bold = true) { setLayer(Layer.BASE) }
        } else {
            iconKey(R.drawable.ic_shift, str(R.string.kb_shift), side, highlighter, highlighterInk, active = layer == Layer.SHIFT) {
                setLayer(if (layer == Layer.SHIFT) Layer.BASE else Layer.SHIFT)
            }
        }
        val backspace = iconKey(R.drawable.ic_delete, str(R.string.kb_delete), side, highlighter, highlighterInk, repeats = true) {
            listener.onBackspace()
        }
        rows.addView(row(listOf(left) + last.map { charKey(it) } + listOf(backspace)))

        val space = textKey("Leeဘုတ်", 5f, keyColor, 15f, description = str(R.string.kb_space)) { listener.onText(" ") }
        if (!cramped) {
            (space as TextView).setCompoundDrawablesWithIntrinsicBounds(0, 0, 0, R.drawable.ic_squiggle)
            space.setPadding(0, dp(3), dp(2), dp(9))
        }
        rows.addView(
            row(
                listOf(
                    textKey("၁၂၃", 1.5f, highlighter, 15f, bold = true, active = layer == Layer.NUMBERS) {
                        setLayer(if (layer == Layer.NUMBERS) Layer.BASE else Layer.NUMBERS)
                    },
                    textKey("abc", 1.2f, keyColor, 17f) { listener.onSwitchKeyboard() },
                    space,
                    charKey(KeyLayout.FULL_STOP),
                    iconKey(R.drawable.ic_return, str(R.string.kb_return), 1.5f, red, white) { listener.onEnter() },
                )
            )
        )
        // A finger may already be on its way to one of the new keys. They are put in place now,
        // and not at the next frame, so that it finds the key it is aiming for.
        if (rows.isLaidOut) {
            rows.measure(
                MeasureSpec.makeMeasureSpec(rows.width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(rows.height, MeasureSpec.EXACTLY),
            )
            rows.layout(rows.left, rows.top, rows.right, rows.bottom)
        }
    }

    private fun charKey(char: String): View {
        val size = if (char.length == 1) 21 else 14
        val held = KeyLayout.HELD[char]
        val key = textKey(
            char, 1f, keyColor, size.toFloat(),
            onHold = held?.let { { type(it) } },
        ) { type(char) }
        key as TextView
        // A key on a narrow phone has no room for a hint beside its letter. Holding still works.
        if (held != null && resources.configuration.screenWidthDp >= ROOM_FOR_HINTS) {
            key.foreground = HintDrawable(held, kit.burmese, ink, resources.displayMetrics.density)
            // The letter moves out from under the hint in the corner: down and to the left, or
            // only to the left on the short, wide keys of a phone turned on its side.
            if (cramped) key.setPadding(0, 0, dp(16), dp(3)) else key.setPadding(0, dp(10), dp(8), dp(3))
        }
        // A few letters, ဪ for one, are wider than a key: those are drawn smaller to fit.
        // TextView's own auto-sizing does not help: it only shrinks text that would wrap.
        key.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val room = (right - left - key.paddingRight - dp(3)).toFloat()
            val wanted = Layout.getDesiredWidth(key.text, key.paint)
            if (room > 0 && wanted > room) {
                key.setTextSize(TypedValue.COMPLEX_UNIT_PX, key.textSize * room / wanted)
            }
        }
        return key
    }

    /** Types [text], then goes back to the letters if that was a shifted one. */
    private fun type(text: String) {
        listener.onText(text)
        if (layer == Layer.SHIFT) setLayer(Layer.BASE)
    }

    /** A key that is switched on is inked in, whatever colour it is otherwise. */
    private fun textKey(
        text: String,
        weight: Float,
        color: Int,
        size: Float,
        bold: Boolean = false,
        active: Boolean = false,
        description: String? = null,
        onHold: (() -> Unit)? = null,
        onClick: () -> Unit,
    ): View {
        val content = when {
            active -> paper
            color == highlighter -> highlighterInk
            else -> ink
        }
        val v = label(text, size, content, bold)
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size * keyTextScale)
        v.gravity = Gravity.CENTER
        if (description != null) v.contentDescription = description
        return asKey(v, weight, if (active) ink else color, onHold, repeats = false, onClick)
    }

    private fun iconKey(
        iconRes: Int,
        description: String,
        weight: Float,
        color: Int,
        tint: Int,
        active: Boolean = false,
        repeats: Boolean = false,
        onClick: () -> Unit,
    ): View {
        val v = ImageView(context)
        v.setImageDrawable(tinted(iconRes, if (active) paper else tint))
        v.scaleType = ImageView.ScaleType.CENTER
        v.contentDescription = description
        return asKey(v, weight, if (active) ink else color, onHold = null, repeats, onClick)
    }

    /**
     * Makes [v] a key.
     *
     * @param onHold what holding the key down does instead of [onClick], if anything.
     * @param repeats whether holding the key down does [onClick] again and again.
     */
    private fun asKey(v: View, weight: Float, color: Int, onHold: (() -> Unit)?, repeats: Boolean, onClick: () -> Unit): View {
        val place = keys.size
        keys += Key(v, onClick, onHold, repeats)
        v.background = doodle(color, place)
        // The cap stops short of the view's edge to leave room for its shadow.
        v.setPadding(0, 0, dp(2), dp(3))
        v.rotation = TILTS[(place * 3) % TILTS.size]
        // Each key is drawn once and kept as a picture. Without this every key press redraws all
        // fifty outlines, which took three times as long on the emulator.
        v.setLayerType(LAYER_TYPE_HARDWARE, null)
        // Fingers never reach the key itself: see [touched]. Screen readers and switches do, with
        // a click or a long click.
        v.setOnClickListener { onClick() }
        if (onHold != null) {
            v.setOnLongClickListener {
                onHold()
                true
            }
        }
        val lp = LinearLayout.LayoutParams(0, keyHeight, weight)
        lp.setMargins(dp(2), rowGap, dp(1), rowGap)
        v.layoutParams = lp
        return v
    }

    /**
     * A finger has done something on the rows of keys. A key types when its finger lifts, or
     * sooner if another finger comes down first: two thumbs overlap, and the keys must come out in
     * the order they went down.
     */
    private fun touched(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val finger = event.actionIndex
                // Typing the key that is down may change the layer, so the new key is looked for
                // only afterwards.
                endPress(type = true)
                val key = keyAt(event.getX(finger), event.getY(finger)) ?: return
                beginPress(key, event.getPointerId(finger))
            }
            MotionEvent.ACTION_MOVE -> {
                val held = press ?: return
                val finger = event.findPointerIndex(held.pointer)
                if (finger < 0) return
                // A finger that slides off its key takes the press back.
                val away = distance(held.key, event.getX(finger), event.getY(finger))
                if (away > dp(REACH) + ViewConfiguration.get(context).scaledTouchSlop) endPress(type = false)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                if (press?.pointer == event.getPointerId(event.actionIndex)) endPress(type = true)
            MotionEvent.ACTION_CANCEL -> endPress(type = false)
        }
    }

    /** The key at a point on the rows, or the nearest one for a touch that lands in a gap between keys. */
    private fun keyAt(x: Float, y: Float): Key? {
        val nearest = keys.minByOrNull { distance(it, x, y) } ?: return null
        return nearest.takeIf { distance(it, x, y) <= dp(REACH) }
    }

    /** How far outside [key] a point on the rows is, or 0 if it is on the key. */
    private fun distance(key: Key, x: Float, y: Float): Float {
        val row = key.view.parent as? View ?: return Float.MAX_VALUE
        val left = row.left + key.view.left
        val top = row.top + key.view.top
        val dx = maxOf(left - x, x - (left + key.view.width), 0f)
        val dy = maxOf(top - y, y - (top + key.view.height), 0f)
        return maxOf(dx, dy)
    }

    private fun beginPress(key: Key, pointer: Int) {
        val mine = Press(key, pointer, key.onClick)
        press = mine
        key.view.isPressed = true
        // A tick under the finger, if the phone is set to give one.
        key.view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val hold = ViewConfiguration.getLongPressTimeout().toLong()
        if (key.onHold != null) {
            timer.postDelayed({
                if (press === mine) {
                    // Held long enough: it types what is behind it, and lifting types nothing more.
                    mine.type = {}
                    key.view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    key.onHold()
                }
            }, hold)
        } else if (key.repeats) {
            timer.postDelayed(object : Runnable {
                override fun run() {
                    if (press !== mine) return
                    mine.type = {}
                    key.onClick()
                    timer.postDelayed(this, REPEAT_EVERY)
                }
            }, hold)
        }
    }

    /** The finger is off the pressed key, or another key has gone down. [type] says whether it counts. */
    private fun endPress(type: Boolean) {
        val ended = press ?: return
        press = null
        timer.removeCallbacksAndMessages(null)
        ended.key.view.isPressed = false
        if (type) ended.type()
    }

    private fun spacer(weight: Float): View {
        val v = View(context)
        v.layoutParams = LinearLayout.LayoutParams(0, 0, weight)
        return v
    }

    private fun row(keys: List<View>): LinearLayout {
        val r = LinearLayout(context)
        r.orientation = HORIZONTAL
        r.clipChildren = false
        // Lining keys up by their text would push the space key, which has a squiggle under its
        // label, below the others.
        r.isBaselineAligned = false
        keys.forEach { r.addView(it) }
        return r
    }

    private fun dp(value: Int): Int = kit.dp(value)

    private fun str(id: Int): String = strings.getString(id)

    private companion object {
        /** How far each key leans, in degrees. Enough to look hand-placed, not enough to misread. */
        val TILTS = listOf(-1.4f, 0.8f, -0.5f, 1.3f, -0.9f, 0.4f, 1.1f, -1.2f, 0.6f, -0.3f)

        /** Milliseconds between repeats of a held delete key. */
        const val REPEAT_EVERY = 60L

        /** The height of a key in dp, where there is room for it. */
        const val FULL_KEY = 44

        /** The narrowest screen, in dp, on which a key has room for a hint. */
        const val ROOM_FOR_HINTS = 340

        /** How far from a key, in dp, a touch still counts as that key: the gaps between keys belong to them. */
        const val REACH = 8
    }
}
