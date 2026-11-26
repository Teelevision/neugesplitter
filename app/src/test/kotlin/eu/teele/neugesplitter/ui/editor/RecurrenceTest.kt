package eu.teele.neugesplitter.ui.editor

import eu.teele.neugesplitter.domain.recurrence.Interval
import eu.teele.neugesplitter.domain.value.EntryDate
import java.time.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals

class RecurrenceTest {

    private fun date(text: String) = EntryDate.parse(text)

    @Test
    fun `the first time is the start, on the pattern or off it (RE-1, RE-11)`() {
        val mondays = Interval.WeeklyOn(setOf(DayOfWeek.MONDAY))
        // 2026-10-07 is a Wednesday.
        assertEquals(date("2026-10-07"), mondays.endAfter(date("2026-10-07"), 1))
        assertEquals(date("2026-10-19"), mondays.endAfter(date("2026-10-07"), 3))
        assertEquals(1, mondays.timesThrough(date("2026-10-07"), date("2026-10-11")))
        assertEquals(3, mondays.timesThrough(date("2026-10-07"), date("2026-10-19")))
    }

    @Test
    fun `every few months counts from the month of the start (RE-2, RE-11)`() {
        val bimonthly = Interval.MonthlyOn(setOf(31), months = 2)
        assertEquals(date("2026-05-31"), bimonthly.endAfter(date("2026-01-31"), 3))
        assertEquals(3, bimonthly.timesThrough(date("2026-01-31"), date("2026-07-30")))
    }

    @Test
    fun `the times through the date a number of times ends on are that number (RE-11)`() {
        val start = date("2026-10-07")
        val intervals =
            listOf(
                Interval.EveryDays(3),
                Interval.WeeklyOn(setOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY)),
                Interval.MonthlyOn(setOf(1, 15, 31)),
            )
        for (interval in intervals) {
            for (times in 1..40) {
                assertEquals(times, interval.timesThrough(start, interval.endAfter(start, times)))
            }
        }
    }

    @Test
    fun `an end before the start is no time at all (RE-11)`() {
        assertEquals(0, Interval.EveryDays(1).timesThrough(date("2026-10-07"), date("2026-10-06")))
    }
}
