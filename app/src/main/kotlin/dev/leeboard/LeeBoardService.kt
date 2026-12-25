package dev.leeboard

import android.app.LocaleManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import dev.leeboard.engine.Dictionary
import dev.leeboard.engine.Editor
import dev.leeboard.engine.Feedback
import dev.leeboard.engine.SwapEngine
import dev.leeboard.engine.THE_WORD
import dev.leeboard.engine.TypingSession
import dev.leeboard.engine.respelled
import kotlin.concurrent.thread

/**
 * The input method. It passes every key to a [TypingSession], which edits the field through
 * [editor], and shows what the session reports on the toolbar. What it keeps itself is what
 * Android owns: the settings, the field's type and the view.
 */
class LeeBoardService : InputMethodService(), KeyboardView.Listener {

    private lateinit var prefs: SharedPreferences

    /** Starts out with nothing to swap, so that keys work at once. See [onCreate]. */
    private val session = TypingSession(SwapEngine(NOTHING_TO_SWAP))

    /** Null until it has been read. */
    private var dictionary: Dictionary? = null
    private var keyboard: KeyboardView? = null
    private val mainThread = Handler(Looper.getMainLooper())

    @Volatile
    private var destroyed = false

    /** This service, in the language the user chose for the app. See [localized]. */
    private var strings: Context = this

    /** False in password, email, number and URL fields. */
    private var fieldAllowed = true

    /**
     * True in a password box on a web page. A browser hides what is in one from the keyboard too,
     * and Chrome's answer is wrong once the password has ေ in it, so the field is not asked.
     */
    private var fieldIsMasked = false

    private val cursor = CursorWatch()

