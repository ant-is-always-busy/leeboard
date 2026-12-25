package dev.leeboard.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NounRuleTest {

    private val dictionary = Dictionary(
        addressTerms = listOf(
            Entry(listOf("အစ်ကို"), "မေလိုး"),
        ),
        fixedPhrases = listOf(
            Entry(listOf("မရဘူး"), "လီးမှမရဘူး"),
            Entry(listOf("ကျေးဇူးပါ"), "မင်းစောက်ကျေးဇူး လီးမှမမေ့ဘူး"),
        ),
        nextWordTriggers = listOf("ကံကောင်းပါစေ"),
        suggestions = listOf("စောက်တောသား", "မေလိုး", "ဖေလိုးမ"),
        kingWords = listOf("လီး", "မေလိုး"),
        nouns = listOf("ကား", "ရုံး", "ထမင်း", "ဆိုင်", "ထမင်းဆိုင်ခန်း", "မောင်", "ကံ", "တော", "သား", "ကျေးဇူး", "ကမ္ဘာ"),
        sentenceEnders = listOf("တယ်", "မယ်", "လား", "နော်", "ဘူး", "ပါ"),
    )

    private val always = SwapEngine(dictionary) { 0.0 }
    private val never = SwapEngine(dictionary) { 0.99 }

    /**
     * Types [keys] one character at a time the way the keyboard does: every swap is applied, and
     * the sentence's state is dropped once a closing mark has been processed.
     */
    private fun type(keys: String, engine: SwapEngine = always, intensity: Double = 1.0): String {
        var text = ""
        var last: LastSwap? = null
        var verdict: Boolean? = null
        var handsOff = false
        for (key in keys) {
            text += key
            val result = engine.process(text, 1, intensity, last, handsOff = handsOff, nounVerdict = verdict)
            verdict = result.nounVerdict
            if (result.kingWord != null) handsOff = true
            if (key in SwapEngine.SENTENCE_ENDS) {
                verdict = null
                handsOff = false
            }
            val swap = result.swap ?: continue
            text = text.dropLast(swap.deleteCount) + swap.insert
            last = swap.memo
        }
        return text
    }

    @Test
    fun nounsAreSwappedWhenTheSentenceEnds() {
        assertEquals("လီးမောင်းနေတယ်", type("ကားမောင်းနေတယ်"))
        assertEquals("လီးစားမလား", type("ထမင်းစားမလား"))
    }

    @Test
    fun nothingHappensBeforeTheSentenceEnds() {
        assertEquals("ကားမောင်းနေ", type("ကားမောင်းနေ"))
    }

    @Test
    fun everyNounInTheSentenceIsSwappedAndPronounsAreLeftAlone() {
        assertEquals("ငါ လီးနဲ့ လီးသွားမယ်", type("ငါ ကားနဲ့ ရုံးသွားမယ်"))
    }

    @Test
    fun compoundKeepsItsTail() {
        assertEquals("လီးဆိုင်သွားမယ်", type("ထမင်းဆိုင်သွားမယ်"))
        // Still a tail when the sentence is looked at again, at its closing mark.
        assertEquals("လီးဆိုင်သွားမယ်။", type("ထမင်းဆိုင်သွားမယ်။"))
        assertEquals("လီးဆိုင်သွားမယ် လီးနဲ့နော်", type("ထမင်းဆိုင်သွားမယ် ကားနဲ့နော်"))
    }

    @Test
    fun longestNounWins() {
        assertEquals("လီးသွားမယ်", type("ထမင်းဆိုင်ခန်းသွားမယ်"))
    }

    @Test
    fun closingMarkEndsASentenceThatHasNoParticle() {
        assertEquals("လီးပဲ။", type("ကားပဲ။"))
        assertEquals("လီးပဲ?", type("ကားပဲ?"))
    }

    @Test
    fun onlyTheCurrentSentenceIsSwapped() {
        val text = "ကားပဲ။ရုံးသွားမယ်"
        val swap = always.process(text, 1, 1.0).swap!!
        assertEquals("ရုံးသွားမယ်", swap.deleted)
        assertEquals("လီးသွားမယ်", swap.insert)
    }

    @Test
    fun nounMustFillWholeSyllables() {
        // မောင် is a noun; မောင်း (to drive) is another syllable and is not.
        assertEquals("မောင်းတယ်", type("မောင်းတယ်"))
        assertEquals("လီးလာတယ်", type("မောင်လာတယ်"))
    }

    @Test
    fun syllablesBreakWhereBurmeseBreaksThem() {
        val text = "ကမ္ဘာကြီးမင်္ဂလာ"
        val starts = text.indices.filter { SwapEngine.isSyllableStart(text, it) }.map { text[it] }
        assertEquals(listOf('က', 'က', 'မ', 'လ'), starts)
        assertEquals("လီးကြီးလား", type("ကမ္ဘာကြီးလား"))
    }

    @Test
    fun fixedPhrasesStillComeFirst() {
        assertEquals("လီးမှမရဘူး", type("မရဘူး"))
        // The fixed phrase takes the keystroke that completes it; the noun before it stays.
        assertEquals("ကား လီးမှမရဘူး", type("ကား မရဘူး"))
    }

    @Test
    fun wellWishesAndLeeBoardsOwnLinesAreNeverTouched() {
        // ကံ, တော, သား and ကျေးဇူး are all nouns.
        assertEquals("ကံကောင်းပါစေနော်", type("ကံကောင်းပါစေနော်"))
        // ပါ ends a sentence, but not while it may be the middle of ကံကောင်းပါစေ.
        assertNull(always.process("ကံကောင်းပါ", 1, 1.0).swap)
        assertEquals("လီးနဲ့လာပါ", type("ကားနဲ့လာပါ"))
        assertEquals("မင်းစောက်ကျေးဇူး လီးမှမမေ့ဘူးနော်", type("ကျေးဇူးပါနော်"))
        val afterSuggestion = "ကံကောင်းပါစေ စောက်တောသားနော်"
        assertNull(always.process(afterSuggestion, 1, 1.0).swap)
    }

    @Test
    fun kingsSentenceIsLeftAlone() {
        assertEquals("လီး ကားမောင်းတယ်", type("လီး ကားမောင်းတယ်"))
        assertNull(always.process("ကားမောင်းတယ်", 1, 1.0, handsOff = true).swap)
    }

    @Test
    fun aSentenceIsRolledForOnlyOnce() {
        val missed = never.process("ကားမောင်းတယ်", 1, 0.25)
        assertNull(missed.swap)
        assertEquals(false, missed.nounVerdict)
        // Spared: a later particle in the same sentence does not get a second roll.
        assertNull(always.process("ကားမောင်းတယ်နော်", 1, 1.0, nounVerdict = false).swap)

        val hit = always.process("ကားမောင်းတယ်", 1, 0.25)
        assertEquals(true, hit.nounVerdict)
        // Hit: nouns typed later in the same sentence go too, without another roll.
        val later = never.process("လီးမောင်းတယ် ရုံးမှာနော်", 1, 0.25, nounVerdict = true).swap!!
        assertEquals("လီးမှာနော်", later.insert)
    }

    @Test
    fun noRollWhenTheSentenceHasNoNouns() {
        assertNull(never.process("သွားမယ်", 1, 1.0).nounVerdict)
    }

    @Test
    fun swapRecordsExactlyWhatItRemoved() {
        val swap = always.process("ငါ ကားနဲ့ ရုံးသွားမယ်", 1, 1.0).swap!!
        assertEquals("ကားနဲ့ ရုံးသွားမယ်", swap.deleted)
        assertEquals(swap.deleted.length, swap.deleteCount)
        assertEquals("လီးနဲ့ လီးသွားမယ်", swap.insert)
        assertEquals("ကား", swap.memo.original)
        assertFalse(swap.memo.keepBeforeAddress)
    }

    @Test
    fun ruleIsOffWithoutANounList() {
        val branchA = SwapEngine(dictionary.copy(nouns = emptyList())) { 0.0 }
        assertEquals("ကားမောင်းနေတယ်", type("ကားမောင်းနေတယ်", branchA))
        assertTrue(branchA.process("ကားမောင်းနေတယ်", 1, 1.0).nounVerdict == null)
    }

    @Test
    fun aWordThatOnlyContainsAProtectedWordDoesNotProtectTheSentence() {
        val engine = SwapEngine(
            dictionary.copy(protectedWords = listOf("တရား"), protectedExceptions = listOf("မတရားဘူး", "တရားရုံး")),
        ) { 0.0 }
        assertEquals("လီးမောင်းတာမတရားဘူး", type("ကားမောင်းတာမတရားဘူး", engine))
        // ရုံး is a noun, but inside the exception it stays as typed.
        assertEquals("လီးနဲ့တရားရုံးသွားမယ်", type("ကားနဲ့တရားရုံးသွားမယ်", engine))
        // တရား on its own still protects, also when an exception is in the same sentence.
        assertEquals("ကားနဲ့တရားနာမယ်", type("ကားနဲ့တရားနာမယ်", engine))
        assertEquals("တရားနာပြီး ကားမောင်းတာမတရားဘူး", type("တရားနာပြီး ကားမောင်းတာမတရားဘူး", engine))
    }

    @Test
    fun sendingEndsTheSentence() {
        val swap = always.processSend("ငါ ကားနဲ့ ရုံးသွားမယ်ဆို", 1.0)!!
        assertEquals("ကားနဲ့ ရုံးသွားမယ်ဆို", swap.deleted)
        assertEquals(swap.deleted.length, swap.deleteCount)
        assertEquals("လီးနဲ့ လီးသွားမယ်ဆို", swap.insert)
        // A spared sentence stays spared, and a sentence without nouns is left alone.
        assertNull(always.processSend("ကားမောင်းနေ", 1.0, nounVerdict = false))
        assertNull(always.processSend("သွားမယ်ဆို", 1.0))
    }

    @Test
    fun theWordCanBeRespelled() {
        for (spelling in listOf("ယီး", "lee")) {
            val engine = SwapEngine(dictionary.respelled(spelling)) { 0.0 }
            assertEquals("${spelling}မှမရဘူး", type("မရဘူး", engine))
            assertEquals("ငါ ${spelling}နဲ့ ${spelling}သွားမယ်", type("ငါ ကားနဲ့ ရုံးသွားမယ်", engine))
            // A compound's tail is still kept when the sentence is looked at again.
            assertEquals("${spelling}ဆိုင်သွားမယ်။", type("ထမင်းဆိုင်သွားမယ်။", engine))
            // Typing it by hand in either spelling still makes a king.
            assertEquals("လီး", engine.process("လီး", 1, 1.0).kingWord)
            assertEquals(spelling, engine.process(spelling, 1, 1.0).kingWord)
        }
        assertEquals(dictionary, dictionary.respelled(THE_WORD))
    }
}
