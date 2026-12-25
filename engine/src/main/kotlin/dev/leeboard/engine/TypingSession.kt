package dev.leeboard.engine

import java.text.BreakIterator

/** The text field being typed into, as far as a [TypingSession] needs it. */
interface Editor {
    /** Up to [count] characters before the cursor. Empty when the field will not say. */
    fun textBefore(count: Int): String

    fun hasSelection(): Boolean

    /** Types [text]: it replaces the selection, or goes in at the cursor. */
    fun insert(text: String)

    /** Deletes [count] characters before the cursor and types [text] in their place, as one edit. */
    fun replaceBefore(count: Int, text: String)

    /**
     * Presses the delete key, for when there is no text before the cursor to remove. Some fields
     * give that a meaning of their own: joining two list items, removing a chip.
     */
    fun pressDelete()
}

/** What the keyboard should show after a keystroke. */
sealed interface Feedback {
    /** Nothing to show. */
    data object Quiet : Feedback

    /** [original] was swapped. Until the next key, delete or [TypingSession.undo] puts it back. */
    data class Swapped(val original: String) : Feedback

    /** The user swore unaided, for the [streak]th time running. */
    data class Crowned(val streak: Int) : Feedback

    data class Suggestions(val words: List<String>) : Feedback
}

/**
 * Everything LeeBoard remembers between keystrokes, and what each key does to the text. The
 * keyboard hands it every key press and an [Editor] to act on; [SwapEngine] decides the swaps.
 *
 * Each method takes `swapShare`: the share of matches to swap, from 0.0 to 1.0, or null when
 * swapping is off (the keyboard is paused, or the field is a password, an address, a number).
 */
class TypingSession(private var engine: SwapEngine) {

    /** The most recent swap, kept for the ဟုတ်ကဲ့ + address-term rule until the user types on. */
    private var lastSwap: LastSwap? = null
    private var typedSinceSwap = 0

    /** Set straight after a swap, so the next delete restores the original. */
    private var undoable: Swap? = null

    /** King mode: the user typed a swear word unaided, so this sentence is left alone. */
    private var handsOff = false
    private var streak = 0

    /** The noun rule's roll for the sentence being typed; null until it has been rolled for. */
    private var nounVerdict: Boolean? = null

    /**
     * Whether a protected word has been seen in the sentence being typed. The engine only looks
     * back so far, so the session remembers it for sentences longer than that.
     */
    private var protectedSentence = false

    /**
     * True when the cursor has landed in a sentence the session did not see typed. It may have a
     * protected word further back than the engine looks, so the next key reads further.
     */
    private var sentenceUnread = true

    /** Where the user is in a syllable that started with ေ. See [type]. */
    private var eState = E_NONE

    /** Whether the cursor has been moved since that ေ was typed or put in place. */
    private var movedSinceE = false

    /** Switches to another engine: the dictionary or the spelling of the word has changed. */
    fun use(engine: SwapEngine) {
        this.engine = engine
        undoable = null
        lastSwap = null
    }

    /** The cursor has landed in a field. */
    fun enterField() {
        eState = E_NONE
        cursorMoved()
    }

    /**
     * The user has put the cursor somewhere else in the field. The swap just made can no longer
     * be undone from there, and whatever sentence the cursor is in now starts with a clean slate.
     */
    fun cursorMoved() {
        lastSwap = null
        undoable = null
        movedSinceE = true
        startSentence()
        sentenceUnread = true
    }

    /** The last swap can no longer be undone. */
    fun forgetUndo() {
        undoable = null
    }

