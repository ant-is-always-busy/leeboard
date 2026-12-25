package dev.leeboard.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A text field in memory: text, a cursor, and optionally a selection that ends at the cursor. It
 * answers as an Android field does: the text before the cursor is the text before the selection.
 */
class FakeEditor(var text: String = "") : Editor {
    var cursor = text.length
    var selectionStart = cursor
    var deletePresses = 0

    override fun textBefore(count: Int): String = text.substring(maxOf(0, selectionStart - count), selectionStart)

    override fun hasSelection(): Boolean = selectionStart != cursor

    override fun insert(text: String) {
        this.text = this.text.substring(0, selectionStart) + text + this.text.substring(cursor)
        cursor = selectionStart + text.length
        selectionStart = cursor
    }

    override fun replaceBefore(count: Int, text: String) {
        val from = maxOf(0, selectionStart - count)
        this.text = this.text.substring(0, from) + this.text.substring(selectionStart)
        cursor -= selectionStart - from
        selectionStart = from
        insert(text)
    }

    override fun pressDelete() {
        deletePresses++
    }

    fun moveCursor(to: Int) {
        cursor = to
        selectionStart = to
    }
}

/**
 * The keys that type [text]: one per character, with ေ pressed before the consonant it follows,
 * as it is on the keyboard.
 */
fun keysFor(text: String): List<String> {
    val keys = mutableListOf<String>()
    for (c in text) {
        if (c == 'ေ') {
            var at = keys.size
            while (at > 0 && keys[at - 1] in setOf("ျ", "ြ", "ွ", "ှ")) at--
            keys.add(maxOf(0, at - 1), "ေ")
        } else {
            keys.add(c.toString())
        }
    }
    return keys
}

class TypingSessionTest {

    private val dictionary = Dictionary(
        addressTerms = listOf(Entry(listOf("အစ်ကို"), "မေလိုး")),
        fixedPhrases = listOf(
            Entry(listOf("ဟုတ်"), "လီးပဲ", standalone = true),
            Entry(listOf("ဟုတ်ကဲ့"), "လီးပဲ", keepBeforeAddress = true),
            Entry(listOf("မရဘူး"), "လီးမှမရဘူး"),
        ),
        nextWordTriggers = listOf("မင်္ဂလာပါ"),
        suggestions = listOf("စောက်တောသား", "မေလိုး", "ဖေလိုးမ"),
        kingWords = listOf("လီး", "မေလိုး"),
        nouns = listOf("ကား", "ရုံး"),
        sentenceEnders = listOf("တယ်", "မယ်", "နော်"),
    )

    private fun session() = TypingSession(SwapEngine(dictionary) { 0.0 })

    private fun TypingSession.typeText(editor: FakeEditor, text: String, swapShare: Double? = 1.0): Feedback {
        var last: Feedback = Feedback.Quiet
        for (key in keysFor(text)) last = type(editor, key, swapShare)
        return last
    }

    @Test
    fun eVowelGoesBehindItsConsonantAndItsMedials() {
        val editor = FakeEditor()
        val session = session()
        for (key in listOf("ေ", "န")) session.type(editor, key, null)
        assertEquals("နေ", editor.text)
        for (key in listOf(" ", "ေ", "မ", "ြ")) session.type(editor, key, null)
        assertEquals("နေ မြေ", editor.text)
        // Only a consonant picks it up, and only straight away.
        for (key in listOf(" ", "ေ", " ", "က")) session.type(editor, key, null)
        assertEquals("နေ မြေ ေ က", editor.text)
    }

    @Test
    fun eVowelStaysPutIfTheCursorMovedAwayFromIt() {
        val editor = FakeEditor("ကခ")
        val session = session()
        session.type(editor, "ေ", null)
        editor.moveCursor(1)
        session.type(editor, "န", null)
        assertEquals("ကနခေ", editor.text)
    }

    @Test
    fun eVowelIsStillMovedInAFieldThatWillNotSayWhatItHolds() {
        val field = FakeEditor()
        val silent = object : Editor by field {
            override fun textBefore(count: Int): String = ""
        }
        val session = session()
        for (key in listOf("ေ", "န")) session.type(silent, key, null)
        assertEquals("နေ", field.text)
        // But not once the cursor has been moved: the ေ may no longer be what is before it.
        session.type(silent, "ေ", null)
        session.cursorMoved()
        session.type(silent, "က", null)
        assertEquals("နေေက", field.text)
    }

    @Test
    fun nothingIsSwappedWhileSwappingIsOff() {
        val editor = FakeEditor()
        assertEquals(Feedback.Quiet, session().typeText(editor, "ကားမောင်းတယ် မရဘူး", swapShare = null))
        assertEquals("ကားမောင်းတယ် မရဘူး", editor.text)
    }

