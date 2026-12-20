package com.nizam.core.wird

import com.nizam.core.MutableClock
import com.nizam.core.prayer.PrayerDay
import com.nizam.core.prayer.PrayerId
import com.nizam.core.prayer.PrayerSettings
import com.nizam.core.rhythm.RhythmPhase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Shared civil dates and explicit facts. No test depends on today's date or the machine zone. */
abstract class WirdTestFixture {
    protected val zone: ZoneId = ZoneId.of("Africa/Algiers")
    protected val sat: LocalDate = LocalDate.of(2026, 12, 12)

    protected fun at(date: LocalDate, hour: Int = 12, minute: Int = 0): Instant =
        date.atTime(hour, minute).atZone(zone).toInstant()

    protected fun anchored(
        schedule: WirdSchedule = WirdSchedule.Daily,
        requirement: WirdRequirement = WirdRequirement.CheckedOnly,
        created: LocalDate = sat,
        id: String = "a",
    ) = AnchoredWird(id, "قراءة", schedule, requirement, createdAt = at(created, 0))

    protected fun quota(
        target: Int = 3,
        cycle: WirdCycle = WirdCycle.WEEK_SAT,
        created: LocalDate = sat,
        id: String = "q",
    ) = QuotaWird(id, "نصاب", target, cycle, createdAt = at(created, 0))

    protected fun measured(id: String, date: LocalDate, seconds: Long): WirdAct =
        WirdAct(id, date, at(date), WirdActKind.MEASURED, seconds, sessionId = "s-$id")

    protected fun declared(id: String, date: LocalDate): WirdAct = WirdAct.declared(at(date), zone, id = id)

    protected fun signed(wird: Wird, acts: List<WirdAct>, pauses: List<WirdPause> = emptyList()) =
        WirdLedger(
            listOf(wird), pauses, acts,
            acts.map { WirdCredit(it.id, wird.id, it.at) },
        )

    protected fun view(today: LocalDate, ledger: WirdLedger, hijri: HijriCalendar = HijriCalendar()) =
        WirdPolicy(ledger, zone, at(today, 20), hijri)

    protected fun prayerDay(date: LocalDate): PrayerDay {
        val times = mapOf(
            PrayerId.FAJR to at(date, 6, 18),
            PrayerId.SUNRISE to at(date, 7, 50),
            PrayerId.DHUHR to at(date, 12, 30),
            PrayerId.ASR to at(date, 15),
            PrayerId.MAGHRIB to at(date, 17, 30),
            PrayerId.ISHA to at(date, 19),
        )
        return PrayerDay(date, zone, times, times.keys, PrayerSettings(timeZone = zone))
    }
}

