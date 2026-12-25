package dev.leeboard.engine

/**
 * Decides what LeeBoard does after each keystroke. It is pure Kotlin with no Android dependency,
 * so it can be unit-tested on the JVM.
 *
 * Order of checks: fixed phrases, then address terms (longest trigger first within the two),
 * then king mode, then next-word suggestions, then the noun rule. A sentence that mentions one
 * of [Dictionary.protectedWords] is left alone by all of the swaps.
 *
 * A trigger fires in one of two ways:
 *  - eagerly, the moment it is complete, when it is neither [Entry.standalone] nor a prefix of a
 *    longer trigger;
 *  - deferred, when a boundary character is typed straight after it, for standalone triggers and
 *    for triggers that are a prefix of a longer one (ညီ before ညီမ, အဘ before အဘိုး).
 *
 * The noun rule works on a whole sentence. It fires when a sentence-ending particle is completed,
 * a sentence-ending mark is typed or the message is sent (see [processSend]), and it rolls once
 * per sentence: if the roll hits, every common noun in the sentence becomes
 * [Dictionary.nounReplacement]. In a run of nouns written together only the first is swapped,
 * so ထမင်းဆိုင် becomes လီးဆိုင်. Well-wishes, greetings and LeeBoard's own lines are never
 * touched by it. With a [Dictionary.nounTagger] the tagger says what is a noun and which nouns
 * it knows, and the noun list is not consulted; without one, the list decides.
 *
 * @param roll returns a number in [0, 1); a swap happens when it is below the intensity.
 */