    @Test
    fun deleteStraightAfterASwapPutsTheTextBack() {
        val editor = FakeEditor()
        val session = session()
        assertEquals(Feedback.Swapped("မရဘူး"), session.typeText(editor, "ဒါ မရဘူး"))
        assertEquals("ဒါ လီးမှမရဘူး", editor.text)
        session.delete(editor)
        assertEquals("ဒါ မရဘူး", editor.text)
        // Only straight after: the next delete is an ordinary one.
        session.delete(editor)
        assertEquals("ဒါ မရဘူ", editor.text)
    }

    @Test
    fun aSwapThatWasUndoneIsNotMadeAgainInThatSentence() {
        val editor = FakeEditor()
        val session = session()
        session.typeText(editor, "ကားမောင်းတယ်")
        assertEquals("လီးမောင်းတယ်", editor.text)
        assertTrue(session.undo(editor))
        session.typeText(editor, "နော်။")
        assertEquals("ကားမောင်းတယ်နော်။", editor.text)
        // The next sentence is rolled for afresh.
        session.typeText(editor, "ကားမောင်းတယ်")
        assertEquals("ကားမောင်းတယ်နော်။လီးမောင်းတယ်", editor.text)
    }

    @Test
    fun emptyingTheFieldStartsAfresh() {
        val editor = FakeEditor()
        val session = session()
        session.typeText(editor, "ကားမောင်းတယ်")
        session.undo(editor)
        while (editor.text.isNotEmpty()) session.delete(editor)
        session.typeText(editor, "ကားမောင်းတယ်")
        assertEquals("လီးမောင်းတယ်", editor.text)
    }

    @Test
    fun undoDoesNothingOnceTheCursorHasMoved() {
        val editor = FakeEditor()
        val session = session()
        session.typeText(editor, "ကားမောင်းတယ်")
        editor.moveCursor(3)
        session.delete(editor)
        assertEquals("လီမောင်းတယ်", editor.text)
        assertFalse(session.undo(editor))
    }

    @Test
    fun aNewLineEndsTheSentence() {
        val editor = FakeEditor()
        session().typeText(editor, "ကားမောင်းနေ\n")
        assertEquals("လီးမောင်းနေ\n", editor.text)
    }

    @Test
    fun sendingGivesTheEndOfTheMessageItsChance() {
        val editor = FakeEditor()
        val session = session()
        session.typeText(editor, "ကားမောင်းနေ")
        session.send(editor, 1.0)
        assertEquals("လီးမောင်းနေ", editor.text)

        val reply = FakeEditor()
        session.typeText(reply, "ဟုတ်")
        session.send(reply, 1.0)
        assertEquals("လီးပဲ", reply.text)

        val quiet = FakeEditor()
        session.typeText(quiet, "ဟုတ်", swapShare = null)
        session.send(quiet, null)
        assertEquals("ဟုတ်", quiet.text)
    }

    @Test
    fun politeYesComesBackBeforeAnAddressTermTypedSoonAfter() {
        val soon = FakeEditor()
        session().typeText(soon, "ဟုတ်ကဲ့ အစ်ကို")
        assertEquals("ဟုတ်ကဲ့ မေလိုး", soon.text)

        val late = FakeEditor()
        session().typeText(late, "ဟုတ်ကဲ့ ဒီနေ့ပဲဆိုရင် အစ်ကို")
        assertEquals("လီးပဲ ဒီနေ့ပဲဆိုရင် မေလိုး", late.text)
    }

    @Test
    fun aTappedSuggestionIsTypedAsItIsAfterASpace() {
        val editor = FakeEditor()
        val session = session()
        val offered = session.typeText(editor, "မင်္ဂလာပါ")
        assertIs<Feedback.Suggestions>(offered)
        assertEquals(Feedback.Quiet, session.pickSuggestion(editor, offered.words[1], 1.0))
        assertEquals("မင်္ဂလာပါ မေလိုး", editor.text)
    }

    @Test
    fun swearingUnaidedMakesAKingForTheRestOfTheSentence() {
        val editor = FakeEditor()
        val session = session()
        assertEquals(Feedback.Crowned(1), session.typeText(editor, "လီး"))
        session.typeText(editor, " ကားမောင်းတယ်။")
        assertEquals("လီး ကားမောင်းတယ်။", editor.text)
        assertEquals(Feedback.Crowned(2), session.typeText(editor, "မေလိုး"))
        // A swap ends the streak, and the sentence after a king's is swapped as usual.
        session.typeText(editor, "။ကားမောင်းတယ်။")
        assertEquals("လီး ကားမောင်းတယ်။မေလိုး။လီးမောင်းတယ်။", editor.text)
        assertEquals(Feedback.Crowned(1), session.typeText(editor, "လီး"))
    }

