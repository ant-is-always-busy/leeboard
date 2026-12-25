package dev.leeboard.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SwapEngineTest {

    private val dictionary = Dictionary(
        addressTerms = listOf(
            Entry(listOf("အကို", "အစ်ကို"), "မေလိုး"),
            Entry(listOf("ညီလေး"), "မေလိုးလေး"),
            Entry(listOf("ညီ"), "မေလိုးလေး", standalone = true),
            Entry(listOf("အစ်မ", "ညီမ"), "ဖေလိုးမ"),
            Entry(listOf("အမ"), "ဖေလိုးမ", standalone = true),
        ),
        fixedPhrases = listOf(
            Entry(listOf("ဟုတ်"), "လီးပဲ", standalone = true),
            Entry(listOf("ဟုတ်ကဲ့"), "လီးပဲ", keepBeforeAddress = true),
            Entry(listOf("မရဘူး"), "လီးမှမရဘူး"),
            Entry(listOf("ဘာလုပ်နေတာလဲ", "ဘာလုပ်နေလဲ"), "လီးလုပ်နေတာလား"),
        ),
        nextWordTriggers = listOf("မင်္ဂလာပါ", "ချစ်တယ်"),
        suggestions = listOf("စောက်တောသား", "မေလိုး", "ဖေလိုးမ"),
        kingWords = listOf("လီး", "မေလိုး"),
    )

    private val always = SwapEngine(dictionary) { 0.0 }

    /** Types [keys] one character at a time, applying every swap, and returns the final text. */
    private fun type(keys: String, engine: SwapEngine = always, intensity: Double = 1.0): String {
        var text = ""
        var last: LastSwap? = null
        for (key in keys) {
            text += key
            val swap = engine.process(text, 1, intensity, last).swap ?: continue
            text = text.dropLast(swap.deleteCount) + swap.insert
            last = swap.memo
        }
        return text
    }

    @Test
    fun fixedPhraseFiresAsSoonAsItIsComplete() {
        assertEquals("လီးမှမရဘူး", type("မရဘူး"))
        assertEquals("လီးလုပ်နေတာလား", type("ဘာလုပ်နေလဲ"))
    }

    @Test
    fun standaloneTriggerWaitsForABoundary() {
        assertEquals("ဟုတ်", type("ဟုတ်"))
        assertEquals("လီးပဲ ", type("ဟုတ် "))
        assertEquals("မဟုတ်ဘူး ", type("မဟုတ်ဘူး "))
    }

    @Test
    fun sendingCountsAsABoundary() {
        val swap = always.processSend("ok ဟုတ်", 1.0)!!
        assertEquals("ဟုတ်", swap.deleted)
        assertEquals(swap.deleted.length, swap.deleteCount)
        assertEquals("လီးပဲ", swap.insert)
        // Already had its chance at the space.
        assertNull(always.processSend("ဟုတ် ", 1.0))
        assertNull(always.processSend("မဟုတ်", 1.0))
    }

    @Test
    fun longerTriggerWinsOverItsPrefix() {
        assertEquals("ဖေလိုးမ", type("ညီမ"))
        assertEquals("မေလိုးလေး", type("ညီလေး"))
        assertEquals("မေလိုးလေး ", type("ညီ "))
    }

    @Test
    fun shortAddressTermDoesNotFireInsideALongerWord() {
        assertEquals("အမေ", type("အမေ"))
        assertEquals("အမှန် ", type("အမှန် "))
    }

    @Test
    fun politeYesIsRestoredBeforeAnAddressTerm() {
        assertEquals("လီးပဲ", type("ဟုတ်ကဲ့"))
        assertEquals("ဟုတ်ကဲ့ မေလိုး", type("ဟုတ်ကဲ့ အစ်ကို"))
        assertEquals("ဟုတ်ကဲ့မေလိုး", type("ဟုတ်ကဲ့အစ်ကို"))
    }

    @Test
    fun swapRecordsExactlyWhatItRemoved() {
        val swap = always.process("abc မရဘူး", 1, 1.0).swap!!
        assertEquals("မရဘူး", swap.deleted)
        assertEquals(swap.deleted.length, swap.deleteCount)
        assertEquals("လီးမှမရဘူး", swap.insert)
    }

    @Test
    fun intensityDecidesWhetherAMatchIsSwapped() {
        val never = SwapEngine(dictionary) { 0.99 }
        assertEquals("မရဘူး", type("မရဘူး", never, intensity = 0.25))
        assertEquals("လီးမှမရဘူး", type("မရဘူး", always, intensity = 0.25))
    }

    @Test
    fun marksTypedInEitherOrderStillMatch() {
        // ို typed as ု then ိ
        val typed = "အစ်ကုိ"
        val swap = always.process(typed, 1, 1.0).swap!!
        assertEquals(typed, swap.deleted)
    }

    @Test
    fun kingIsCrownedOncePerSwearWord() {
        assertEquals("လီး", always.process("လီး", 1, 1.0).kingWord)
        assertNull(always.process("လီးပ", 1, 1.0).kingWord)
        assertNull(always.process("ကား", 1, 1.0).kingWord)
    }

    @Test
    fun nothingIsSwappedWhileHandsOff() {
        val result = always.process("လီးမှမရဘူး", 1, 1.0, handsOff = true)
        assertNull(result.swap)
    }

    @Test
    fun aSentenceThatMentionsAProtectedWordIsLeftAlone() {
        val careful = SwapEngine(dictionary.copy(protectedWords = listOf("ဘုရား"))) { 0.0 }
        assertEquals("ဘုရားမှာမရဘူး", type("ဘုရားမှာမရဘူး", careful))
        assertEquals("ဘုရားသွားမယ် အစ်ကို", type("ဘုရားသွားမယ် အစ်ကို", careful))
        // A standalone trigger fires on the mark that closes the sentence, which is still that sentence.
        assertEquals("ဘုရား ဟုတ်။", type("ဘုရား ဟုတ်။", careful))
        assertNull(careful.processSend("ဘုရား ဟုတ်", 1.0))
        // The sentence after it is swapped as usual.
        assertEquals("ဘုရားသွားမယ်။လီးမှမရဘူး", type("ဘုရားသွားမယ်။မရဘူး", careful))
    }

    @Test
    fun greetingsAndWellWishesGetSuggestionsNotSwaps() {
        val result = always.process("မင်္ဂလာပါ", 1, 1.0)
        assertNull(result.swap)
        assertEquals(dictionary.suggestions, result.suggestions)
        assertEquals(dictionary.suggestions, always.process("ချစ်တယ် ", 1, 1.0).suggestions)
    }

    @Test
    fun tappedSuggestionIsLeftAlone() {
        val result = always.process("မင်္ဂလာပါ မေလိုး", 5, 1.0, fromSuggestion = true)
        assertNull(result.swap)
        assertNull(result.kingWord)
        assertTrue(result.suggestions.isEmpty())
    }
}