class SwapEngine(
    private val dictionary: Dictionary,
    private val roll: () -> Double = { Math.random() },
) {
    private data class Candidate(val trigger: String, val entry: Entry, val isAddress: Boolean)

    private val candidates: List<Candidate> =
        (dictionary.fixedPhrases.flatMap { e -> e.triggers.map { Candidate(normalize(it), e, false) } } +
            dictionary.addressTerms.flatMap { e -> e.triggers.map { Candidate(normalize(it), e, true) } })
            // sortedByDescending is stable, so fixed phrases stay ahead of address terms of equal length.
            .sortedByDescending { it.trigger.length }

    private val ambiguous: Set<String> = candidates
        .map { it.trigger }
        .filter { t -> candidates.any { it.trigger != t && it.trigger.startsWith(t) } }
        .toSet()

    private val kingWords = dictionary.kingWords.map { normalize(it) }
    private val nextWordTriggers = dictionary.nextWordTriggers.map { normalize(it) }

    private val nouns: Set<String> = dictionary.nouns.map { normalize(it) }.filter { it.isNotEmpty() }.toSet()
    private val nounLengths: List<Int> = nouns.map { it.length }.distinct().sortedDescending()
    private val sentenceEnders = dictionary.sentenceEnders.map { normalize(it) }.filter { it.isNotEmpty() }

    private val nounReplacement = normalize(dictionary.nounReplacement)

    /**
     * Beginnings of longer phrases that happen to end in a sentence-ending particle, such as
     * ကံကောင်းပါ in ကံကောင်းပါစေ. The noun rule waits while the text ends in one, so it cannot
     * cut into a well-wish or a fixed phrase that is still being typed.
     */
    private val unfinished: Set<String> =
        (nextWordTriggers + candidates.map { it.trigger })
            .flatMap { phrase -> (1 until phrase.length).map { phrase.substring(0, it) } }
            .filter { prefix -> sentenceEnders.any { prefix.endsWith(it) } }
            .toSet()

    /** Everyday words that only contain a protected word, as တရားဝင် contains တရား. */
    private val protectedExceptions: List<String> =
        dictionary.protectedExceptions.map { normalize(it) }.filter { it.isNotEmpty() }

    /** A protected word, and for each exception that contains it, where in the exception it sits. */
    private class ProtectedWord(val word: String, val exceptions: List<Pair<String, Int>>)

    /** A sentence that mentions one of these is left alone: nothing in it is swapped. */
    private val protectedWords: List<ProtectedWord> =
        dictionary.protectedWords.map { normalize(it) }.filter { it.isNotEmpty() }.map { word ->
            val inside = protectedExceptions.flatMap { phrase ->
                generateSequence(phrase.indexOf(word)) { phrase.indexOf(word, it + 1) }
                    .takeWhile { it >= 0 }
                    .map { phrase to it }
            }
            ProtectedWord(word, inside)
        }

    private val sentenceEnds = SENTENCE_ENDS.toCharArray()

    /**
     * Text the noun rule leaves alone wherever it appears: well-wishes, LeeBoard's own lines, and
     * the [protectedExceptions], which do not stop a sentence being swapped but stay as typed.
     */
    private val untouchable: List<String> =
        (nextWordTriggers + kingWords + dictionary.suggestions.map { normalize(it) } +
            candidates.map { normalize(it.entry.replacement) } + protectedExceptions)
            .filter { it.isNotEmpty() }
            .distinct()

    /**
     * @param textBeforeCursor the text before the cursor, including what was just typed.
     * @param typedLength how many characters the last keystroke added.
     * @param intensity share of matches that are swapped, from 0.0 to 1.0.
     * @param lastSwap the most recent swap, if the user has typed little since.
     * @param fromSuggestion true when the last insertion was a tapped suggestion, which is never
     *   swapped and never counts as a king word.
     * @param handsOff true while the user is being treated as a king: they typed a swear word
     *   unaided earlier in this sentence, so nothing in it is swapped.
     * @param nounVerdict the [Result.nounVerdict] of the previous keystroke in this sentence, or
     *   null at the start of a sentence.
     */
    fun process(
        textBeforeCursor: String,
        typedLength: Int,
        intensity: Double,
        lastSwap: LastSwap? = null,
        fromSuggestion: Boolean = false,
        handsOff: Boolean = false,
        nounVerdict: Boolean? = null,
    ): Result {
        val before = normalize(textBeforeCursor)
        if (fromSuggestion) return Result(nounVerdict = nounVerdict)

        val leftAlone = handsOff || mentionsProtectedWord(before)
        if (!leftAlone) {
            val swap = findSwap(before, textBeforeCursor, lastSwap)
            if (swap != null && roll() < intensity) return Result(swap = swap, nounVerdict = nounVerdict)
        }

        val king = kingWord(before, typedLength)
        val suggestions = suggestionsFor(before)
        var verdict = nounVerdict
        if (!leftAlone && king == null && suggestions.isEmpty() && verdict != false) {
            val swap = findNounSwap(before, textBeforeCursor)
            if (swap != null) {
                if (verdict == null) verdict = roll() < intensity
                if (verdict) return Result(swap = swap, nounVerdict = true)
            }
        }

        return Result(kingWord = king, suggestions = suggestions, nounVerdict = verdict)
    }

    /**
     * The message is about to be sent with the field's action key. Nothing is typed, but the end
     * of the text counts as a boundary and closes the sentence, so standalone triggers and the
     * noun rule get their chance. Returns the swap to apply before sending, if any.
     */
    fun processSend(
        textBeforeCursor: String,
        intensity: Double,
        lastSwap: LastSwap? = null,
        handsOff: Boolean = false,
        nounVerdict: Boolean? = null,
    ): Swap? {
        val swap = process(
            textBeforeCursor + SEND_MARK,
            typedLength = 1,
            intensity = intensity,
            lastSwap = lastSwap,
            handsOff = handsOff,
            nounVerdict = nounVerdict,
        ).swap ?: return null
        // Nothing ends in the mark, so every swap here fired on it and carries it at the end of
        // both [Swap.deleted] and [Swap.insert]. It was never typed: take it off again.
        return swap.copy(
            deleteCount = swap.deleteCount - 1,
            insert = swap.insert.dropLast(1),
            deleted = swap.deleted.dropLast(1),
        )
    }

    /** Swaps the nouns of the sentence at the cursor, if it has just ended and contains any. */
    private fun findNounSwap(before: String, raw: String): Swap? {
        val tagger = dictionary.nounTagger
        if ((nouns.isEmpty() && tagger == null) || before.isEmpty()) return null
        // `end` is where the sentence's words stop: before a closing mark, or at the cursor.
        val end = when {
            before.last() in SENTENCE_ENDS -> before.length - 1
            unfinished.any { before.endsWith(it) } -> return null
            sentenceEnders.any { before.endsWith(it) && isSyllableStart(before, before.length - it.length) } ->
                before.length
            else -> return null
        }
        val start = before.lastIndexOfAny(sentenceEnds, end - 1) + 1
        if (start >= end) return null

        val locked = BooleanArray(before.length)
        for (phrase in untouchable) {
            var at = before.indexOf(phrase, start)
            while (at >= 0 && at + phrase.length <= end) {
                locked.fill(true, at, at + phrase.length)
                at = before.indexOf(phrase, at + 1)
            }
        }
        // With a tagger: for the first character of each stretch it takes for a noun, where the
        // stretch ends and where the known noun at its start ends. Untouchable text is left out.
        var runEnd: IntArray? = null
        var headEnd: IntArray? = null
        if (tagger != null) {
            val ends = IntArray(before.length)
            val heads = IntArray(before.length)
            for (run in tagger.nounRuns(before.substring(start, end))) {
                val from = start + run.start
                val to = start + run.end
                if ((from until to).any { locked[it] }) continue
                ends[from] = to
                heads[from] = start + run.headEnd
            }
            runEnd = ends
            headEnd = heads
        }

        val out = StringBuilder()
        var first = -1
        var firstNoun = ""
        var inRun = false
        var i = start
        while (i < end) {
            if (nounReplacement.isNotEmpty() && before.startsWith(nounReplacement, i)) {
                // A noun swapped earlier in this sentence: whatever noun follows is its tail.
                val stop = minOf(i + nounReplacement.length, end)
                if (first >= 0) out.append(raw, i, stop)
                inRun = true
                i = stop
                continue
            }
            // The noun, or nouns written together, that start here: where they end, and where the
            // part to swap ends. With a tagger that is its stretch and the known noun at its start,
            // none if it knows none. Without one it is the longest listed noun.
            val unitEnd: Int
            val swapEnd: Int
            if (runEnd != null && headEnd != null) {
                unitEnd = runEnd[i]
                swapEnd = headEnd[i]
            } else {
                unitEnd = i + nounLengthAt(before, i, end, locked)
                swapEnd = unitEnd
            }
            if (unitEnd <= i) {
                if (first >= 0) out.append(raw[i])
                inRun = false
                i += 1
                continue
            }
            if (inRun || swapEnd == i) {
                // The tail of a compound, or a noun the tagger does not know: keep it.
                if (first >= 0) out.append(raw, i, unitEnd)
            } else {
                if (first < 0) {
                    first = i
                    firstNoun = raw.substring(i, swapEnd)
                }
                out.append(dictionary.nounReplacement)
                out.append(raw, swapEnd, unitEnd)
            }
            inRun = true
            i = unitEnd
        }
        if (first < 0) return null
        out.append(raw, end, raw.length)

        // normalize() never changes length, so offsets into `before` are valid in `raw` too.
        val deleted = raw.substring(first)
        return Swap(
            deleteCount = deleted.length,
            insert = out.toString(),
            deleted = deleted,
            memo = LastSwap(firstNoun, dictionary.nounReplacement, keepBeforeAddress = false),
        )
    }

    /**
     * Whether the sentence at the cursor, or the one a closing mark has just ended, has a
     * protected word in it that is not part of one of the [protectedExceptions]. [process] checks
     * this itself; it is public for the caller that wants to remember the answer for a sentence
     * that grows longer than the text it passes in.
     */
    fun mentionsProtectedWord(textBeforeCursor: String): Boolean {
        val before = normalize(textBeforeCursor)
        if (protectedWords.isEmpty() || before.isEmpty()) return false
        val end = if (before.last() in SENTENCE_ENDS) before.length - 1 else before.length
        val start = before.lastIndexOfAny(sentenceEnds, end - 1) + 1
        for (protected in protectedWords) {
            var at = before.indexOf(protected.word, start)
            while (at >= 0 && at + protected.word.length <= end) {
                val excused = protected.exceptions.any { (phrase, offset) ->
                    val from = at - offset
                    from >= start && from + phrase.length <= end && before.startsWith(phrase, from)
                }
                if (!excused) return true
                at = before.indexOf(protected.word, at + 1)
            }
        }
        return false
    }

    /** Length of the longest listed noun that starts at [i] and fills whole syllables, or 0. */
    private fun nounLengthAt(text: String, i: Int, end: Int, locked: BooleanArray): Int {
        if (!isSyllableStart(text, i)) return 0
        for (length in nounLengths) {
            val stop = i + length
            if (stop > end || !isSyllableStart(text, stop)) continue
            if ((i until stop).any { locked[it] }) continue
            if (text.substring(i, stop) in nouns) return length
        }
        return 0
    }

    private fun findSwap(before: String, raw: String, lastSwap: LastSwap?): Swap? {
        for (c in candidates) {
            if (c.entry.standalone || c.trigger in ambiguous) continue
            if (before.endsWith(c.trigger)) return build(before, raw, c, tail = "", lastSwap = lastSwap)
        }
        val last = before.lastOrNull() ?: return null
        if (!isBoundary(last)) return null
        val body = before.dropLast(1)
        for (c in candidates) {
            if (!(c.entry.standalone || c.trigger in ambiguous)) continue
            if (!body.endsWith(c.trigger)) continue
            if (c.entry.standalone && !startsAtBoundary(body, c.trigger.length)) continue
            return build(body, raw, c, tail = last.toString(), lastSwap = lastSwap)
        }
        return null
    }

    private fun build(body: String, raw: String, c: Candidate, tail: String, lastSwap: LastSwap?): Swap {
        var start = body.length - c.trigger.length
        var head = ""
        if (c.isAddress && lastSwap != null && lastSwap.keepBeforeAddress) {
            val prefix = body.substring(0, start)
            val trimmed = prefix.trimEnd(' ')
            if (trimmed.endsWith(lastSwap.replacement)) {
                // The polite word before the address term was swapped a moment ago: put it back.
                head = lastSwap.original + prefix.substring(trimmed.length)
                start = trimmed.length - lastSwap.replacement.length
            }
        }
        // normalize() never changes length, so offsets into `body` are valid in `raw` too.
        val deleted = raw.substring(start)
        return Swap(
            deleteCount = deleted.length,
            insert = head + c.entry.replacement + tail,
            deleted = deleted,
            memo = LastSwap(c.trigger, c.entry.replacement, c.entry.keepBeforeAddress),
        )
    }

    private fun kingWord(before: String, typedLength: Int): String? {
        val word = kingWords.firstOrNull { before.endsWith(it) } ?: return null
        val previous = before.dropLast(typedLength.coerceIn(0, before.length))
        // Crown once per word: not again while the same swear is still at the cursor.
        if (kingWords.any { previous.endsWith(it) }) return null
        return word
    }

    private fun suggestionsFor(before: String): List<String> {
        val text = before.trimEnd(' ')
        return if (nextWordTriggers.any { text.endsWith(it) }) dictionary.suggestions else emptyList()
    }

    private fun startsAtBoundary(body: String, triggerLength: Int): Boolean {
        val index = body.length - triggerLength
        return index == 0 || isBoundary(body[index - 1])
    }

    companion object {
        private const val BOUNDARIES = "၊။,.!?"

        /** Marks that close a sentence. */
        const val SENTENCE_ENDS = "။!?\n"

        /** Stands in for the end of a message being sent: a boundary that closes the sentence. */
        private const val SEND_MARK = '\n'

        private const val ASAT = '\u103A'
        private const val VIRAMA = '\u1039'
        private const val DOT_BELOW = '\u1037'

        /**
         * Whether a syllable starts at [index]. Burmese is written without spaces, so this is what
         * stops ကား from matching inside another word: a noun must begin and end on these.
         * Expects [normalize]d text.
         */
        fun isSyllableStart(text: String, index: Int): Boolean {
            if (index <= 0 || index >= text.length) return true
            val c = text[index]
            // Dependent vowels, medials, tone marks, asat and virama belong to the syllable before.
            if (c in '\u102B'..'\u103E') return false
            // Anything that is not a consonant starts afresh: spaces, digits, independent vowels.
            if (c !in '\u1000'..'\u1021') return true
            // The lower half of a stack, as ဘ in ကမ္ဘာ.
            if (text[index - 1] == VIRAMA) return false
            // A consonant that closes the syllable before: killed by asat, or the top of a stack.
            val next = text.getOrNull(index + 1)
            if (next == ASAT || next == VIRAMA) return false
            if (next == DOT_BELOW && text.getOrNull(index + 2) == ASAT) return false
            return true
        }

        fun isBoundary(c: Char): Boolean = c.isWhitespace() || c in BOUNDARIES

        /**
         * Puts the two most commonly mis-ordered mark pairs into storage order, so a trigger
         * matches however the user typed them. Both rewrites keep the length unchanged.
         */
        fun normalize(text: String): String = text
            .replace("ုိ", "ို") // ု + ိ  ->  ိ + ု
            .replace("့်", "့်") // ် + ့  ->  ့ + ်
    }
}