    @Test
    fun deleteRemovesTheSelectionOrOneWholeCharacter() {
        val selected = FakeEditor("ကားမောင်း")
        selected.selectionStart = 3
        session().delete(selected)
        assertEquals("ကား", selected.text)

        val emoji = FakeEditor("က\uD83D\uDE00")
        session().delete(emoji)
        assertEquals("က", emoji.text)

        // An emoji made of several goes whole: a family, a flag, a thumb with a skin tone.
        for (joined in listOf("\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67", "\uD83C\uDDF2\uD83C\uDDF2", "\uD83D\uDC4D\uD83C\uDFFD")) {
            val field = FakeEditor("က$joined")
            session().delete(field)
            assertEquals("က", field.text)
        }

        // Burmese goes a mark at a time.
        val syllable = FakeEditor("နေ")
        session().delete(syllable)
        assertEquals("န", syllable.text)

        // A joiner at the end of pasted text goes alone, and does not take the syllable with it.
        val joiner = FakeEditor("ကျွန်\u200C")
        session().delete(joiner)
        assertEquals("ကျွန်", joiner.text)

        val empty = FakeEditor()
        session().delete(empty)
        assertEquals(1, empty.deletePresses)
    }

    @Test
    fun aProtectedWordStillProtectsASentenceLongerThanTheEngineLooksBack() {
        val session = TypingSession(SwapEngine(dictionary.copy(protectedWords = listOf("ဘုရား"))) { 0.0 })
        val editor = FakeEditor()
        val long = "ဘုရား " + "ကခ ".repeat(70) + "အစ်ကို"
        session.typeText(editor, long)
        assertEquals(long, editor.text)
        // The sentence after it is fair game again.
        session.typeText(editor, "။အစ်ကို")
        assertEquals("$long။မေလိုး", editor.text)

        // Going back to fix a typo does not make the keyboard forget the word.
        val revisited = FakeEditor(long.removeSuffix("အစ်ကို"))
        session.cursorMoved()
        session.typeText(revisited, "အစ်ကို")
        assertEquals(long, revisited.text)
    }

    @Test
    fun theActionKeyLeavesSelectedTextAlone() {
        val editor = FakeEditor("ကားမောင်း")
        editor.selectionStart = 3
        session().send(editor, 1.0)
        assertEquals("ကားမောင်း", editor.text)
    }

    @Test
    fun aFieldEmptiedByTheAppStartsAfresh() {
        // A chat app's own send button clears the field and tells the keyboard nothing.
        val editor = FakeEditor()
        val session = session()
        session.typeText(editor, "ကားမောင်းတယ်")
        session.undo(editor)
        editor.text = ""
        editor.moveCursor(0)
        session.typeText(editor, "ကားမောင်းတယ်")
        assertEquals("လီးမောင်းတယ်", editor.text)

        editor.text = ""
        editor.moveCursor(0)
        assertEquals(Feedback.Crowned(1), session.typeText(editor, "လီး"))
        editor.text = ""
        editor.moveCursor(0)
        session.typeText(editor, "မရဘူး")
        assertEquals("လီးမှမရဘူး", editor.text)
    }

    @Test
    fun eVowelIsNotMovedOntoByACursorThatLandsBehindAnotherOne() {
        val editor = FakeEditor("မေ ")
        val session = session()
        session.type(editor, "ေ", null)
        editor.moveCursor(2)
        session.cursorMoved()
        session.type(editor, "က", null)
        assertEquals("မေက ေ", editor.text)
    }

    @Test
    fun aMessageLongerThanTheEngineLooksBackIsStillSwappedAtItsEnd() {
        val editor = FakeEditor()
        // 360 characters with no noun in them and nothing that ends a sentence.
        val filler = "ငါမသိ ".repeat(60)
        session().typeText(editor, filler + "ကားမောင်းတယ်")
        assertEquals(filler + "လီးမောင်းတယ်", editor.text)
    }

    @Test
    fun movingTheCursorForgetsTheUndoAndStartsTheSentenceAfresh() {
        val editor = FakeEditor()
        val session = session()
        session.typeText(editor, "ဒါ မရဘူး")
        session.cursorMoved()
        session.delete(editor)
        assertEquals("ဒါ လီးမှမရဘူ", editor.text)

        val spared = FakeEditor()
        session.enterField()
        session.typeText(spared, "ကားမောင်းတယ်")
        session.undo(spared)
        session.cursorMoved()
        session.typeText(spared, "နော်")
        assertEquals("လီးမောင်းတယ်နော်", spared.text)
    }

    @Test
    fun typingReplacesTheSelection() {
        val editor = FakeEditor("ကားမောင်း")
        editor.selectionStart = 3
        session().type(editor, "က", null)
        assertEquals("ကားက", editor.text)
    }

    @Test
    fun aNewEngineForgetsTheSwapOfTheOldOne() {
        val editor = FakeEditor()
        val session = session()
        session.typeText(editor, "ဒါ မရဘူး")
        session.use(SwapEngine(dictionary.respelled("lee")) { 0.0 })
        session.delete(editor)
        assertEquals("ဒါ လီးမှမရဘူ", editor.text)
    }
}
