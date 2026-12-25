package dev.leeboard.engine

/**
 * One dictionary row: any of [triggers] is replaced by [replacement].
 *
 * @param standalone the trigger only fires as a whole word: it must start the text or follow a
 *   boundary, and it fires when a boundary (space or punctuation) is typed after it. Use this for
 *   short triggers that also occur inside longer words, such as ဟုတ် (inside မဟုတ်ဘူး).
 * @param keepBeforeAddress if an address term is swapped right after this entry was swapped, this
 *   entry's original text is restored, so ဟုတ်ကဲ့ အစ်ကို ends up as ဟုတ်ကဲ့ မေလိုး.
 */
data class Entry(
    val triggers: List<String>,
    val replacement: String,
    val standalone: Boolean = false,
    val keepBeforeAddress: Boolean = false,
)

/**
 * @param nouns common nouns for the noun rule: when a sentence is hit, each one in it becomes
 *   [nounReplacement]. Leave empty to switch the rule off.
 * @param sentenceEnders sentence-final particles such as တယ် and လား. The noun rule fires when one
 *   is completed, or when a sentence-ending mark is typed.
 * @param nounTagger decides from the surrounding words whether something is a noun here, and
 *   carries its own list of the nouns it knows. With it, [nouns] is not consulted. Leave null to
 *   go by [nouns] alone.
 * @param protectedWords words LeeBoard keeps well away from, such as ဘုရား. Nothing is swapped in
 *   a sentence that mentions one: no fixed phrase, no address term and no noun.
 * @param protectedExceptions everyday words that merely contain a protected word, as တရားဝင်
 *   (official) contains တရား. They do not stop their sentence being swapped, and are themselves
 *   left as typed.
 */
data class Dictionary(
    val addressTerms: List<Entry>,
    val fixedPhrases: List<Entry>,
    val nextWordTriggers: List<String>,
    val suggestions: List<String>,
    val kingWords: List<String>,
    val nouns: List<String> = emptyList(),
    val sentenceEnders: List<String> = emptyList(),
    val nounReplacement: String = "လီး",
    val nounTagger: NounTagger? = null,
    val protectedWords: List<String> = emptyList(),
    val protectedExceptions: List<String> = emptyList(),
)

/** The word LeeBoard is named after, as the dictionary files spell it. */
const val THE_WORD = "လီး"

/**
 * This dictionary with [THE_WORD] written as [spelling] (ယီး or lee, say) in everything LeeBoard
 * produces: replacements, suggestions and the noun rule. What the user has to type to set off a
 * swap does not change, and a king is crowned for either spelling.
 */
fun Dictionary.respelled(spelling: String): Dictionary {
    if (spelling == THE_WORD || spelling.isEmpty()) return this
    fun String.re() = replace(THE_WORD, spelling)
    return copy(
        addressTerms = addressTerms.map { it.copy(replacement = it.replacement.re()) },
        fixedPhrases = fixedPhrases.map { it.copy(replacement = it.replacement.re()) },
        suggestions = suggestions.map { it.re() },
        kingWords = (kingWords + kingWords.map { it.re() }).distinct(),
        nounReplacement = nounReplacement.re(),
    )
}

/** What the keyboard needs to remember about the most recent swap. */
data class LastSwap(
    val original: String,
    val replacement: String,
    val keepBeforeAddress: Boolean,
)

/**
 * An edit to apply at the cursor: delete [deleteCount] characters before it, then insert [insert].
 * [deleted] is the exact text that was removed, so the swap can be undone.
 */
data class Swap(
    val deleteCount: Int,
    val insert: String,
    val deleted: String,
    val memo: LastSwap,
)

/**
 * At most one of [swap] and [kingWord] is set. [suggestions] is empty when there are none.
 *
 * @param nounVerdict whether the noun rule is hitting the current sentence: true or false once it
 *   has been rolled for, null while it has not. The keyboard hands it back on the next keystroke
 *   and forgets it when the sentence ends, so a sentence is rolled for only once.
 */
data class Result(
    val swap: Swap? = null,
    val kingWord: String? = null,
    val suggestions: List<String> = emptyList(),
    val nounVerdict: Boolean? = null,
)
