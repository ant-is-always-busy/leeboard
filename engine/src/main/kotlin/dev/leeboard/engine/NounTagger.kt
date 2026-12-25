package dev.leeboard.engine

/**
 * Tells which syllables of a sentence are common nouns used as nouns, from the words around them:
 * လက် is one in လက်နာတယ် (my hand hurts) and is not in လက်ခံတယ် (to accept).
 *
 * Every syllable gets one label: O (nothing), N (a noun to swap), X (a noun-shaped piece of a
 * fixed expression) or P (a name, a religious word, a people, an address term). Only N is swapped,
 * and only where it starts with a noun the tagger knows: a name it has never seen looks like a
 * noun from where it stands, so an unknown word is left alone.
 *
 * The model is a list of weighted clues about a syllable and its neighbours, trained by
 * tagger/train.py, which this class must agree with exactly: the features, their order and the
 * way ties are broken are the same in both.
 */
class NounTagger private constructor(
    /** The noun list the model was trained with. Its matches in the text are clues. */
    private val listed: Set<String>,
    /** In syllables. */
    private val longestListed: Int,
    /** [listed], and the nouns that training showed to be nouns. */
    private val known: Set<String>,
    private val transitions: Array<IntArray>,
    private val weights: Map<String, IntArray>,
) {
    /**
     * A stretch of text the tagger takes for a noun, or for several written together.
     *
     * @param headEnd where the known noun that starts it ends: the part to swap. Equal to [start]
     *   when the tagger knows no noun there, and the stretch is to be left alone.
     */
    class Run(val start: Int, val end: Int, val headEnd: Int)

    /** Every stretch of [text] labelled N, in order. Expects normalized text. */
    fun nounRuns(text: String): List<Run> {
        val starts = syllableStarts(text)
        val labels = decode(text, starts)
        val runs = ArrayList<Run>()
        var i = 0
        while (i < labels.size) {
            if (labels[i] != NOUN) {
                i++
                continue
            }
            var stop = i + 1
            while (stop < labels.size && labels[stop] == NOUN) stop++
            var head = stop
            while (head > i && text.substring(starts[i], starts[head]) !in known) head--
            runs += Run(starts[i], starts[stop], starts[head])
            i = stop
        }
        return runs
    }

    /** The label of each syllable of [text], in order, as one letter each. */
    fun labels(text: String): String {
        val labels = decode(text, syllableStarts(text))
        return String(CharArray(labels.size) { LABELS[labels[it]] })
    }

    /** Where each syllable starts, and the length of [text] last. */
    private fun syllableStarts(text: String): IntArray {
        val count = text.indices.count { SwapEngine.isSyllableStart(text, it) }
        val starts = IntArray(count + 1)
        var at = 0
        for (i in text.indices) {
            if (SwapEngine.isSyllableStart(text, i)) starts[at++] = i
        }
        starts[count] = text.length
        return starts
    }

    private fun decode(text: String, starts: IntArray): IntArray {
        val n = starts.size - 1
        if (n == 0) return IntArray(0)
        val syllables = Array(n) { text.substring(starts[it], starts[it + 1]) }
        val listed = matchList(text, starts)
        val emit = Array(n) { emission(syllables, listed, it) }

        // Viterbi: the best-scoring label sequence, where each label also scores against the one before.
        var score = emit[0]
        val back = Array(n) { IntArray(K) }
        for (i in 1 until n) {
            val next = IntArray(K)
            for (y in 0 until K) {
                var best = 0
                for (p in 1 until K) {
                    if (score[p] + transitions[p][y] > score[best] + transitions[best][y]) best = p
                }
                next[y] = score[best] + transitions[best][y] + emit[i][y]
                back[i][y] = best
            }
            score = next
        }
        var y = 0
        for (p in 1 until K) {
            if (score[p] > score[y]) y = p
        }
        val path = IntArray(n)
        for (i in n - 1 downTo 0) {
            path[i] = y
            y = back[i][y]
        }
        return path
    }

    /** How strongly syllable [i] looks like each label, before its neighbours' labels are weighed. */
    private fun emission(syllables: Array<String>, listed: Array<String>, i: Int): IntArray {
        val row = IntArray(K)
        val w0 = syllables[i]
        if (w0[0] !in '\u1000'..'\u103F') {
            // Digits, Latin letters, spaces and punctuation are never part of a noun.
            for (y in 1 until K) row[y] = NEVER
            return row
        }
        val n = syllables.size
        fun at(k: Int) = if (k < 0) "^" else if (k >= n) "\$" else syllables[k]
        fun listedAt(k: Int) = if (k < 0 || k >= n) "-" else listed[k]
        val p1 = at(i - 1)
        val p2 = at(i - 2)
        val n1 = at(i + 1)
        val n2 = at(i + 2)
        val l0 = listed[i]
        add(row, "b")
        add(row, "w0=$w0")
        add(row, "p1=$p1")
        add(row, "p2=$p2")
        add(row, "n1=$n1")
        add(row, "n2=$n2")
        add(row, "p1w0=$p1|$w0")
        add(row, "w0n1=$w0|$n1")
        add(row, "p2p1=$p2|$p1")
        add(row, "n1n2=$n1|$n2")
        add(row, "p1w0n1=$p1|$w0|$n1")
        add(row, "w0n1n2=$w0|$n1|$n2")
        add(row, "l0=$l0")
        add(row, "l0n=$l0|${listedAt(i + 1)}")
        add(row, "lp0=${listedAt(i - 1)}|$l0")
        add(row, "l0w0=$l0|$w0")
        add(row, "l0n1=$l0|$n1")
        return row
    }

    private fun add(row: IntArray, feature: String) {
        val found = weights[feature] ?: return
        for (y in 0 until K) row[y] += found[y]
    }

    /** B where a noun of the model's list starts, I inside one, O elsewhere: longest noun first. */
    private fun matchList(text: String, starts: IntArray): Array<String> {
        val n = starts.size - 1
        val tags = Array(n) { "O" }
        var i = 0
        while (i < n) {
            var length = minOf(longestListed, n - i)
            while (length > 0 && text.substring(starts[i], starts[i + length]) !in listed) length--
            if (length == 0) {
                i++
                continue
            }
            tags[i] = "B"
            for (k in i + 1 until i + length) tags[k] = "I"
            i += length
        }
        return tags
    }

    companion object {
        private const val LABELS = "ONXP"
        private const val K = LABELS.length
        private const val NOUN = 1
        private const val NEVER = -100_000_000

        /**
         * Reads the model that tagger/train.py writes. Line 1: the labels. Line 2: the noun list
         * the model was trained with. Line 3: the nouns it learned in training. Then one line of
         * transition weights per label, then one line per feature: the feature, a tab, and its
         * weight for each label.
         */
        fun parse(lines: Sequence<String>): NounTagger {
            val rows = lines.iterator()
            require(rows.next() == LABELS.toList().joinToString(" ")) { "Not a noun tagger model" }
            val listed = rows.next().split(' ').toHashSet()
            val longest = listed.maxOf { noun -> noun.indices.count { SwapEngine.isSyllableStart(noun, it) } }
            val known = HashSet(listed)
            rows.next().split(' ').filterTo(known) { it.isNotEmpty() }
            val transitions = Array(K) { numbers(rows.next()) }
            val weights = HashMap<String, IntArray>()
            for (row in rows) {
                if (row.isEmpty()) continue
                val tab = row.lastIndexOf('\t')
                weights[row.substring(0, tab)] = numbers(row.substring(tab + 1))
            }
            return NounTagger(listed, longest, known, transitions, weights)
        }

        private fun numbers(row: String): IntArray {
            val parts = row.split(' ')
            return IntArray(parts.size) { parts[it].toInt() }
        }
    }
}
