package dev.leeboard

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CursorWatchTest {

    @Test
    fun theKeyboardsOwnTypingIsNotAMove() {
        val watch = CursorWatch()
        watch.start(5, 5)
        watch.typed(1)
        assertFalse(watch.moved(6, 6))
        watch.replaced(deleted = 3, inserted = 5)
        assertFalse(watch.moved(8, 8))
    }

    @Test
    fun aReportThatArrivesAfterTheNextEditIsStillAnEcho() {
        val watch = CursorWatch()
        watch.start(10, 10)
        // One key press: the letter is typed, then a swap replaces the three before the cursor.
        watch.typed(1)
        watch.replaced(deleted = 3, inserted = 9)
        assertFalse(watch.moved(11, 11))
        assertFalse(watch.moved(17, 17))
    }

    @Test
    fun aTapSomewhereElseIsAMove() {
        val watch = CursorWatch()
        watch.start(10, 10)
        watch.typed(1)
        assertFalse(watch.moved(11, 11))
        assertTrue(watch.moved(3, 3))
        // Typing goes on from the new place.
        watch.typed(1)
        assertFalse(watch.moved(4, 4))
    }

    @Test
    fun selectingIsAMoveAndTypingOverTheSelectionIsNot() {
        val watch = CursorWatch()
        watch.start(10, 10)
        assertTrue(watch.moved(2, 6))
        watch.typed(1)
        assertFalse(watch.moved(3, 3))
    }

    @Test
    fun whenTheFieldDoesNotSayWhereTheCursorIsTheFirstReportIsTrusted() {
        val watch = CursorWatch()
        watch.start(-1, -1)
        watch.typed(1)
        assertFalse(watch.moved(42, 42))
        watch.typed(1)
        assertFalse(watch.moved(43, 43))
        assertTrue(watch.moved(7, 7))
    }

    @Test
    fun aTapOnAPlaceTheKeyboardTypedThroughEarlierIsAMove() {
        val watch = CursorWatch()
        watch.start(0, 0)
        for (place in 1..4) {
            watch.typed(1)
            assertFalse(watch.moved(place, place))
        }
        assertTrue(watch.moved(2, 2))
    }

    @Test
    fun aLateReportDoesNotPutTheCursorBackWhereItWas() {
        val watch = CursorWatch()
        watch.start(10, 10)
        watch.typed(1)
        watch.typed(1)
        // The first key's report arrives after the second key.
        assertFalse(watch.moved(11, 11))
        watch.typed(1)
        assertFalse(watch.moved(12, 12))
        assertFalse(watch.moved(13, 13))
        assertTrue(watch.moved(11, 11))
    }

    @Test
    fun aReportOfTheSamePlaceTwiceIsNotAMove() {
        val watch = CursorWatch()
        watch.start(10, 10)
        watch.typed(1)
        assertFalse(watch.moved(11, 11))
        assertFalse(watch.moved(11, 11))
    }
}