    /** The field with the cursor in it. Every call does nothing when no field is connected. */
    private val editor = object : Editor {
        override fun textBefore(count: Int): String =
            if (fieldIsMasked) "" else currentInputConnection?.getTextBeforeCursor(count, 0)?.toString().orEmpty()

        override fun hasSelection(): Boolean = !currentInputConnection?.getSelectedText(0).isNullOrEmpty()

        override fun insert(text: String) {
            currentInputConnection?.commitText(text, 1)
            cursor.typed(text.length)
        }

        override fun replaceBefore(count: Int, text: String) {
            val ic = currentInputConnection ?: return
            ic.beginBatchEdit()
            ic.deleteSurroundingText(count, 0)
            if (text.isNotEmpty()) ic.commitText(text, 1)
            ic.endBatchEdit()
            cursor.replaced(count, text.length)
        }

        override fun pressDelete() {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            cursor.goBlind()
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Reading the dictionary and the tagger's model takes a moment, so it is done off the main
        // thread. Until it is ready the keyboard types and swaps nothing.
        thread(name = "leeboard-dictionary") {
            val started = SystemClock.elapsedRealtime()
            val read = try {
                DictionaryLoader.load(assets::open)
            } catch (e: Exception) {
                // A keyboard that cannot swap is still a keyboard. One that will not open is not.
                Log.e(TAG, "Could not read the dictionary. Typing without swaps.", e)
                return@thread
            }
            Log.i(TAG, "Dictionary read in ${SystemClock.elapsedRealtime() - started} ms")
            mainThread.post {
                if (destroyed) return@post
                dictionary = read
                session.use(SwapEngine(read.respelled(word())))
            }
        }
    }

    override fun onDestroy() {
        destroyed = true
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        strings = localized()
        val view = KeyboardView(this, this, strings)
        keyboard = view
        // The system draws its own buttons under the keyboard. On light paper they must be dark.
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window?.window?.insetsController?.setSystemBarsAppearance(if (night) 0 else light, light)
            // From Android 15 the paper runs under those buttons, once the system's own pale
            // strip is out of the way. Before that the strip is black unless it is painted.
            window?.window?.isNavigationBarContrastEnforced = false
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                @Suppress("DEPRECATION")
                window?.window?.navigationBarColor = view.paper
            }
        }
        showIdle()
        return view
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        // An app can start input again in the field the cursor is already in, to say that its
        // text has changed. The session only starts afresh if that moved the cursor from where
        // the keyboard left it.
        val carriesOn = restarting && !cursor.moved(attribute.initialSelStart, attribute.initialSelEnd)
        cursor.start(attribute.initialSelStart, attribute.initialSelEnd)
        if (!carriesOn) session.enterField()
    }

    /**
     * The keyboard is about to be shown. [info] is as old as the last [onStartInput]: when the
     * keyboard was only hidden and is shown again, its cursor position is out of date, which is
     * why the cursor is not taken from it here.
     */
    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        fieldAllowed = isSwappable(info)
        fieldIsMasked = (info.inputType and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION)) ==
            (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
        if (!restarting) {
            session.enterField()
            keyboard?.startOn(digits = (info.inputType and InputType.TYPE_MASK_CLASS) in DIGIT_CLASSES)
        }
        showIdle()
    }

    /**
     * Never the full-screen editor Android offers a keyboard on a phone turned on its side. It
     * hides the app being typed into, and the keyboard is short enough there to sit under it.
     */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onFinishInputView(finishingInput: Boolean) {
        keyboard?.stopRepeating()
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (cursor.moved(newSelStart, newSelEnd)) {
            session.cursorMoved()
            showIdle()
        }
    }

    // ---------------------------------------------------------------- KeyboardView.Listener

    override fun onText(text: String) {
        if (currentInputConnection == null) return
        show(session.type(editor, text, swapShare()))
    }

    override fun onBackspace() {
        if (currentInputConnection == null) return
        session.delete(editor)
        showIdle()
    }

    override fun onEnter() {
        val ic = currentInputConnection ?: return
        val options = currentInputEditorInfo?.imeOptions ?: 0
        val action = options and EditorInfo.IME_MASK_ACTION
        val hasAction = (options and EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0 &&
            action != EditorInfo.IME_ACTION_NONE &&
            action != EditorInfo.IME_ACTION_UNSPECIFIED
        if (!hasAction) {
            // A new line is typed like any other key, so it can end a sentence and set off a swap.
            show(session.type(editor, "\n", swapShare()))
            return
        }
        session.send(editor, swapShare())
        ic.performEditorAction(action)
        showIdle()
    }

    override fun onSuggestion(word: String) {
        if (currentInputConnection == null) return
        show(session.pickSuggestion(editor, word, swapShare()))
    }

    override fun onUndoSwap() {
        session.undo(editor)
        showIdle()
    }

    override fun onTogglePause() {
        prefs.edit().putBoolean(KEY_PAUSED, !paused()).apply()
        session.forgetUndo()
        showIdle()
    }

    override fun onCycleIntensity() {
        prefs.edit().putInt(KEY_INTENSITY, (intensityIndex() + 1) % LEVELS.size).apply()
        showIdle()
    }

    /** Switches the spelling LeeBoard writes its word in: လီး, ယီး or lee. */
    override fun onCycleWord() {
        prefs.edit().putInt(KEY_WORD, (wordIndex() + 1) % WORDS.size).apply()
        dictionary?.let { session.use(SwapEngine(it.respelled(word()))) }
        showIdle()
    }

    override fun onHide() {
        requestHideSelf(0)
    }

    override fun onSwitchKeyboard() {
        val switched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToNextInputMethod(false)
        } else {
            false
        }
        if (!switched) {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
    }

    // ---------------------------------------------------------------- toolbar

    private fun show(feedback: Feedback) {
        when (feedback) {
            is Feedback.Swapped -> keyboard?.showSwap(feedback.original, word())
            is Feedback.Crowned -> keyboard?.showKing(feedback.streak)
            is Feedback.Suggestions -> keyboard?.showSuggestions(feedback.words)
            Feedback.Quiet -> showIdle()
        }
    }

    private fun showIdle() {
        keyboard?.showIdle(
            intensityLabel = strings.getString(LEVELS[intensityIndex()].label).replace(THE_WORD, word()),
            intensityLevel = intensityIndex(),
            intensityLevels = LEVELS.size,
            word = word(),
            paused = paused(),
        )
    }

    /**
     * A keyboard is given the system's language, even when the user has picked another one for
     * this app in Android's settings. This looks that choice up and applies it.
     */
    private fun localized(): Context {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
        val chosen = getSystemService(LocaleManager::class.java)?.applicationLocales
        if (chosen == null || chosen.isEmpty) return this
        val config = Configuration(resources.configuration)
        config.setLocales(chosen)
        return createConfigurationContext(config)
    }

    // ---------------------------------------------------------------- settings

    /** The share of matches to swap in this field right now, or null when swapping is off. */
    private fun swapShare(): Double? =
        if (fieldAllowed && !paused()) LEVELS[intensityIndex()].share else null

    private fun paused(): Boolean = prefs.getBoolean(KEY_PAUSED, false)

    private fun intensityIndex(): Int = prefs.getInt(KEY_INTENSITY, 1).coerceIn(0, LEVELS.size - 1)

    private fun wordIndex(): Int = prefs.getInt(KEY_WORD, 0).coerceIn(0, WORDS.size - 1)

    private fun word(): String = WORDS[wordIndex()]

    private fun isSwappable(info: EditorInfo): Boolean {
        if ((info.inputType and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false
        return (info.inputType and InputType.TYPE_MASK_VARIATION) !in BLOCKED_VARIATIONS
    }

    class Level(val label: Int, val share: Double)

    private companion object {
        const val TAG = "LeeBoard"
        const val PREFS = "leeboard"
        const val KEY_PAUSED = "paused"
        const val KEY_INTENSITY = "intensity"
        const val KEY_WORD = "word"

        val NOTHING_TO_SWAP = Dictionary(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

        /** Spellings of the word, strongest first. */
        val WORDS = listOf(THE_WORD, "ယီး", "lee")

        /** How often each level swaps a match. */
        val LEVELS = listOf(
            Level(R.string.level_rude, 0.25),
            Level(R.string.level_ruder, 0.60),
            Level(R.string.level_max, 0.95),
        )

        val BLOCKED_VARIATIONS = setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI,
        )

        /** Fields that take numbers: the keyboard opens on its digits there. */
        val DIGIT_CLASSES = setOf(InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME)
    }
}
