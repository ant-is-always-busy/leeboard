package dev.leeboard

import dev.leeboard.engine.SwapEngine
import dev.leeboard.engine.TypingSession
import dev.leeboard.engine.respelled
import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Checks on the files the app ships: that they load, and that the keyboard can use what is in them. */
class ShippedDataTest {

    private val dictionary = shippedDictionary()

    /** Every key press there is, a held ဪ included. */
    private val allKeys: List<String> =
        (KeyLayout.BASE_ROWS + KeyLayout.SHIFT_ROWS + KeyLayout.NUMBER_ROWS).flatten() +
            KeyLayout.HELD.values + listOf(" ", "\n", KeyLayout.FULL_STOP)

    private fun typeable(text: String): Boolean {
        // Typist goes by the keys on the layers; a held key adds its character.
        val held = KeyLayout.HELD.entries.fold(text) { acc, (key, value) -> acc.replace(value, key) }
        return Typist.keysFor(held) != null
    }

    @Test
    fun theAssetsLoadAndHoldWhatTheReadmeSays() {
        assertNotNull(dictionary.nounTagger)
        assertEquals(4335, dictionary.nouns.size)
        assertTrue(dictionary.addressTerms.isNotEmpty() && dictionary.fixedPhrases.isNotEmpty())
        assertEquals(listOf("ဘုရား", "ဘုရားသခင်", "ဘုန်းကြီး", "တရား", "ဗလီ"), dictionary.protectedWords)
    }

    @Test
    fun everyStandardBurmeseCharacterCanBeTyped() {
        val consonants = ('\u1000'..'\u1021')
        val independentVowels = listOf('\u1023', '\u1024', '\u1025', '\u1026', '\u1027', '\u1029', '\u102A')
        val marks = ('\u102B'..'\u1032') + ('\u1036'..'\u103F')
        // ၎ is only ever written in ၎င်း, which has a key of its own.
        val digitsAndPunctuation = ('\u1040'..'\u104F') - '\u104E'
        val missing = (consonants + independentVowels + marks + digitsAndPunctuation).filterNot { typeable(it.toString()) }
        assertEquals(emptyList(), missing)
        assertTrue(typeable("၎င်း"))
    }

    @Test
    fun everythingTheDictionaryWaitsForCanBeTyped() {
        val waitedFor = (dictionary.addressTerms + dictionary.fixedPhrases).flatMap { it.triggers } +
            dictionary.nextWordTriggers + dictionary.kingWords + dictionary.sentenceEnders +
            dictionary.protectedWords + dictionary.protectedExceptions
        assertEquals(emptyList(), waitedFor.filterNot { typeable(it) })
    }

    @Test
    fun theTaggersOwnNounListIsTheShippedOne() {
        // Line 2 of the model is the list it was trained with. If nouns.json has changed since,
        // the model is stale: run `python tagger/train.py --write`.
        val trainedWith = File("src/main/assets/tagger.txt").useLines { it.elementAt(1) }.split(' ').toSet()
        assertEquals(dictionary.nouns.map { SwapEngine.normalize(it) }.toSet(), trainedWith)
    }

    @Test
    fun noRunOfKeysCanMakeTheKeyboardThrow() {
        // Random typing with every rule switched on, in each spelling: letters, marks in orders no
        // one would type, deletes, undo, send, suggestions, a field emptied half way.
        for ((round, spelling) in listOf("လီး", "ယီး", "lee").withIndex()) {
            val random = Random(2026 + round)
            val session = TypingSession(SwapEngine(dictionary.respelled(spelling)) { random.nextDouble() })
            val field = Field()
            val phrases = (dictionary.addressTerms + dictionary.fixedPhrases).flatMap { it.triggers } +
                dictionary.nextWordTriggers + dictionary.kingWords + dictionary.protectedWords +
                listOf("ကားမောင်းနေတယ်", "ထမင်းစားပြီးပြီလား", "ဈေးသွားမယ်", "လက်ခံတယ်")
            repeat(40_000) {
                when (random.nextInt(100)) {
                    in 0..59 -> session.type(field, allKeys.random(random), if (random.nextInt(20) == 0) null else 1.0)
                    in 60..79 -> Typist.keysFor(phrases.random(random))!!.forEach { session.type(field, it, 0.95) }
                    in 80..89 -> session.delete(field)
                    in 90..92 -> session.undo(field)
                    in 93..94 -> session.send(field, 1.0)
                    in 95..96 -> session.pickSuggestion(field, dictionary.suggestions.random(random), 1.0)
                    97 -> session.cursorMoved()
                    98 -> field.text.setLength(0)
                    else -> session.enterField()
                }
                if (field.text.length > 600) field.text.delete(0, 300)
            }
        }
    }

    @Test
    fun withSwappingOffTheFieldHoldsExactlyWhatWasTyped() {
        val session = TypingSession(SwapEngine(dictionary) { 0.0 })
        for (line in File("../tagger/data/eval-natural.txt").readLines().take(150)) {
            val text = line.filterNot { it in "[]{}<>" }
            val keys = Typist.keysFor(text) ?: continue
            val field = Field()
            session.enterField()
            keys.forEach { session.type(field, it, null) }
            assertEquals(text, field.text.toString())
        }
    }
}