    /** A key that types [key], which may be several characters. */
    fun type(editor: Editor, key: String, swapShare: Double?): Feedback {
        val before = editor.textBefore(1)
        // Nothing before the cursor: whatever sentence there was is gone, perhaps sent with the
        // app's own button, which the keyboard is never told about.
        if (before.isEmpty()) startSentence()

        // ေ is typed before its consonant and medials are typed after it, as on other Burmese
        // keyboards. Text is stored consonant, medials, ေ, so move ေ back behind them.
        val joinsConsonant = eState == E_TYPED && isConsonant(key)
        val joinsMedial = eState == E_PLACED && key in MEDIALS
        val typed: String
        if ((joinsConsonant || joinsMedial) && eIsStillThere(before)) {
            typed = key + E_VOWEL
            editor.replaceBefore(1, typed)
            eState = E_PLACED
        } else {
            typed = key
            editor.insert(typed)
            eState = if (key == E_VOWEL) E_TYPED else E_NONE
        }
        movedSinceE = false
        return afterKey(editor, typed, fromSuggestion = false, swapShare)
    }

    /**
     * Whether the ေ this session typed is still the character before the cursor, [before]. It is
     * not if the cursor has been moved since, even onto another ေ. A password field on a web page
     * will not say what is before the cursor: there the session trusts that nothing has moved.
     */
    private fun eIsStillThere(before: String): Boolean =
        !movedSinceE && (before == E_VOWEL || before.isEmpty())

    /** A tap on a suggested [word]. It is typed as it is, after a space if one is needed. */
    fun pickSuggestion(editor: Editor, word: String, swapShare: Double?): Feedback {
        val previous = editor.textBefore(1)
        val typed = if (previous.isEmpty() || previous == " ") word else " $word"
        editor.insert(typed)
        eState = E_NONE
        return afterKey(editor, typed, fromSuggestion = true, swapShare)
    }

    /** The delete key: takes back the swap that has just happened, or else deletes. */
    fun delete(editor: Editor) {
        if (undo(editor)) return
        eState = E_NONE
        if (editor.hasSelection()) {
            editor.insert("")
        } else {
            val before = editor.textBefore(DELETE_LOOKS_BACK)
            if (before.isEmpty()) editor.pressDelete() else editor.replaceBefore(lastUnit(before), "")
        }
        // Deleting everything starts afresh: no sentence is left to be spared or hit.
        if (editor.textBefore(1).isEmpty()) startSentence()
    }

    /**
     * Puts back what the last swap removed. Returns false, and forgets the swap, if there is none
     * or its text is no longer right before the cursor: the user has moved on.
     */
    fun undo(editor: Editor): Boolean {
        val swap = undoable ?: return false
        undoable = null
        if (editor.hasSelection() || editor.textBefore(swap.insert.length) != swap.insert) return false
        editor.replaceBefore(swap.insert.length, swap.deleted)
        lastSwap = null
        eState = E_NONE
        // The user turned the swap down: spare the rest of its sentence, unless the swap closed it.
        val closedSentence = swap.deleted.lastOrNull()?.let { it in SwapEngine.SENTENCE_ENDS } == true
        if (!closedSentence) nounVerdict = false
        return true
    }

    /**
     * The message is about to be sent with the field's action key. Its end gets the chance a typed
     * boundary would get; the caller then performs the action.
     */
    fun send(editor: Editor, swapShare: Double?) {
        // With text selected the action key has nothing to finish: a swap would overwrite it.
        if (swapShare != null && !editor.hasSelection()) {
            val before = editor.textBefore(CONTEXT_LENGTH)
            lookForProtectedWord(editor, before)
            engine.processSend(before, swapShare, lastSwap, handsOff || protectedSentence, nounVerdict)
                ?.let { editor.replaceBefore(it.deleteCount, it.insert) }
        }
        eState = E_NONE
        undoable = null
        lastSwap = null
        startSentence()
    }

