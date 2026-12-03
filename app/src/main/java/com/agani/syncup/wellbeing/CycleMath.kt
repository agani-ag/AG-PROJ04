package com.agani.syncup.wellbeing

/**
 * Tools → Cycle's predictions (user, 2 Dec 2026: the SyncHub Hibiscus diary made native). Plain maths over the days
 * the person logged, so it can be tested without a phone. Days are "epoch days" (days since 1 Jan 1970).
 *
 * The rules, from Hibiscus, with its faults fixed:
 *  - a period is a run of logged days; one missing day inside it is bridged, two or more split it;
 *  - day 1 is the first day with real flow (light or more) — spotting around it shows, but doesn't start it, and a
 *    run of spotting only isn't a period;
 *  - the usual cycle is the MEDIAN of the last [RECENT] start-to-start gaps (15–90 days), so one month not logged
 *    doesn't drag it out (Hibiscus averaged all history); none yet → the person's own guess, else 28;
 *  - the next period = the last start + the usual cycle; when it's late, the days ahead move on from tomorrow
 *    (Hibiscus left them in the past);
 *  - ovulation is [LUTEAL] days before the next period, the fertile window five days before it to one day after.
 * Estimates only — the screen says so; never contraception.
 */
internal object CycleMath {
    const val RECENT = 6
    const val LUTEAL = 14
    const val DEFAULT_CYCLE = 28
    const val DEFAULT_PERIOD = 5

    /** Flow levels, as logged. */
    const val NONE = 0
    const val SPOTTING = 1
    const val LIGHT = 2
    const val MEDIUM = 3
    const val HEAVY = 4

    // ------------------------------------------------------------------ dates (no java.time: the app runs from Android 7)
    /** yyyymmdd → epoch day. */
    fun epoch(day: Int): Int {
        val y0 = day / 10000
        val m = day / 100 % 100
        val d = day % 100
        val y = if (m <= 2) y0 - 1 else y0
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (m + if (m > 2) -3 else 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    /** Epoch day → yyyymmdd. */
    fun ymd(epochDay: Int): Int {
        val z = epochDay + 719468
        val era = (if (z >= 0) z else z - 146096) / 146097
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = mp + if (mp < 10) 3 else -9
        val y = yoe + era * 400 + if (m <= 2) 1 else 0
        return y * 10000 + m * 100 + d
    }

    // ------------------------------------------------------------------ periods
    /** One period: day 1 to its last day of real flow, and the spotting days shown around it. */
    data class Period(val start: Int, val end: Int, val shownFrom: Int, val shownTo: Int) {
        val length: Int get() = end - start + 1
    }

    /** The periods in [flows] (epoch day → flow), oldest first. */
    fun periods(flows: Map<Int, Int>): List<Period> {
        val days = flows.filterValues { it > NONE }.keys.sorted()
        val out = mutableListOf<Period>()
        var run = mutableListOf<Int>()
        fun close() {
            val real = run.filter { (flows[it] ?: 0) >= LIGHT }
            if (real.isNotEmpty()) out += Period(real.first(), real.last(), run.first(), run.last())
            run = mutableListOf()
        }
        for (d in days) {
            if (run.isNotEmpty() && d - run.last() > 2) close()
            run += d
        }
        if (run.isNotEmpty()) close()
        return out
    }

    private fun median(values: List<Int>): Int? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else Math.round((s[mid - 1] + s[mid]) / 2.0).toInt()
    }

    /** Where someone is in their cycle today. */
    enum class Phase { NONE, PERIOD, FOLLICULAR, FERTILE, OVULATION, LUTEAL, LATE }

    /** What the calendar shows on a day. */
    enum class Mark { NONE, LOGGED, SPOTTING, EXPECTED, FERTILE, OVULATION }

    class State(
        val periods: List<Period>,
        val cycleLen: Int,
        val periodLen: Int,
        /** The usual cycle comes from logged periods (at least two), not from a guess. */
        val measured: Boolean,
        val today: Int,
    ) {
        val last: Period? get() = periods.lastOrNull()
        /** The next period's day 1 as predicted (it may be in the past: late). */
        val next: Int? get() = last?.let { it.start + cycleLen }
        val daysUntil: Int? get() = next?.let { it - today }
        val lateBy: Int get() = daysUntil?.let { if (it < 0 && !runningNow) -it else 0 } ?: 0
        val cycleDay: Int? get() = last?.let { today - it.start + 1 }
        /** A logged period reaches today or yesterday. */
        val runningNow: Boolean get() = last?.let { today >= it.start && today <= it.shownTo + 1 } ?: false
        /** Ovulation's cycle day. */
        val ovulationDay: Int get() = maxOf(1, cycleLen - LUTEAL)

        val phase: Phase
            get() {
                val day = cycleDay ?: return Phase.NONE
                val ov = ovulationDay
                return when {
                    runningNow -> Phase.PERIOD
                    lateBy > 0 -> Phase.LATE
                    day == ov -> Phase.OVULATION
                    day in (ov - 5)..(ov + 1) -> Phase.FERTILE
                    day < ov - 5 -> Phase.FOLLICULAR
                    else -> Phase.LUTEAL
                }
            }

        /** The predicted days 1 of the coming periods: moved on from tomorrow when it's late. */
        fun upcomingStarts(count: Int = 12): List<Int> {
            val first = next ?: return emptyList()
            val from = if (first <= today && !runningNow) today + 1 else first
            return (0 until count).map { from + it * cycleLen }
        }

        /** What the calendar shows on [day] (logged days come first). */
        fun mark(day: Int, flows: Map<Int, Int>): Mark {
            when (flows[day] ?: 0) {
                SPOTTING -> return Mark.SPOTTING
                in LIGHT..HEAVY -> return Mark.LOGGED
            }
            if (day <= today) return fertileMark(day, last?.start) ?: Mark.NONE
            // The rest of a period that's going now.
            last?.let { if (runningNow && day < it.start + periodLen) return Mark.EXPECTED }
            for (s in upcomingStarts()) if (day in s until s + periodLen) return Mark.EXPECTED
            val starts = listOfNotNull(last?.start) + upcomingStarts()
            val owner = starts.lastOrNull { it <= day }
            return fertileMark(day, owner) ?: Mark.NONE
        }

        private fun fertileMark(day: Int, cycleStart: Int?): Mark? {
            cycleStart ?: return null
            val ov = cycleStart + ovulationDay - 1
            return when (day) {
                ov -> Mark.OVULATION
                in (ov - 5)..(ov + 1) -> Mark.FERTILE
                else -> null
            }
        }
    }

    /**
     * The state today from [flows] (epoch day → flow). [hint]: the person's usual cycle if they gave one (0 = not
     * given); [periodHint]: their usual period length.
     */
    fun state(flows: Map<Int, Int>, today: Int, hint: Int = 0, periodHint: Int = DEFAULT_PERIOD): State {
        val ps = periods(flows)
        val gaps = ps.zipWithNext { a, b -> b.start - a.start }.filter { it in 15..90 }.takeLast(RECENT)
        val cycle = median(gaps) ?: hint.takeIf { it in 15..90 } ?: DEFAULT_CYCLE
        // A period still going (it reaches today or yesterday) isn't finished: its length so far isn't counted.
        val done = if (ps.lastOrNull()?.let { today <= it.shownTo + 1 } == true) ps.dropLast(1) else ps
        val period = median(done.map { it.length }.filter { it in 1..15 }.takeLast(RECENT)) ?: periodHint.coerceIn(1, 15)
        return State(ps, cycle, period, measured = gaps.isNotEmpty(), today = today)
    }
}
