package dev.leeboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.view.MotionEvent
import android.annotation.SuppressLint
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.InputMethodManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The app: an intro that says what LeeBoard does, what it will not do, and walks through turning
 * it on, ending on a page to try it. Once the intro has been finished the app opens on that last
 * page. Everything is drawn in the keyboard's doodle style.
 */
class MainActivity : Activity() {

    private lateinit var kit: DoodleKit
    private lateinit var prefs: SharedPreferences
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var nav: LinearLayout

    private var page = INTRO

    /** True while walking through the intro, the first time or again. */
    private var touring = true

    /** What the page on screen was built for, so it is only rebuilt when this changes. */
    private var shownEnabled = false
    private var shownSelected = false

    /** The back callback while it is registered. An OnBackInvokedCallback, which only exists from Android 13. */
    private var stepBack: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kit = DoodleKit(this)
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.background = kit.paperBackground()

        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(24), dp(20), dp(24), dp(20))
        content.clipChildren = false
        content.clipToPadding = false
        scroll = ScrollView(this)
        scroll.isFillViewport = true
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        nav = LinearLayout(this)
        nav.orientation = LinearLayout.HORIZONTAL
        nav.gravity = Gravity.CENTER_VERTICAL
        nav.setPadding(dp(16), dp(8), dp(16), dp(12))
        nav.clipChildren = false
        nav.clipToPadding = false
        root.addView(nav, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        setContentView(root)
        keepClearOfBarsAndKeyboard(root)

        val finished = prefs.getBoolean(KEY_ONBOARDED, false)
        touring = savedInstanceState?.getBoolean(STATE_TOURING) ?: !finished
        page = savedInstanceState?.getInt(STATE_PAGE) ?: if (finished) TRY else INTRO
        show(page)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PAGE, page)
        outState.putBoolean(STATE_TOURING, touring)
    }

    /** Coming back from system settings or the keyboard picker: the setup steps may be done. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || (page != SETUP && page != TRY)) return
        if (isEnabled() != shownEnabled || isSelected() != shownSelected) show(page)
    }

    /**
     * Before Android 13, which has no back callbacks; from then on [listenForBack] does this and
     * the system no longer calls here. Lint would have AndroidX bridge the two, and LeeBoard has
     * no libraries.
     */
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (touring && page > INTRO) {
            show(page - 1)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    /**
     * Back goes to the page before while walking through the intro, and is only claimed then, so
     * that everywhere else the system can show its own back-to-home preview.
     */
    private fun listenForBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val wanted = touring && page > INTRO
        val registered = stepBack as OnBackInvokedCallback?
        if (wanted && registered == null) {
            val callback = OnBackInvokedCallback { show(page - 1) }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            stepBack = callback
        } else if (!wanted && registered != null) {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(registered)
            stepBack = null
        }
    }

    /**
     * The paper runs under the status and navigation bars, so nothing moves the content out from
     * under them or above the keyboard unless the app does it.
     */
    private fun keepClearOfBarsAndKeyboard(root: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) drawUnderBars()
        val lightBars =
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (kit.dark) 0 else lightBars, lightBars)
        // Otherwise the system paints a pale strip behind its three buttons, even on dark paper.
        window.isNavigationBarContrastEnforced = false
        root.setOnApplyWindowInsetsListener { view, insets ->
            val clear = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()
            )
            view.setPadding(clear.left, clear.top, clear.right, clear.bottom)
            insets
        }
    }

    /**
     * Android 15 draws every window under the bars and leaves them clear. Before it a window has
     * to ask, and the bars are painted in the theme's pale colours unless told otherwise, which on
     * dark paper left white icons on a white bar.
     */
    @Suppress("DEPRECATION")
    private fun drawUnderBars() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
    }

    // ---------------------------------------------------------------- pages

    private fun show(next: Int) {
        // Showing the page that is already up again must not lose what was typed on it.
        val typed = if (next == page) findViewById<EditText>(R.id.try_field)?.text else null
        page = next
        shownEnabled = isEnabled()
        shownSelected = isSelected()
        content.removeAllViews()
        when (page) {
            INTRO -> intro()
            HOW -> how()
            PROMISE -> promise()
            SETUP -> setup()
            else -> tryIt()
        }
        if (!typed.isNullOrEmpty()) {
            findViewById<EditText>(R.id.try_field)?.let {
                it.setText(typed)
                it.setSelection(it.length())
            }
        }
        buildNav()
        listenForBack()
        scroll.scrollTo(0, 0)
    }

    private fun intro() {
        content.gravity = Gravity.CENTER_HORIZONTAL

        // The same drawing as the launcher icon.
        val mark = ImageView(this)
        mark.setImageResource(R.drawable.ic_logo)
        mark.contentDescription = getString(R.string.app_name)
        val markParams = LinearLayout.LayoutParams(dp(132), dp(132))
        markParams.topMargin = dp(4)
        content.addView(mark, markParams)

        val name = kit.label(getString(R.string.app_name), 44f)
        name.gravity = Gravity.CENTER
        content.addView(name, spaced(dp(14)))

        val tagline = kit.label(getString(R.string.tagline), 18f)
        tagline.gravity = Gravity.CENTER
        content.addView(tagline, spaced(dp(2)))

        val density = resources.displayMetrics.density
        // The whole idea in one line: a word scribbled out, and what was sent instead.
        val demo = LinearLayout(this)
        demo.orientation = LinearLayout.HORIZONTAL
        demo.gravity = Gravity.CENTER
        demo.contentDescription = getString(R.string.intro_demo_description)
        val before = kit.label(getString(R.string.intro_demo_before), 26f)
        before.setPadding(dp(6), dp(4), dp(6), dp(4))
        before.foreground = InsetDrawable(PenDrawable(PenDrawable.Stroke.STRIKE, kit.red, density), 0, dp(12), 0, dp(10))
        demo.addView(before)
        val arrow = ImageView(this)
        arrow.setImageDrawable(PenDrawable(PenDrawable.Stroke.ARROW, kit.ink, density))
        val arrowParams = LinearLayout.LayoutParams(dp(51), dp(24))
        arrowParams.setMargins(dp(10), 0, dp(8), 0)
        demo.addView(arrow, arrowParams)
        val after = kit.label(getString(R.string.intro_demo_after), 28f, bold = true)
        after.setPadding(dp(20), dp(8), dp(20), dp(8))
        after.background = PenDrawable(PenDrawable.Stroke.RING, kit.red, density)
        demo.addView(after)
        content.addView(demo, spaced(dp(20)))

        val body = paragraph(getString(R.string.intro_body), 18f)
        body.gravity = Gravity.CENTER
        content.addView(body, spaced(dp(18)))

        content.addView(keyboardPreview())
    }

    /**
     * The keyboard as it will look, in a frame. It is the real one, so it cannot drift from what
     * the user gets, but it is only a picture here: touches do not reach its keys.
     */
    private fun keyboardPreview(): View {
        val keyboard = KeyboardView(this, NoKeys)
        // In its own window the keyboard makes room for the navigation bar. Not here.
        keyboard.setOnApplyWindowInsetsListener(null)
        keyboard.showIdle(getString(R.string.level_ruder), 1, 3, getString(R.string.intro_demo_after), paused = false)

        val frame = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(event: MotionEvent): Boolean = true

            @SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(event: MotionEvent): Boolean = false
        }
        frame.background = kit.box(kit.paper, 3)
        frame.setPadding(dp(5), dp(6), dp(7), dp(9))
        frame.rotation = -0.8f
        frame.contentDescription = getString(R.string.intro_preview_description)
        frame.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        frame.addView(keyboard, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        // Wider than the text above it, so the keys are close to their real size.
        val params = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        params.setMargins(-dp(14), dp(22), -dp(14), dp(8))
        frame.layoutParams = params
        return frame
    }

    /** The preview's keys do nothing. */
    private object NoKeys : KeyboardView.Listener {
        override fun onText(text: String) = Unit
        override fun onBackspace() = Unit
        override fun onEnter() = Unit
        override fun onSuggestion(word: String) = Unit
        override fun onUndoSwap() = Unit
        override fun onTogglePause() = Unit
        override fun onCycleIntensity() = Unit
        override fun onCycleWord() = Unit
        override fun onHide() = Unit
        override fun onSwitchKeyboard() = Unit
    }

    private fun how() {
        content.gravity = Gravity.START
        content.addView(heading(getString(R.string.how_title)))
        content.addView(card(R.string.how_swap_title, R.string.how_swap_body, 0, -0.5f), spaced(dp(16)))
        content.addView(card(R.string.how_undo_title, R.string.how_undo_body, 1, 0.4f), spaced(dp(12)))
        content.addView(card(R.string.how_king_title, R.string.how_king_body, 2, -0.3f), spaced(dp(12)))
        content.addView(card(R.string.how_dial_title, R.string.how_dial_body, 3, 0.5f), spaced(dp(12)))
    }

    private fun promise() {
        content.gravity = Gravity.START
        content.addView(heading(getString(R.string.promise_title)))

        val consent = paragraph(getString(R.string.setup_consent), 20f, kit.highlighterInk)
        consent.setPadding(dp(16), dp(14), dp(18), dp(17))
        consent.background = kit.box(kit.highlighter, 3)
        consent.rotation = -0.6f
        content.addView(consent, spaced(dp(16)))

        val promises = listOf(
            R.string.promise_fields,
            R.string.promise_offline,
            R.string.promise_pause,
            R.string.promise_joke,
        )
        promises.forEachIndexed { index, text ->
            content.addView(ticked(getString(text)), spaced(dp(if (index == 0) 22 else 14)))
        }
    }

    private fun setup() {
        content.gravity = Gravity.START
        content.addView(heading(getString(R.string.setup_title)))
        content.addView(
            step(R.string.setup_enable_title, R.string.setup_enable_body, R.string.setup_enable, shownEnabled, 0, -0.4f) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            },
            spaced(dp(16)),
        )
        content.addView(
            step(R.string.setup_switch_title, R.string.setup_switch_body, R.string.setup_switch, shownSelected, 1, 0.4f) {
                showKeyboardPicker()
            },
            spaced(dp(14)),
        )
    }

    private fun tryIt() {
        content.gravity = Gravity.START
        content.addView(heading(getString(R.string.try_title)))

        if (!shownSelected) {
            val warning = LinearLayout(this)
            warning.orientation = LinearLayout.VERTICAL
            warning.setPadding(dp(16), dp(12), dp(18), dp(16))
            warning.background = kit.box(kit.card, 2)
            warning.addView(paragraph(getString(R.string.try_not_set), 17f))
            val fix = button(getString(R.string.try_finish_setup), kit.highlighter, kit.highlighterInk) { show(SETUP) }
            warning.addView(fix, spaced(dp(10), WRAP_CONTENT))
            content.addView(warning, spaced(dp(14)))
        }

        content.addView(paragraph(getString(R.string.try_body), 17f), spaced(dp(14)))

        val field = EditText(this)
        // With an id Android keeps what was typed when the screen is turned.
        field.id = R.id.try_field
        field.hint = getString(R.string.setup_try_hint)
        field.typeface = kit.burmese
        field.textSize = 19f
        field.setTextColor(kit.ink)
        field.setHintTextColor(if (kit.dark) 0xFFA9A69E.toInt() else 0xFF6B675E.toInt())
        field.minLines = 3
        field.gravity = Gravity.TOP or Gravity.START
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        field.background = kit.box(kit.card, 3)
        field.setPadding(dp(14), dp(12), dp(16), dp(15))
        content.addView(field, spaced(dp(12)))

        val tips = LinearLayout(this)
        tips.orientation = LinearLayout.VERTICAL
        tips.addView(kit.label(getString(R.string.try_tips_title), 20f))
        for (tip in listOf(R.string.try_tip_level, R.string.try_tip_word, R.string.try_tip_pause)) {
            tips.addView(ticked(getString(tip)), spaced(dp(8)))
        }
        content.addView(tips, spaced(dp(22)))

        if (!touring) {
            val replay = kit.label(getString(R.string.try_replay), 17f)
            replay.paintFlags = replay.paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            replay.gravity = Gravity.CENTER_VERTICAL
            replay.minHeight = dp(48)
            replay.setOnClickListener {
                touring = true
                show(INTRO)
            }
            content.addView(replay, spaced(dp(16), WRAP_CONTENT))
        }
    }

    /** Back, how far along, and the way on. Hidden once the intro is behind you. */
    private fun buildNav() {
        nav.removeAllViews()
        nav.visibility = if (touring) View.VISIBLE else View.GONE
        if (!touring) return

        val back = kit.label(getString(R.string.nav_back), 18f)
        back.gravity = Gravity.CENTER
        back.minWidth = dp(64)
        back.minHeight = dp(48)
        back.visibility = if (page > INTRO) View.VISIBLE else View.INVISIBLE
        back.setOnClickListener { show(page - 1) }
        nav.addView(back)

        val progress = ImageView(this)
        progress.setImageDrawable(DotsDrawable(page, PAGES, kit.red, kit.ink, resources.displayMetrics.density))
        progress.scaleType = ImageView.ScaleType.CENTER
        progress.contentDescription = getString(R.string.nav_progress, page + 1, PAGES)
        nav.addView(progress, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))

        val label = when (page) {
            INTRO -> R.string.intro_next
            HOW -> R.string.how_next
            PROMISE -> R.string.promise_next
            SETUP -> if (shownEnabled && shownSelected) R.string.setup_next else R.string.setup_skip
            else -> R.string.try_done
        }
        nav.addView(
            button(getString(label), kit.red, 0xFFFFFFFF.toInt()) {
                if (page == TRY) {
                    prefs.edit().putBoolean(KEY_ONBOARDED, true).apply()
                    touring = false
                    show(TRY)
                } else {
                    show(page + 1)
                }
            }
        )
    }

    // ---------------------------------------------------------------- building blocks

    private fun heading(text: String): TextView {
        val v = kit.label(text, 34f)
        v.includeFontPadding = false
        return v
    }

    /** Running text. Burmese needs more room between lines than Latin does. */
    private fun paragraph(text: String, sizeSp: Float, color: Int = kit.ink): TextView {
        val v = kit.label(text, sizeSp, color)
        v.setLineSpacing(0f, 1.1f)
        return v
    }

    private fun card(title: Int, body: Int, variant: Int, tilt: Float): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(12), dp(18), dp(16))
        box.background = kit.box(kit.card, variant)
        box.rotation = tilt
        box.addView(kit.label(getString(title), 21f))
        box.addView(paragraph(getString(body), 16f), spaced(dp(4)))
        return box
    }

    /** One setup step: what to do and a button for it, or a tick once it is done. */
    private fun step(title: Int, body: Int, action: Int, done: Boolean, variant: Int, tilt: Float, onClick: () -> Unit): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(12), dp(18), dp(16))
        box.background = kit.box(kit.card, variant)
        box.rotation = tilt
        box.addView(kit.label(getString(title), 21f))
        box.addView(paragraph(getString(body), 16f), spaced(dp(4)))
        if (done) {
            val row = ticked(getString(R.string.setup_done), 19f)
            row.minimumHeight = dp(48)
            row.gravity = Gravity.CENTER_VERTICAL
            box.addView(row, spaced(dp(6)))
        } else {
            box.addView(button(getString(action), kit.highlighter, kit.highlighterInk, onClick), spaced(dp(12), WRAP_CONTENT))
        }
        return box
    }

    /** A line with a hand-drawn tick in front of it. */
    private fun ticked(text: String, sizeSp: Float = 17f): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val tick = ImageView(this)
        tick.setImageDrawable(kit.tinted(R.drawable.ic_check, kit.red))
        val tickParams = LinearLayout.LayoutParams(dp(22), dp(22))
        tickParams.setMargins(0, dp(2), dp(10), 0)
        row.addView(tick, tickParams)
        row.addView(paragraph(text, sizeSp), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        return row
    }

    private fun button(text: String, fill: Int, textColor: Int, onClick: () -> Unit): TextView {
        val v = kit.label(text, 19f, textColor)
        v.gravity = Gravity.CENTER
        v.minHeight = dp(50)
        v.setPadding(dp(20), dp(6), dp(22), dp(9))
        v.background = kit.box(fill, 0)
        v.rotation = -1f
        v.setOnClickListener { onClick() }
        return v
    }

    private fun spaced(top: Int, width: Int = MATCH_PARENT): LinearLayout.LayoutParams {
        val params = LinearLayout.LayoutParams(width, WRAP_CONTENT)
        params.topMargin = top
        return params
    }

    private fun dp(value: Int): Int = kit.dp(value)

    // ---------------------------------------------------------------- keyboard status

    private fun inputMethods() = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private fun showKeyboardPicker() = inputMethods().showInputMethodPicker()

    private fun isEnabled(): Boolean = inputMethods().enabledInputMethodList.any { it.packageName == packageName }

    private fun isSelected(): Boolean =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith("$packageName/") == true

    private companion object {
        const val PREFS = "leeboard_app"
        const val KEY_ONBOARDED = "onboarded"
        const val STATE_PAGE = "page"
        const val STATE_TOURING = "touring"

        const val INTRO = 0
        const val HOW = 1
        const val PROMISE = 2
        const val SETUP = 3
        const val TRY = 4
        const val PAGES = 5
    }
}
