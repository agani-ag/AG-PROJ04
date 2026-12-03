package com.agani.syncup.about

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

/** About you: whole years from a date of birth (Pesu's 18+ check, Cycle's age tips). */
class AboutYouTest {
    private fun day(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, d) }

    @Test
    fun ageCountsWholeYears() {
        assertEquals(17, AboutYou.ageOf("2000-03-01", day(2018, 2, 28)))
        assertEquals(18, AboutYou.ageOf("2000-03-01", day(2018, 3, 1)))
        assertEquals(17, AboutYou.ageOf("2000-02-29", day(2018, 2, 28)))
        assertEquals(18, AboutYou.ageOf("2000-02-29", day(2018, 3, 1)))
        assertEquals(0, AboutYou.ageOf("2026-12-02", day(2026, 12, 2)))
    }

    @Test
    fun badDatesHaveNoAge() {
        assertNull(AboutYou.ageOf("15/07/1994"))
        assertNull(AboutYou.ageOf(""))
    }

    @Test
    fun shownAsWords() {
        assertEquals("15 July 1994", dobText("1994-07-15"))
        assertEquals("Male", genderText(AboutYou.MALE))
        assertEquals("Not set", genderText(""))
    }
}
