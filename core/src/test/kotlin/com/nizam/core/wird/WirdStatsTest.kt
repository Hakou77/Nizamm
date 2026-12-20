package com.nizam.core.wird

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.chrono.HijrahChronology
import java.time.temporal.ChronoField

class WirdStatsTest : WirdTestFixture() {
    @Test
    fun `denominator contains only distinct fulfilled and closed empty scheduled days`() {
        val w = anchored(
            WirdSchedule.WeekDays(
                setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.THURSDAY),
            ),
            WirdRequirement.Timed(5),
        )
        val monday = sat.plusDays(2)
        val thursday = sat.plusDays(5)
        val ledger = signed(
            w,
            listOf(measured("m", sat, 420), declared("paused", monday), declared("d", sat.plusDays(3)),
                measured("off", sat.plusDays(4), 1800)),
            listOf(WirdPause("p", w.id, monday, monday)),
        )
        val p = view(thursday, ledger)
        val dates = (-1L..8L).map { sat.plusDays(it) } + sat
        val s = WirdStats.anchored(p, w, dates)
        assertEquals(2, s.fulfilledDays)
        assertEquals(3, s.activeDays)
        assertEquals(1, s.pausedDays)
        assertEquals(1, s.emptyDays)
        assertEquals(1, s.measuredFulfilledDays)
        assertEquals(1, s.declaredFulfilledDays)
        assertEquals(2.0 / 3.0, s.ratio!!, 1e-9)
        assertEquals(WirdDayState.PENDING, p.cell(w, thursday).state)
    }

    @Test
    fun `no eligible day gives null rather than a zero ratio`() {
        val w = anchored()
        val p = view(sat.plusDays(1), WirdLedger(listOf(w), listOf(WirdPause("p", w.id, sat, sat))))
        val dates = (-1L..3L).map { sat.plusDays(it) }
        val s = WirdStats.anchored(p, w, dates)
        assertEquals(0, s.activeDays)
        assertNull(s.ratio)
        assertNull(s.minFulfilledMinutes)
        val closed = view(sat.plusDays(2), p.ledger)
        assertEquals(0.0, WirdStats.anchored(closed, w, dates).ratio!!, 1e-9)
    }

    @Test
    fun `sufficient measurement wins a mixed day and binary commitments have no minute minimum`() {
        val timed = anchored(requirement = WirdRequirement.Timed(2))
        val acts = listOf(
            declared("d1", sat), measured("part", sat, 30),
            declared("d2", sat.plusDays(1)), measured("enough", sat.plusDays(1), 135),
            measured("longer", sat.plusDays(2), 599),
        )
        val dates = (0L..2L).map { sat.plusDays(it) }
        val p = view(dates.last(), signed(timed, acts))
        val s = WirdStats.anchored(p, timed, dates)
        assertFalse(p.cell(timed, dates[1]).fulfilledByDeclared)
        assertEquals(2, s.measuredFulfilledDays)
        assertEquals(1, s.declaredFulfilledDays)
        assertEquals(2L, s.minFulfilledMinutes)
        assertEquals(1.0, s.ratio!!, 1e-9)
        val binary = timed.copy(requirement = WirdRequirement.CheckedOnly)
        val b = WirdStats.anchored(view(dates.last(), signed(binary, acts)), binary, dates)
        assertEquals(3, b.measuredFulfilledDays)
        assertEquals(0, b.declaredFulfilledDays)
        assertNull(b.minFulfilledMinutes)
    }

    @Test
    fun `thirty day panel is chronological includes today and does not backfill before creation`() {
        val w = anchored()
        val today = sat.plusDays(2)
        val p = view(today, signed(w, listOf(declared("d", sat))))
        val board = WirdStats.board30(p, w)
        assertEquals(30, board.size)
        assertEquals((0L..29L).map { today.minusDays(29).plusDays(it) }, board.map { it.date })
        assertTrue(board.take(27).all { it.state == WirdDayState.NOT_SCHEDULED })
        assertEquals(
            listOf(WirdDayState.FULFILLED, WirdDayState.EMPTY, WirdDayState.PENDING),
            board.takeLast(3).map { it.state },
        )
        assertThrows(IllegalArgumentException::class.java) { WirdStats.board30(p, w, today.plusDays(1)) }
    }

    @Test
    fun `week sidecar starts Saturday and counts only cycles ending inside that week`() {
        val before = sat.minusDays(1)
        val after = sat.plusDays(7)
        val w = anchored(created = before.minusDays(7))
        val q = quota(1, created = sat.minusDays(7))
        val acts = listOf(before, sat, sat.plusDays(6), after).map { declared("d-$it", it) }
        val ledger = WirdLedger(
            listOf(w, q), acts = acts,
            credits = acts.flatMap { listOf(WirdCredit(it.id, w.id, it.at), WirdCredit(it.id, q.id, it.at)) },
        )
        val s = WirdStats.week(view(after, ledger), sat.plusDays(3))
        assertEquals(sat, s.from)
        assertEquals(sat.plusDays(6), s.to)
        assertEquals(7, s.anchored.activeDays)
        assertEquals(2, s.anchored.declaredFulfilledDays)
        assertEquals(QuotaCycleStats(1, 1), s.quotas)
        val open = WirdStats.week(view(sat.plusDays(3), ledger), sat)
        assertEquals(3, open.anchored.activeDays)
        assertEquals(QuotaCycleStats(0, 0), open.quotas)
    }

    @Test
    fun `offset round trips across month boundaries without redating stored acts`() {
        val civil = LocalDate.ofEpochDay(HijrahChronology.INSTANCE.date(1448, 2, 1).toEpochDay())
        val act = WirdAct.declared(at(civil, 0, 10), zone, id = "d")
        val w = anchored(WirdSchedule.HijriDays(setOf(1)), created = civil.minusDays(10))
        val ledger = signed(w, listOf(act))
        for (offset in -2..2) {
            val cal = HijriCalendar(offset)
            val expected = HijrahChronology.INSTANCE.date(civil.plusDays(offset.toLong()))
            assertEquals(expected, cal.toHijri(civil))
            assertEquals(civil, cal.toCivil(expected))
            assertEquals(expected.get(ChronoField.DAY_OF_MONTH), cal.dayOfMonth(civil))
            val cell = view(civil, ledger, cal).cell(w, civil)
            assertEquals(offset != 0, cell.hasExtraAct)
            assertEquals(civil, ledger.acts.single().date)
        }
        val west = ZoneId.of("America/New_York")
        assertEquals(civil.minusDays(1), act.at.civilDate(west))
        val moved = WirdPolicy(ledger, west, at(civil.plusDays(1)), HijriCalendar())
        assertEquals(WirdDayState.FULFILLED, moved.cell(w, civil).state)
        assertThrows(IllegalArgumentException::class.java) { HijriCalendar(-3) }
        assertThrows(IllegalArgumentException::class.java) { HijriCalendar(3) }
    }

    @Test
    fun `Hijri quotas use real month lengths and day thirty never aliases a shorter month end`() {
        val lengths = mutableSetOf<Int>()
        for (offset in listOf(-2, 0, 2)) {
            val cal = HijriCalendar(offset)
            for (month in 1..12) {
                val start = cal.toCivil(1448, month, 1)
                val days = HijrahChronology.INSTANCE.date(1448, month, 1).lengthOfMonth()
                lengths += days
                val last = start.plusDays(days - 1L)
                val q = quota(30, WirdCycle.MONTH_HIJRI, start)
                val w = anchored(WirdSchedule.HijriDays(setOf(30)), created = start)
                val p = view(last, WirdLedger(listOf(q, w)), cal)
                val progress = p.quotaProgress(q)!!
                assertEquals(WirdPeriod(start, last), progress.period)
                assertEquals(days, progress.effectiveTarget)
                assertEquals(1, progress.remainingDaysInCycle)
                assertEquals(days == 30, p.isScheduled(w, last))
                assertEquals(last.plusDays(1), q.cycle.periodOf(last.plusDays(1), cal).start)
                assertEquals(1, cal.dayOfMonth(last.plusDays(1)))
            }
        }
        assertEquals(setOf(29, 30), lengths)
    }

    @Test
    fun `wholly paused and open cycles stay out of history but an unpaused empty closed cycle counts`() {
        val q = quota(1)
        val ledger = signed(
            q,
            listOf(declared("paused", sat), declared("full", sat.plusDays(7)), declared("open", sat.plusDays(21))),
            listOf(
                WirdPause("p1", q.id, sat, sat.plusDays(2)),
                WirdPause("p2", q.id, sat.plusDays(3), sat.plusDays(6)),
            ),
        )
        val p = view(sat.plusDays(21), ledger)
        assertTrue(p.quotaProgress(q)!!.isMet)
        val history = WirdStats.quotaHistory(p, q)
        assertEquals(QuotaCycleStats(1, 2), history)
        assertEquals(0.5, history.ratio!!, 1e-9)
        val pausedOnly = WirdStats.quotaHistory(p, q, endsThrough = sat.plusDays(6))
        assertEquals(QuotaCycleStats(0, 0), pausedOnly)
        assertNull(pausedOnly.ratio)
    }
}
