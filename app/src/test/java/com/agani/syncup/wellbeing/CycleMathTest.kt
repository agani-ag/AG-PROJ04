package com.agani.syncup.wellbeing

import com.agani.syncup.wellbeing.CycleMath.HEAVY
import com.agani.syncup.wellbeing.CycleMath.LIGHT
import com.agani.syncup.wellbeing.CycleMath.MEDIUM
import com.agani.syncup.wellbeing.CycleMath.Mark
import com.agani.syncup.wellbeing.CycleMath.Phase
import com.agani.syncup.wellbeing.CycleMath.SPOTTING
import com.agani.syncup.wellbeing.CycleMath.epoch
import com.agani.syncup.wellbeing.CycleMath.ymd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tools → Cycle's predictions (CycleMath): Hibiscus's rules with its faults fixed. */
class CycleMathTest {
    private fun e(ymd: Int) = epoch(ymd)

    /** A period of [days] days from [start] (yyyymmdd), medium flow. */
    private fun period(start: Int, days: Int = 5, flow: Int = MEDIUM): Map<Int, Int> =
        (0 until days).associate { e(start) + it to flow }

    @Test
    fun datesRoundTrip() {
        assertEquals(0, epoch(19700101))
        for (d in listOf(20000229, 20241231, 20250301, 20261202, 19991231)) assertEquals(d, ymd(epoch(d)))
        assertEquals(1, epoch(20250301) - epoch(20250228))
        assertEquals(2, epoch(20240301) - epoch(20240228))  // leap year
    }

    @Test
    fun oneMissingDayIsBridgedTwoSplit() {
        val bridged = mapOf(e(20261101) to MEDIUM, e(20261103) to MEDIUM)
        assertEquals(1, CycleMath.periods(bridged).size)
        assertEquals(3, CycleMath.periods(bridged).single().length)
        val split = mapOf(e(20261101) to MEDIUM, e(20261104) to MEDIUM)
        assertEquals(2, CycleMath.periods(split).size)
    }

    @Test
    fun spottingShowsButNeverStartsAPeriod() {
        val days = mapOf(e(20261101) to SPOTTING, e(20261102) to LIGHT, e(20261103) to HEAVY, e(20261104) to SPOTTING)
        val p = CycleMath.periods(days).single()
        assertEquals(e(20261102), p.start)
        assertEquals(e(20261103), p.end)
        assertEquals(e(20261101), p.shownFrom)
        assertEquals(e(20261104), p.shownTo)
        assertTrue(CycleMath.periods(mapOf(e(20261110) to SPOTTING)).isEmpty())
    }

    @Test
    fun guessUntilTwoPeriodsThenTheMedianOfRecentCycles() {
        val one = period(20261001)
        val s1 = CycleMath.state(one, today = e(20261010), hint = 30)
        assertEquals(30, s1.cycleLen)
        assertFalse(s1.measured)
        assertEquals(e(20261031), s1.next)
        // 28, 30, 29, and one month not logged (58): the median is 29.5 → 30 (Hibiscus's average would say 36).
        val many = period(20260601) + period(20260629) + period(20260729) + period(20260827) + period(20261024)
        val s = CycleMath.state(many, today = e(20261030))
        assertTrue(s.measured)
        assertEquals(30, s.cycleLen)
        assertEquals(5, s.periodLen)
    }

    @Test
    fun todayNextLateAndPhase() {
        val days = period(20261101) + period(20261129)   // cycle 28
        val running = CycleMath.state(days, today = e(20261130))
        assertTrue(running.runningNow)
        assertEquals(Phase.PERIOD, running.phase)
        assertEquals(2, running.cycleDay)

        val fertile = CycleMath.state(days, today = e(20261210))  // cycle day 12: ovulation day 14, window 9..15
        assertEquals(Phase.FERTILE, fertile.phase)
        assertEquals(Phase.OVULATION, CycleMath.state(days, today = e(20261212)).phase)
        assertEquals(Phase.LUTEAL, CycleMath.state(days, today = e(20261220)).phase)
        assertEquals(Phase.FOLLICULAR, CycleMath.state(days, today = e(20261205)).phase)

        val due = CycleMath.state(days, today = e(20261227))
        assertEquals(e(20261227), due.next)
        assertEquals(0, due.daysUntil)
        val late = CycleMath.state(days, today = e(20261230))
        assertEquals(3, late.lateBy)
        assertEquals(Phase.LATE, late.phase)
    }

    @Test
    fun lateMovesTheComingDaysOnFromTomorrow() {
        val days = period(20261101) + period(20261129)
        val late = CycleMath.state(days, today = e(20261230))
        assertEquals(e(20261231), late.upcomingStarts().first())            // not left in the past
        assertEquals(Mark.EXPECTED, late.mark(e(20261231), days))
        assertEquals(Mark.NONE, late.mark(e(20261228), days))
        val onTime = CycleMath.state(days, today = e(20261205))
        assertEquals(e(20261227), onTime.upcomingStarts().first())
    }

    @Test
    fun calendarMarks() {
        val days = period(20261101) + period(20261129) + mapOf(e(20261128) to SPOTTING)
        val s = CycleMath.state(days, today = e(20261205))
        assertEquals(Mark.LOGGED, s.mark(e(20261130), days))
        assertEquals(Mark.SPOTTING, s.mark(e(20261128), days))
        assertEquals(Mark.OVULATION, s.mark(e(20261212), days))    // cycle day 14
        assertEquals(Mark.FERTILE, s.mark(e(20261207), days))      // day 9
        assertEquals(Mark.EXPECTED, s.mark(e(20261229), days))     // next period, day 3
        assertEquals(Mark.NONE, s.mark(e(20261220), days))
        assertEquals(Mark.OVULATION, s.mark(e(20270109), days))    // the next cycle's ovulation
    }

    @Test
    fun nothingLoggedYet() {
        val s = CycleMath.state(emptyMap(), today = e(20261202))
        assertEquals(Phase.NONE, s.phase)
        assertEquals(null, s.next)
        assertTrue(s.upcomingStarts().isEmpty())
        assertEquals(Mark.NONE, s.mark(e(20261210), emptyMap()))
    }

    @Test
    fun shortCyclesAndLightFlowCount() {
        val days = period(20261101, 3, LIGHT) + period(20261122, 3, LIGHT)  // 21 days
        val s = CycleMath.state(days, today = e(20261125))
        assertEquals(21, s.cycleLen)
        assertEquals(3, s.periodLen)
        assertEquals(7, s.ovulationDay)
    }

    @Test
    fun aPeriodStillGoingIsNotAveragedButItsRestIsExpected() {
        val days = period(20261105) + mapOf(e(20261202) to MEDIUM)   // day 1 of the second period today
        val s = CycleMath.state(days, today = e(20261202))
        assertTrue(s.runningNow)
        assertEquals(27, s.cycleLen)
        assertEquals(5, s.periodLen)                                  // not the median of 5 and 1
        assertEquals(Mark.EXPECTED, s.mark(e(20261203), days))
        assertEquals(Mark.EXPECTED, s.mark(e(20261206), days))        // day 5
        assertEquals(Mark.NONE, s.mark(e(20261207), days))
        assertEquals(e(20261229), s.upcomingStarts().first())
    }
}
