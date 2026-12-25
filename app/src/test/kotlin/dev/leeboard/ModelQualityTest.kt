package dev.leeboard

import dev.leeboard.engine.Dictionary
import dev.leeboard.engine.SwapEngine
import dev.leeboard.engine.TypingSession
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Types every message of the tagger's test sets on the keyboard, key by key, and compares what
 * comes out with the labels: which nouns were swapped, and what was swapped that should not have
 * been. This measures what a user gets, with every swap made at the moment the keyboard makes it.
 *
 * Only the noun rule is switched on, at full strength, so the numbers are about the tagger and
 * the way the engine uses it and not about the dictionary's phrases.
 *
 * The numbers go to build/reports/model-quality. The test fails if they drop below [BARS], which
 * sit a little under what the shipped model scores, so that a retrained model or a changed engine
 * that does clearly worse cannot ship unnoticed.
 */
class ModelQualityTest {

    /** A test message: its text, and each stretch of it that is labelled a noun. */
    private class Message(val text: String, val nouns: List<IntRange>)

    private class Score(val name: String) {
        var messages = 0
        var nouns = 0
        var found = 0
        var swaps = 0
        var wrongSwaps = 0
        var messagesWithWrongSwap = 0
        var perfectMessages = 0
        val mistakes = mutableListOf<String>()

        override fun toString(): String = "%-34s messages %4d | nouns found %5.1f%% (%d of %d) | swaps right %5.1f%% | messages with a wrong swap %5.1f%% | messages all right %5.1f%%".format(
            name, messages, 100.0 * found / nouns, found, nouns, 100.0 * (swaps - wrongSwaps) / maxOf(swaps, 1),
            100.0 * messagesWithWrongSwap / messages, 100.0 * perfectMessages / messages,
        )
    }

    private val shipped = shippedDictionary()
    private val nounRuleOnly: Dictionary = shipped.copy(
        addressTerms = emptyList(),
        fixedPhrases = emptyList(),
        nextWordTriggers = emptyList(),
        suggestions = emptyList(),
        kingWords = emptyList(),
        protectedWords = emptyList(),
        protectedExceptions = emptyList(),
    )
    private val word = shipped.nounReplacement

