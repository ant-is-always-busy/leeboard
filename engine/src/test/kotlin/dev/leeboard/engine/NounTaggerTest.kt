package dev.leeboard.engine

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class NounTaggerTest {

    /**
     * A model small enough to read. It takes a few syllables for nouns, but not လက် before ခံ.
     * Of those it knows ကား and လက် from its list and ဗန်း from training; ဆိုင် it does not know.
     */
    private val tiny = NounTagger.parse(
        sequenceOf(
            "O N X P",
            "ကား လက်",
            "ဗန်း",
            "0 0 0 0", "0 0 0 0", "0 0 0 0", "0 0 0 0",
            "w0=ကား\t0 5 0 0",
            "w0=လက်\t0 5 0 0",
            "w0n1=လက်|ခံ\t0 -9 9 0",
            "w0=ဆိုင်\t0 5 0 0",
            "w0=ဗန်း\t0 5 0 0",
            // What a model that has not learnt to leave ဘုရား alone would say.
            "w0=ဘု\t0 5 0 0",
            "w0=ရား\t0 5 0 0",
            "w0=ပွဲ\t0 5 0 0",
        )
    )

    /** The model the app ships. */
    private val shipped = File("../app/src/main/assets/tagger.txt").useLines { NounTagger.parse(it) }

    private fun dictionary(tagger: NounTagger?, nouns: List<String>) = Dictionary(
        addressTerms = emptyList(),
        fixedPhrases = emptyList(),
        nextWordTriggers = emptyList(),
        suggestions = emptyList(),
        kingWords = emptyList(),
        nouns = nouns,
        sentenceEnders = listOf("တယ်", "မယ်"),
        nounTagger = tagger,
        protectedWords = listOf("ဘုရား"),
    )

    /** Types [keys] one character at a time the way the keyboard does, applying every swap. */
    private fun type(keys: String, tagger: NounTagger?, nouns: List<String>): String {
        val engine = SwapEngine(dictionary(tagger, nouns)) { 0.0 }
        var text = ""
        var verdict: Boolean? = null
        for (key in keys) {
            text += key
            val result = engine.process(text, 1, 1.0, nounVerdict = verdict)
            verdict = if (key in SwapEngine.SENTENCE_ENDS) null else result.nounVerdict
            val swap = result.swap ?: continue
            text = text.dropLast(swap.deleteCount) + swap.insert
        }
        return text
    }

    private val listed = listOf("ကား", "လက်")

    @Test
    fun theTaggerAndNotTheListSaysWhatIsANoun() {
        assertEquals("လီးနာတယ်", type("လက်နာတယ်", tiny, listed))
        assertEquals("လက်ခံတယ်", type("လက်ခံတယ်", tiny, listed))
        // The list alone cannot tell the two apart.
        assertEquals("လီးခံတယ်", type("လက်ခံတယ်", null, listed))
    }

    @Test
    fun aNounLearnedInTrainingIsSwappedThoughTheListLacksIt() {
        assertEquals("လီးယူမယ်", type("ဗန်းယူမယ်", tiny, listed))
    }

    @Test
    fun whatTheTaggerTakesForANounButDoesNotKnowIsLeftAlone() {
        assertEquals("ဆိုင်သွားမယ်", type("ဆိုင်သွားမယ်", tiny, listed))
        // Nor is a known noun swapped from the middle of such a stretch.
        assertEquals("ဆိုင်ကားသွားမယ်", type("ဆိုင်ကားသွားမယ်", tiny, listed))
    }

    @Test
    fun onlyTheKnownNounAtTheStartOfACompoundIsSwapped() {
        assertEquals("လီးဆိုင်သွားမယ်", type("ကားဆိုင်သွားမယ်", tiny, listed))
    }

    @Test
    fun theNounRuleLeavesASentenceWithAProtectedWordAlone() {
        // The model and the list both call every piece of these a noun.
        val everything = listOf("ကား", "ဘုရား", "ပွဲ")
        for (tagger in listOf(tiny, null)) {
            assertEquals("ဘုရားပွဲသွားမယ်", type("ဘုရားပွဲသွားမယ်", tagger, everything))
            assertEquals("ကားနဲ့ ဘုရားသွားမယ်", type("ကားနဲ့ ဘုရားသွားမယ်", tagger, everything))
            // The sentence after it is swapped as usual.
            assertEquals("ဘုရားသွားမယ်။လီးမောင်းတယ်", type("ဘုရားသွားမယ်။ကားမောင်းတယ်", tagger, everything))
        }
    }

    @Test
    fun digitsAndLatinLettersAreNeverNouns() {
        // A model that calls everything a noun.
        val eager = NounTagger.parse(sequenceOf("O N X P", "ကား", "", "0 0 0 0", "0 0 0 0", "0 0 0 0", "0 0 0 0", "b\t0 5 0 0"))
        assertEquals("NOOOON", eager.labels("ကားok၁၂ကား"))
    }

    @Test
    fun theShippedModelAnswersExactlyAsTheTrainerDoes() {
        val expected = javaClass.getResource("/tagger-parity.txt")!!.readText().lines().filter { it.isNotEmpty() }
        for (line in expected) {
            val (text, labels, swaps) = line.split('\t')
            assertEquals(labels, shipped.labels(text), text)
            val mine = shipped.nounRuns(text).filter { it.headEnd > it.start }.joinToString(",") { "${it.start}-${it.headEnd}" }
            assertEquals(swaps, mine, text)
        }
    }

    @Test
    fun theShippedModelTellsNounsFromLookAlikes() {
        val nouns = listOf("ကား", "လက်", "စိတ်", "နွေ", "မိုး", "ရွာ")
        assertEquals("လီးမောင်းနေတယ်", type("ကားမောင်းနေတယ်", shipped, nouns))
        assertEquals("လီးနာတယ်", type("လက်နာတယ်", shipped, nouns))
        // All four would be swapped by the list alone.
        assertEquals("လက်ခံတယ်", type("လက်ခံတယ်", shipped, nouns))
        assertEquals("စိတ်ဆိုးတယ်", type("စိတ်ဆိုးတယ်", shipped, nouns))
        assertEquals("တနင်္ဂနွေ လီးရွာမယ်", type("တနင်္ဂနွေ မိုးရွာမယ်", shipped, nouns))
    }
}
