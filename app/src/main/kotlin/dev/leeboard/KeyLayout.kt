package dev.leeboard

/**
 * What is on the keys. Each layer is four rows of keys; a key types the text it shows, which may
 * be more than one character, as ော and ၎င်း are.
 */
object KeyLayout {
    private fun keys(row: String): List<String> = row.split(" ")

    // The letter and shift layers are the Myanmar (Unicode) layout of Gboard 17, read off the
    // running keyboard.
    val BASE_ROWS = listOf(
        keys("ဈ ဝ ဋ ုံ ော ဪ ရ ဂ ဟ ၏"),
        keys("ဆ တ န မ အ ပ က င သ စ"),
        keys("ေ ျ ိ ် ါ ့ ြ ု ူ း"),
        keys("ဖ ထ ခ လ ဘ ည ာ ယ"),
    )
    val SHIFT_ROWS = listOf(
        keys("၁ ၂ ၃ ၄ ၅ ၆ ၇ ၈ ၉ ၀"),
        keys("ဍ ဏ္ဍ ဣ ၎င်း ဤ ၌ ဥ ၍ ဿ ဏ"),
        keys("ဗ ှ ီ ္ ွ ံ ဲ ဒ ဓ ဏ္ဌ"),
        keys("ဇ ဌ ဃ ဠ ဎ ဉ ဦ ဧ"),
    )

    // Not Gboard's: its symbol layer is much larger. These are LeeBoard's own.
    val NUMBER_ROWS = listOf(
        keys("၁ ၂ ၃ ၄ ၅ ၆ ၇ ၈ ၉ ၀"),
        keys("1 2 3 4 5 6 7 8 9 0"),
        keys("- / : ; ( ) @ \" ' ?"),
        keys("၊ . , ! # % & +"),
    )

    /** The key beside the space bar, on every layer. */
    const val FULL_STOP = "။"

    /**
     * What a key types when it is held down, shown small in its corner. ဩ has no key of its own,
     * and words such as ဩဂုတ် and ဩဇာ need it.
     */
    val HELD = mapOf("ဪ" to "ဩ")
}
