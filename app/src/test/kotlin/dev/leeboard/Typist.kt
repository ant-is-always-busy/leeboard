package dev.leeboard

import dev.leeboard.engine.Dictionary
import dev.leeboard.engine.Editor
import java.io.File

/** The dictionary the app ships, read from its assets the way the app reads it. */
fun shippedDictionary(): Dictionary = DictionaryLoader.load({ File("src/main/assets", it).inputStream() })

/** A text field in memory, with the cursor at the end. */
class Field : Editor {
    val text = StringBuilder()

    override fun textBefore(count: Int): String = text.substring(maxOf(0, text.length - count))

    override fun hasSelection(): Boolean = false

    override fun insert(text: String) {
        this.text.append(text)
    }

    override fun replaceBefore(count: Int, text: String) {
        this.text.setLength(maxOf(0, this.text.length - count))
        this.text.append(text)
    }

    override fun pressDelete() = Unit
}

/** Turns text into the key presses that type it on LeeBoard's own layout. */
object Typist {
    private val keys: List<String> =
        (KeyLayout.BASE_ROWS + KeyLayout.SHIFT_ROWS + KeyLayout.NUMBER_ROWS).flatten()
            .plus(listOf(" ", KeyLayout.FULL_STOP))
            .distinct()
            .sortedByDescending { it.length }

    private const val E_VOWEL = "ေ"
    private val medials = setOf("ျ", "ြ", "ွ", "ှ")

    /**
     * The keys to press for [text], or null if the layout cannot type it. ေ is pressed before the
     * consonant it follows, as the keyboard expects.
     */
    fun keysFor(text: String): List<String>? {
        val out = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            val key = keys.firstOrNull { text.startsWith(it, i) } ?: return null
            if (key == E_VOWEL) {
                var at = out.size
                while (at > 0 && out[at - 1] in medials) at--
                out.add(maxOf(0, at - 1), key)
            } else {
                out.add(key)
            }
            i += key.length
        }
        return out
    }
}