    private fun afterKey(editor: Editor, typed: String, fromSuggestion: Boolean, swapShare: Double?): Feedback {
        undoable = null
        typedSinceSwap += typed.length
        if (typedSinceSwap > FORGET_SWAP_AFTER) lastSwap = null
        // The mark that closes a sentence still belongs to it, so the sentence's state is only
        // dropped once the engine has seen the mark.
        val endsSentence = typed.any { it in SwapEngine.SENTENCE_ENDS }

        if (swapShare == null) {
            if (endsSentence) startSentence()
            return Feedback.Quiet
        }

        val before = editor.textBefore(CONTEXT_LENGTH)
        lookForProtectedWord(editor, before)
        val result = engine.process(
            textBeforeCursor = before,
            typedLength = typed.length,
            intensity = swapShare,
            lastSwap = lastSwap,
            fromSuggestion = fromSuggestion,
            handsOff = handsOff || protectedSentence,
            nounVerdict = nounVerdict,
        )
        nounVerdict = result.nounVerdict
        if (endsSentence) startSentence()

        val swap = result.swap
        return when {
            swap != null -> {
                editor.replaceBefore(swap.deleteCount, swap.insert)
                lastSwap = swap.memo
                typedSinceSwap = 0
                undoable = swap
                streak = 0
                eState = E_NONE
                Feedback.Swapped(swap.memo.original)
            }
            result.kingWord != null -> {
                handsOff = true
                lastSwap = null
                streak += 1
                Feedback.Crowned(streak)
            }
            result.suggestions.isNotEmpty() -> Feedback.Suggestions(result.suggestions)
            else -> Feedback.Quiet
        }
    }

    private fun startSentence() {
        handsOff = false
        nounVerdict = null
        protectedSentence = false
    }

    /** Notes whether the sentence that ends in [before] mentions a protected word. */
    private fun lookForProtectedWord(editor: Editor, before: String) {
        val sentence = if (sentenceUnread) editor.textBefore(SENTENCE_LOOKS_BACK) else before
        sentenceUnread = false
        if (engine.mentionsProtectedWord(sentence)) protectedSentence = true
    }

    /**
     * How many characters the delete key takes off the end of [before]. Letters and their marks
     * go one at a time, as on other Burmese keyboards. An emoji goes whole, however many pieces it
     * is made of: a family, a flag, a thumb with a skin tone.
     */
    private fun lastUnit(before: String): Int {
        val last = before.codePointBefore(before.length)
        if (last < FIRST_SYMBOL || Character.isLetterOrDigit(last)) return Character.charCount(last)
        // A joiner left at the end of pasted text belongs to no emoji. Left to the rule below it
        // would take the syllable before it along.
        if (last == ZERO_WIDTH_JOINER || last == ZERO_WIDTH_NON_JOINER) return 1
        val breaks = BreakIterator.getCharacterInstance()
        breaks.setText(before)
        breaks.last()
        val start = breaks.previous()
        return if (start == BreakIterator.DONE) Character.charCount(last) else before.length - start
    }

    private fun isConsonant(key: String): Boolean =
        key.length == 1 && (key[0] in 'က'..'အ' || key[0] == 'ဿ')

    private companion object {
        /** How much text before the cursor the engine looks at. The noun rule needs the sentence. */
        const val CONTEXT_LENGTH = 200

        /** How far back a sentence is read for a protected word when the session did not see it typed. */
        const val SENTENCE_LOOKS_BACK = 2000

        /** After this many typed characters the last swap is no longer relevant. */
        const val FORGET_SWAP_AFTER = 12

        /** Enough to hold the longest emoji, which is several joined together. */
        const val DELETE_LOOKS_BACK = 32

        /** Below this, Unicode is letters and marks; the pieces emoji are built from come after. */
        const val FIRST_SYMBOL = 0x2000
        const val ZERO_WIDTH_NON_JOINER = 0x200C
        const val ZERO_WIDTH_JOINER = 0x200D

        /** No ေ pending. */
        const val E_NONE = 0

        /** ေ was just typed and is waiting for its consonant. */
        const val E_TYPED = 1

        /** ေ has been moved behind its consonant; medials typed next go in front of it. */
        const val E_PLACED = 2

        const val E_VOWEL = "ေ"
        val MEDIALS = setOf("ျ", "ြ", "ွ", "ှ")
    }
}