    @Test
    fun theShippedModelClearsItsBars() {
        val lines = mutableListOf<String>()
        val details = StringBuilder()
        val fallen = mutableListOf<String>()
        for (set in listOf("eval-natural", "eval-hard", "eval-human")) {
            val messages = File("../tagger/data/$set.txt").readLines().filter { it.isNotBlank() }.map { parse(it) }
            for (sent in listOf(true, false)) {
                val score = run("$set, ${if (sent) "return key sends" else "app's send button"}", messages, sent)
                lines += score.toString()
                details.appendLine("## ${score.name}").appendLine(score.mistakes.joinToString("\n")).appendLine()
                val bar = BARS[set to sent] ?: continue
                val found = 100.0 * score.found / score.nouns
                val wrong = 100.0 * score.messagesWithWrongSwap / score.messages
                if (found < bar.nounsFound) fallen += "${score.name}: finds %.1f%% of nouns, bar %.1f%%".format(found, bar.nounsFound)
                if (wrong > bar.wrongSwaps) fallen += "${score.name}: a wrong swap in %.1f%% of messages, bar %.1f%%".format(wrong, bar.wrongSwaps)
            }
        }
        val out = File("build/reports/model-quality").apply { mkdirs() }
        File(out, "summary.txt").writeText(lines.joinToString("\n") + "\n")
        File(out, "mistakes.txt").writeText(details.toString())
        lines.forEach { println(it) }
        assertEquals(emptyList(), fallen)
    }

    /** The least share of nouns to find and the most messages with a wrong swap, both in per cent. */
    private class Bar(val nounsFound: Double, val wrongSwaps: Double)

    private companion object {
        /** By test set and by whether the message is sent with the return key. */
        val BARS = mapOf(
            ("eval-natural" to true) to Bar(nounsFound = 95.0, wrongSwaps = 2.0),
            // Sent with the app's own button, nothing tells the keyboard the message is over:
            // nouns after the last particle that ends a sentence are missed.
            ("eval-natural" to false) to Bar(nounsFound = 92.0, wrongSwaps = 2.0),
            ("eval-hard" to true) to Bar(nounsFound = 95.0, wrongSwaps = 4.0),
            // Sentences people wrote, not a language model: the honest figure.
            ("eval-human" to true) to Bar(nounsFound = 72.0, wrongSwaps = 6.5),
        )
    }

    private fun run(name: String, messages: List<Message>, sendAtEnd: Boolean): Score {
        val score = Score(name)
        val session = TypingSession(SwapEngine(nounRuleOnly) { 0.0 })
        for (message in messages) {
            val keys = Typist.keysFor(message.text) ?: continue
            val field = Field()
            session.enterField()
            for (key in keys) session.type(field, key, 1.0)
            if (sendAtEnd) session.send(field, 1.0)
            val typed = field.text.toString()
            val swapped = swappedParts(message.text, typed)

            score.messages++
            score.nouns += message.nouns.size
            if (swapped == null) {
                score.mistakes += "CANNOT ALIGN  ${message.text}  →  $typed"
                score.messagesWithWrongSwap++
                continue
            }
            val right = swapped.filter { part -> message.nouns.any { it.first == part.first && part.last <= it.last } }
            val found = message.nouns.count { noun -> right.any { it.first == noun.first } }
            score.found += found
            score.swaps += swapped.size
            score.wrongSwaps += swapped.size - right.size
            if (right.size < swapped.size) score.messagesWithWrongSwap++
            if (right.size == swapped.size && found == message.nouns.size) {
                score.perfectMessages++
            } else {
                val kind = (if (right.size < swapped.size) "WRONG " else "") + (if (found < message.nouns.size) "MISSED" else "")
                score.mistakes += "${kind.trim()}  ${render(message)}  →  $typed"
            }
        }
        return score
    }

    /** Reads a labelled line: `[noun]` marks count, `{fixed}` and `<protected>` marks are only removed. */
    private fun parse(line: String): Message {
        val text = StringBuilder()
        val nouns = mutableListOf<IntRange>()
        var open = -1
        for (c in line.trim()) {
            when (c) {
                '[' -> open = text.length
                ']' -> {
                    // Nouns written joined make one stretch: the keyboard swaps the first of them.
                    val last = nouns.lastOrNull()
                    if (last != null && last.last + 1 == open) {
                        nouns[nouns.size - 1] = last.first until text.length
                    } else {
                        nouns += open until text.length
                    }
                }
                '{', '}', '<', '>' -> Unit
                else -> text.append(c)
            }
        }
        return Message(text.toString(), nouns)
    }

    private fun render(message: Message): String {
        val out = StringBuilder(message.text)
        for (noun in message.nouns.reversed()) out.insert(noun.last + 1, ']').insert(noun.first, '[')
        return out.toString()
    }

    /**
     * Which stretches of [source] were replaced by the word to give [typed], or null if [typed]
     * is not [source] with whole syllables replaced.
     */
    private fun swappedParts(source: String, typed: String): List<IntRange>? {
        val failed = HashSet<Long>()
        val parts = ArrayDeque<IntRange>()
        fun walk(i: Int, j: Int): Boolean {
            if (i == source.length && j == typed.length) return true
            if (!failed.add(i.toLong() shl 32 or j.toLong())) return false
            if (i < source.length && j < typed.length && source[i] == typed[j] && walk(i + 1, j + 1)) return true
            if (typed.startsWith(word, j) && SwapEngine.isSyllableStart(source, i)) {
                for (end in i + 1..source.length) {
                    if (!SwapEngine.isSyllableStart(source, end)) continue
                    parts.addLast(i until end)
                    if (walk(end, j + word.length)) return true
                    parts.removeLast()
                }
            }
            return false
        }
        return if (walk(0, 0)) parts.toList() else null
    }
}
