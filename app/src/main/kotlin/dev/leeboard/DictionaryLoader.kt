package dev.leeboard

import dev.leeboard.engine.Dictionary
import dev.leeboard.engine.Entry
import dev.leeboard.engine.NounTagger
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

/**
 * Reads dictionary.json, nouns.json and tagger.txt into the engine's [Dictionary]. [open] opens
 * one of them by name: on a phone that is `assets::open`.
 */
object DictionaryLoader {

    fun load(
        open: (String) -> InputStream,
        name: String = "dictionary.json",
        nounsName: String = "nouns.json",
        taggerName: String = "tagger.txt",
    ): Dictionary {
        val root = read(open, name)
        val nouns = read(open, nounsName)
        return Dictionary(
            nouns = strings(nouns.getJSONArray("nouns")),
            sentenceEnders = strings(nouns.getJSONArray("sentence_enders")),
            nounReplacement = nouns.getString("replacement"),
            nounTagger = open(taggerName).bufferedReader(Charsets.UTF_8).useLines { NounTagger.parse(it) },
            protectedWords = strings(root.getJSONArray("protected_words")),
            protectedExceptions = strings(root.getJSONArray("protected_exceptions")),
            addressTerms = entries(root.getJSONArray("address_terms")),
            fixedPhrases = entries(root.getJSONArray("fixed_phrases")),
            nextWordTriggers = strings(root.getJSONArray("next_word_triggers")),
            suggestions = strings(root.getJSONArray("suggestions")),
            kingWords = strings(root.getJSONArray("king_words")),
        )
    }

    private fun read(open: (String) -> InputStream, name: String): JSONObject =
        JSONObject(open(name).bufferedReader(Charsets.UTF_8).use { it.readText() })

    private fun entries(array: JSONArray): List<Entry> =
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            Entry(
                triggers = strings(o.getJSONArray("triggers")),
                replacement = o.getString("replacement"),
                standalone = o.optBoolean("standalone", false),
                keepBeforeAddress = o.optBoolean("keep_before_address", false),
            )
        }

    private fun strings(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getString(it) }
}
