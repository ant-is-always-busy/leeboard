package dev.leeboard

/**
 * Tells a cursor that the user moved from one that only followed the keyboard's own typing.
 *
 * Android reports every change of the cursor, whoever made it, and reports it late: by the time
 * a report arrives the keyboard may have typed again. So this keeps the places its own edits
 * should leave the cursor, in order, until each has been reported. A report of one of them is an
 * echo. Anything else is the user, or the app.
 */
class CursorWatch {
    /** Where the keyboard's edits should have put the cursor and have not been reported yet, oldest first. */
    private val awaited = ArrayList<Int>()
    private var selectionStart = UNKNOWN
    private var cursor = UNKNOWN

    /** True after an edit made without knowing where the cursor was: the next report settles it. */
    private var blind = false

    /** A field has been entered, with the cursor where the field says it is, or -1 if it does not say. */
    fun start(selectionStart: Int, cursor: Int) {
        awaited.clear()
        this.selectionStart = selectionStart
        this.cursor = cursor
        blind = false
    }

    /** The keyboard typed [length] characters over the selection, or at the cursor. */
    fun typed(length: Int) {
        if (cursor < 0 || selectionStart < 0) return goBlind()
        expect(selectionStart + length)
    }

    /** The keyboard replaced the [deleted] characters before the cursor by [inserted] characters. */
    fun replaced(deleted: Int, inserted: Int) {
        if (cursor < 0 || selectionStart < 0) return goBlind()
        expect(maxOf(0, selectionStart - deleted) + inserted)
    }

    /** The keyboard did something whose effect on the cursor it cannot tell. */
    fun goBlind() {
        blind = true
    }

    /**
     * The cursor is reported at [cursor], with a selection starting at [selectionStart] (the same
     * place if nothing is selected). Returns true if the keyboard did not put it there.
     *
     * A selection that starts where the keyboard left the cursor counts as the keyboard's doing:
     * an address bar does that when it completes what is being typed.
     */
    fun moved(selectionStart: Int, cursor: Int): Boolean {
        val echo = awaited.indexOf(selectionStart)
        if (echo >= 0) {
            // Reports for the edits before this one are not coming any more.
            awaited.subList(0, echo + 1).clear()
            // With later edits still to be reported, the cursor is already past this place.
            if (awaited.isEmpty()) {
                this.selectionStart = selectionStart
                this.cursor = cursor
            }
            return false
        }
        val unchanged = selectionStart == this.selectionStart && cursor == this.cursor
        val wasBlind = blind
        blind = false
        awaited.clear()
        this.selectionStart = selectionStart
        this.cursor = cursor
        return !wasBlind && !unchanged
    }

    private fun expect(position: Int) {
        selectionStart = position
        cursor = position
        awaited += position
        if (awaited.size > MOST_AWAITED) awaited.removeAt(0)
    }

    private companion object {
        const val UNKNOWN = -1

        /** A field that never reports its cursor must not make the list grow for ever. */
        const val MOST_AWAITED = 8
    }
}