class WirdPolicyTest : WirdTestFixture() {
    @Test
    fun `daily and weekday schedules start on the local creation date`() {
        val daily = anchored().copy(createdAt = at(sat, 0, 15))
        val weekly = anchored(WirdSchedule.WeekDays(setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)), id = "w")
        val p = view(sat.plusDays(6), WirdLedger(listOf(daily, weekly)))
        assertFalse(p.isScheduled(daily, sat.minusDays(1)))
        assertTrue(p.isScheduled(daily, sat))
        assertEquals(WirdDayState.NOT_SCHEDULED, p.cell(daily, sat.minusDays(1)).state)
        assertEquals(listOf(2L, 5L), (0L..6L).filter { p.isScheduled(weekly, sat.plusDays(it)) })
    }

    @Test
    fun `hijri schedule uses the selected days without applying a religious exclusion`() {
        val cal = HijriCalendar(1)
        val first = cal.toCivil(1448, 10, 1)
        val w = anchored(WirdSchedule.HijriDays(setOf(1, 13, 14, 15)), created = first.minusDays(2))
        val p = view(first.plusDays(20), WirdLedger(listOf(w)), cal)
        assertEquals(listOf(1, 13, 14, 15), (1..20).filter { p.isScheduled(w, first.plusDays(it - 1L)) })
    }

    @Test
    fun `checked credit needs no duration threshold while timed credit needs every second`() {
        val a = anchored()
        val t = anchored(requirement = WirdRequirement.Timed(1), id = "t")
        val m = measured("m", sat, 59)
        val ledger = WirdLedger(listOf(a, t), acts = listOf(m))
            .sign(m.id, a.id, m.at).sign(m.id, t.id, m.at)
        val p = view(sat, ledger)
        assertEquals(WirdDayState.FULFILLED, p.cell(a, sat).state)
        assertEquals(WirdDayState.PENDING, p.cell(t, sat).state)
        val extra = measured("one", sat, 1)
        val full = view(sat, ledger.record(extra).sign(extra.id, t.id, extra.at)).cell(t, sat)
        assertEquals(WirdDayState.FULFILLED, full.state)
        assertEquals(60L, full.totalMeasuredSeconds)
    }

    @Test
    fun `pending becomes empty at local midnight without any ledger write`() {
        val w = anchored()
        val ledger = WirdLedger(listOf(w))
        val clock = MutableClock(at(sat, 23, 59), ZoneId.of("UTC"))
        val before = WirdPolicy(ledger, zone, clock)
        assertEquals(WirdDayState.PENDING, before.cell(w, sat).state)
        clock.advance(Duration.ofMinutes(1))
        val after = WirdPolicy(ledger, zone, clock)
        assertEquals(WirdDayState.EMPTY, after.cell(w, sat).state)
        assertEquals(WirdDayState.PENDING, after.cell(w, sat.plusDays(1)).state)
        assertEquals(sat, before.today)
    }

    @Test
    fun `resumption preserves all elapsed travel days as paused`() {
        val w = anchored()
        val resume = sat.plusDays(4)
        val pause = WirdPause("p", w.id, sat.plusDays(1))
        val closed = pause.resumedOn(resume)!!
        assertEquals(resume.minusDays(1), closed.toDate)
        val p = view(resume, WirdLedger(listOf(w), listOf(closed)))
        assertEquals(WirdDayState.EMPTY, p.cell(w, sat).state)
        for (n in 1L..3L) assertEquals(WirdDayState.PAUSED, p.cell(w, sat.plusDays(n)).state)
        assertEquals(WirdDayState.PENDING, p.cell(w, resume).state)
    }

    @Test
    fun `resume removes a not yet elapsed pause and never reopens a past interval`() {
        val p = WirdPause("p", "a", sat)
        assertNull(p.resumedOn(sat))
        assertNull(p.resumedOn(sat.minusDays(1)))
        val old = p.copy(toDate = sat.plusDays(1))
        assertEquals(old, old.resumedOn(sat.plusDays(4)))
    }

    @Test
    fun `signed acts on paused and off schedule dates are extras only`() {
        val w = anchored(WirdSchedule.WeekDays(setOf(DayOfWeek.SATURDAY)))
        val sunday = sat.plusDays(1)
        val p = view(
            sunday,
            signed(w, listOf(measured("m", sat, 180), declared("d", sunday)), listOf(WirdPause("p", w.id, sat, sat))),
        )
        assertEquals(WirdDayCell(sat, WirdDayState.PAUSED, true, 180L, false), p.cell(w, sat))
        assertEquals(WirdDayCell(sunday, WirdDayState.NOT_SCHEDULED, true, 0L, false), p.cell(w, sunday))
        assertFalse(p.cell(w, sat.minusDays(1)).hasExtraAct)
    }

    @Test
    fun `clock time uses the named zone and prayer offsets may cross midnight`() {
        val spring = LocalDate.of(2026, 3, 29)
        val dst = WirdReminders.resolve(WirdReminder.AtClock(LocalTime.of(2, 30)), spring, ZoneId.of("Europe/Paris")) {
            error("clock reminder must not query prayer times")
        }
        assertEquals(Instant.parse("2026-03-29T01:30:00Z"), dst)
        fun relative(id: PrayerId, minutes: Int) =
            WirdReminders.resolve(WirdReminder.AfterPrayer(id, minutes), sat, zone, ::prayerDay)
        assertEquals(at(sat.plusDays(1), 1), relative(PrayerId.ISHA, 360))
        assertEquals(at(sat.minusDays(1), 23, 18), relative(PrayerId.FAJR, -420))
        assertNull(relative(PrayerId.LAST_THIRD, 0))
    }

    @Test
    fun `previous evening resolves the real Maghrib across a 768 minute winter night`() {
        val previous = sat.minusDays(1)
        val reminder = WirdReminder.PreviousEvening(PrayerId.MAGHRIB)
        val evening = WirdReminders.resolve(reminder, sat, zone) { requested ->
            assertEquals(previous, requested)
            prayerDay(requested)
        }!!
        assertEquals(at(previous, 17, 30), evening)
        assertEquals(768L, Duration.between(evening, prayerDay(sat).instantOf(PrayerId.FAJR)).toMinutes())
        assertEquals(
            at(previous, 22),
            WirdReminders.resolve(WirdReminder.PreviousEvening(PrayerId.ISHA, 180), sat, zone, ::prayerDay),
        )
    }

    @Test
    fun `week cycle boundaries are Saturday and Friday even across the civil year`() {
        val cal = HijriCalendar()
        val span = WirdCycle.WEEK_SAT.periodOf(LocalDate.of(2026, 12, 31), cal)
        assertEquals(WirdPeriod(LocalDate.of(2026, 12, 26), LocalDate.of(2027, 1, 1)), span)
        assertEquals(7, span.actualDaysInCycle)
        assertEquals(span, WirdCycle.WEEK_SAT.periodOf(span.endInclusive, cal))
        assertEquals(span.endInclusive.plusDays(1), WirdCycle.WEEK_SAT.periodOf(span.start.plusDays(7), cal).start)
    }

    @Test
    fun `February clamps the quota in leap and common years and counts today among remaining days`() {
        val q = quota(31, WirdCycle.MONTH_GREGORIAN, LocalDate.of(2020, 1, 1))
        val ledger = WirdLedger(listOf(q))
        fun progress(d: LocalDate) = view(d, ledger).quotaProgress(q)!!
        val feb = progress(LocalDate.of(2026, 2, 20))
        assertEquals(28, feb.effectiveTarget)
        assertEquals(9, feb.remainingDaysInCycle)
        assertEquals(29, progress(LocalDate.of(2024, 2, 1)).effectiveTarget)
        assertEquals(1, progress(LocalDate.of(2024, 2, 29)).remainingDaysInCycle)
        assertEquals(31, progress(LocalDate.of(2026, 3, 1)).effectiveTarget)
    }

    @Test
    fun `quota counts distinct signed active dates since creation and through the observation day`() {
        val q = quota(created = sat.plusDays(1))
        val acts = listOf(
            declared("before", sat),
            declared("one", sat.plusDays(1)), measured("also-one", sat.plusDays(1), 5),
            measured("two", sat.plusDays(2), 8), declared("paused", sat.plusDays(3)),
            declared("future", sat.plusDays(5)),
        )
        val ledger = signed(q, acts, listOf(WirdPause("p", q.id, sat.plusDays(3), sat.plusDays(3))))
            .record(declared("unsigned", sat.plusDays(4)))
        val p = view(sat.plusDays(4), ledger)
        assertNull(p.quotaProgress(q, sat))
        assertEquals(2, p.quotaProgress(q)!!.distinctDays)
        assertEquals(2, p.quotaProgress(q, sat.plusDays(6))!!.distinctDays)
        assertEquals(1, p.quotaProgress(q, sat.plusDays(1))!!.distinctDays)
    }

    @Test
    fun `neither excess days nor an unmet quota roll into the next cycle`() {
        val q = quota(2)
        for (count in listOf(1, 3)) {
            val ledger = signed(q, (0 until count).map { declared("d$it", sat.plusDays(it.toLong())) })
            val p = view(sat.plusDays(7), ledger)
            assertEquals(count, p.quotaProgress(q, sat.plusDays(6))!!.distinctDays)
            val fresh = p.quotaProgress(q)!!
            assertEquals(0, fresh.distinctDays)
            assertEquals(2, fresh.effectiveTarget)
            assertEquals(7, fresh.remainingDaysInCycle)
        }
    }

    @Test
    fun `partial first cycle shows progress but is excluded from both historical counts`() {
        val sunday = sat.plusDays(1)
        val q = quota(1, created = sunday)
        val p = view(sat.plusDays(14), signed(q, listOf(declared("d", sunday))))
        val first = p.quotaProgress(q, sunday)!!
        assertTrue(first.isPartialFirstCycle)
        assertTrue(first.isMet)
        assertEquals(QuotaCycleStats(0, 0), WirdStats.quotaHistory(p, q, endsThrough = sat.plusDays(6)))
        assertEquals(QuotaCycleStats(0, 1), WirdStats.quotaHistory(p, q))
    }

    @Test
    fun `cycle end reminder has one chosen day and is silenced immediately on reaching quota`() {
        val q = quota(2).copy(cycleEndReminder = CycleEndReminder(2, WirdReminder.AtClock(LocalTime.of(10, 0))))
        val thursday = sat.plusDays(5)
        val key = WirdReminderKey(q.id, thursday)
        val first = signed(q, listOf(declared("first", sat)))
        val p = view(thursday, first)
        assertNotNull(WirdReminders.occurrence(p, key, ::prayerDay))
        for (delta in listOf(-1L, 1L)) {
            assertNull(WirdReminders.occurrence(p, key.copy(date = thursday.plusDays(delta)), ::prayerDay))
        }
        val act = declared("second", thursday)
        val full = first.record(act).sign(act.id, q.id, act.at)
        assertNull(WirdReminders.occurrence(view(thursday, full), key, ::prayerDay))
        assertNotNull(WirdReminders.occurrence(view(thursday, full.withdraw(act.id, q.id)), key, ::prayerDay))
    }

    @Test
    fun `anchored reminder respects opt in schedule historical pauses and fulfillment`() {
        val w = anchored(WirdSchedule.WeekDays(setOf(DayOfWeek.SATURDAY))).copy(
            reminder = WirdReminder.AtClock(LocalTime.of(10, 0)), notify = true,
        )
        fun event(ledger: WirdLedger, date: LocalDate = sat) =
            WirdReminders.occurrence(view(sat, ledger), WirdReminderKey(w.id, date), ::prayerDay)
        assertNotNull(event(WirdLedger(listOf(w))))
        assertNull(event(WirdLedger(listOf(w.copy(notify = false)))))
        assertNull(event(WirdLedger(listOf(w)), sat.plusDays(1)))
        assertNull(event(WirdLedger(listOf(w)), sat.minusDays(7)))
        assertNull(event(WirdLedger(listOf(w), listOf(WirdPause("p", w.id, sat)))))
        assertNull(event(signed(w, listOf(declared("d", sat)))))
    }

    @Test
    fun `evening uses the target date as key and both edges of the adhan guard are inclusive`() {
        val friday = sat.minusDays(1)
        val w = anchored(WirdSchedule.WeekDays(setOf(DayOfWeek.SATURDAY)), created = friday).copy(
            reminder = WirdReminder.PreviousEvening(PrayerId.MAGHRIB, 2), notify = true,
        )
        val p = WirdPolicy(WirdLedger(listOf(w)), zone, at(friday, 15))
        val key = WirdReminderKey(w.id, sat)
        assertEquals(
            listOf(WirdOccurrence(key, at(friday, 17, 33))),
            WirdReminders.upcoming(p, friday, emptySet(), ::prayerDay),
        )
        fun fire(time: LocalTime): Instant {
            val edited = w.copy(reminder = WirdReminder.AtClock(time))
            return WirdReminders.occurrence(view(sat, WirdLedger(listOf(edited))), key, ::prayerDay)!!.at
        }
        assertEquals(at(sat, 17, 33), fire(LocalTime.of(17, 28)))
        assertEquals(at(sat, 17, 33), fire(LocalTime.of(17, 32)))
        assertEquals(at(sat, 17, 28).minusSeconds(1), fire(LocalTime.of(17, 27, 59)))
    }

    @Test
    fun `boot skips stale times and actual delivery rechecks focus duplicates collisions and edits`() {
        val w = anchored().copy(reminder = WirdReminder.AtClock(LocalTime.of(12, 27)), notify = true)
        val ledger = WirdLedger(listOf(w))
        val clock = MutableClock(at(sat, 12, 26), zone)
        fun p() = WirdPolicy(ledger, zone, clock)
        val event = WirdReminders.upcoming(p(), sat, emptySet(), ::prayerDay).single()
        assertTrue(WirdReminders.upcoming(p(), sat, setOf(event.key), ::prayerDay).isEmpty())
        clock.set(event.at)
        fun delivery(phase: RhythmPhase?, sent: Boolean = false) =
            WirdReminders.delivery(p(), event, sent, phase, ::prayerDay)
        assertEquals(WirdDelivery.SILENT, delivery(RhythmPhase.FOCUS))
        assertEquals(WirdDelivery.ORDINARY, delivery(RhythmPhase.SHORT_BREAK))
        assertEquals(WirdDelivery.SKIP, delivery(null, sent = true))
        val removed = WirdPolicy(ledger.withoutCommitment(w.id), zone, clock)
        assertEquals(WirdDelivery.SKIP, WirdReminders.delivery(removed, event, false, null, ::prayerDay))
        clock.advance(Duration.ofMinutes(1))
        assertTrue(WirdReminders.upcoming(p(), sat, emptySet(), ::prayerDay).isEmpty())
        assertEquals(WirdDelivery.SKIP, delivery(null))
        clock.set(at(sat.plusDays(1), 9))
        assertEquals(WirdDelivery.SKIP, delivery(null))
    }

    @Test
    fun `empty schedules invalid headers and invalid timed minima throw instead of being repaired`() {
        fun invalid(block: () -> Unit) = assertThrows(IllegalArgumentException::class.java) { block() }
        invalid { WirdSchedule.WeekDays(emptySet()) }
        invalid { WirdSchedule.HijriDays(emptySet()) }
        invalid { WirdSchedule.HijriDays(setOf(0, 13)) }
        invalid { WirdSchedule.HijriDays(setOf(31)) }
        invalid { anchored().copy(name = " ") }
        invalid { anchored().copy(id = "") }
        invalid { quota().copy(position = -1) }
        invalid { WirdRequirement.Timed(0) }
        invalid { WirdRequirement.Timed(121) }
        assertNull(anchored(requirement = WirdRequirement.Timed(1)).focusPrefill().targetMinutes)
        assertEquals(120, anchored(requirement = WirdRequirement.Timed(120)).focusPrefill().targetMinutes)
    }

    @Test
    fun `alarm quota and pause bounds are validated on construction and copy`() {
        fun invalid(block: () -> Unit) = assertThrows(IllegalArgumentException::class.java) { block() }
        invalid { anchored().copy(notify = true) }
        invalid { WirdReminder.AfterPrayer(PrayerId.FAJR, -721) }
        invalid { WirdReminder.AfterPrayer(PrayerId.FAJR, 721) }
        invalid { WirdReminder.PreviousEvening(PrayerId.FAJR) }
        invalid { WirdReminder.PreviousEvening(PrayerId.ISHA, -1) }
        invalid { WirdReminder.PreviousEvening(PrayerId.MAGHRIB, 181) }
        val time = WirdReminder.AtClock(LocalTime.NOON)
        invalid { CycleEndReminder(0, time) }
        invalid { CycleEndReminder(8, time) }
        for (cycle in WirdCycle.entries) {
            invalid { quota(0, cycle) }
            invalid { quota(cycle.maxDays + 1, cycle) }
            assertEquals(cycle.maxDays, quota(cycle.maxDays, cycle).targetCount)
        }
        invalid { WirdPause("p", "a", sat, sat.minusDays(1)) }
    }
}
