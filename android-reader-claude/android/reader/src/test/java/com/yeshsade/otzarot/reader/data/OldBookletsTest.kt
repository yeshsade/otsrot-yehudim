package com.yeshsade.otzarot.reader.data

import org.junit.Assert.*
import org.junit.Test

class OldBookletsTest {
    private fun old(week: String?, y: Int, m: Int, d: Int, hour: Int) = OldBooklets.isOld(week, OldBooklets.thisWeek(OpenDay.epochDay(y, m, d), hour))

    /** The week of Sunday 27.12.2026 is over on Sunday 3.1.2027 in the morning. */
    @Test fun overOnSundayMorning() {
        val week = "2026-12-27"
        assertFalse(old(week, 2026, 12, 27, 9)); assertFalse(old(week, 2027, 1, 2, 23)); assertFalse(old(week, 2027, 1, 3, 1))
        assertTrue(old(week, 2027, 1, 3, 6)); assertTrue(old(week, 2027, 1, 20, 2))
    }

    @Test fun neverGuesses() {
        assertFalse(old(null, 2027, 5, 1, 9)); assertFalse(old("", 2027, 5, 1, 9)); assertFalse(old("x", 2027, 5, 1, 9)); assertFalse(old("2027-05-02", 2027, 5, 1, 9))
    }
}
